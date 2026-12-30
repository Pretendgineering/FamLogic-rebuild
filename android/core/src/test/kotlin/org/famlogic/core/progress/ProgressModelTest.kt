package org.famlogic.core.progress

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.api.models.Tracker
import org.famlogic.core.api.models.TrackerContribution
import org.famlogic.core.api.models.TrackerEntry
import org.famlogic.core.api.models.TrackerMilestoneRow
import org.famlogic.core.api.models.TrackerRequest
import org.famlogic.core.api.models.TrackerShare
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

fun tracker(id: String = "t1", name: String = "Reading", kind: Tracker.Kind = Tracker.Kind.count, target: Double? = 100.0, current: Double = 40.0, streak: Int = 0, owner: String = "m-me") = Tracker(
    id, owner, name, "minutes", kind, Tracker.Direction.up, Tracker.Audience.`private`, canAdd = true, canEdit = true, current = current, reached = false, streak = streak,
    propertyEntries = listOf(TrackerEntry("e1", "2026-12-20", 10.0, owner), TrackerEntry("e2", "2026-12-21", 30.0, owner)), target = target, fraction = target?.let { current / it },
    milestones = listOf(TrackerMilestoneRow("Halfway", 50.0, false)),
)

private class FakeProgress : ProgressBackend {
    var trackers = listOf(tracker())
    val log = mutableListOf<String>()
    var saved: TrackerRequest? = null
    override suspend fun list(groupId: String) = trackers
    override suspend fun members(groupId: String) = mapOf("m-me" to "Mira Cedar", "m-2" to "Joss Cedar")
    override suspend fun follows(groupId: String) = listOf(FollowChoice("routine:r1", "Routine: Bedtime"))
    override suspend fun save(groupId: String, id: String?, request: TrackerRequest) { log += "save $id ${request.name}"; saved = request }
    override suspend fun addEntry(groupId: String, trackerId: String, value: Double, note: String?) { log += "add $trackerId $value $note" }
    override suspend fun archive(groupId: String, trackerId: String) { log += "archive $trackerId" }
}

class ProgressModelTest {
    private fun model(b: ProgressBackend) = ProgressModel({ b }, CoroutineScope(Dispatchers.Unconfined)).also { it.open("g1") }

    @Test fun wordsAreWebs() {
        val t = tracker()
        assertEquals("40 of 100 minutes", ProgressWords.standing(t))
        assertEquals("7.5 minutes (goal 8)", ProgressWords.standing(tracker(kind = Tracker.Kind.level, target = 8.0, current = 7.5)))
        assertEquals("12 minutes", ProgressWords.standing(tracker(target = null, current = 12.0)))
        assertEquals("", ProgressWords.streak(1))
        assertEquals("5 days in a row", ProgressWords.streak(5))
        assertEquals(40, ProgressWords.percent(t))
        assertEquals(listOf(10.0, 40.0), ProgressWords.series(t))
        assertEquals(listOf(10.0, 30.0), ProgressWords.series(tracker(kind = Tracker.Kind.level)))
        assertEquals("Halfway at 50 minutes, reached", ProgressWords.milestone("Halfway", 50.0, true, "minutes"))
        assertEquals("Only you", ProgressWords.whoSees(t, { "x" }, "m-me"))
        assertEquals("Shared with you by Mira", ProgressWords.whoSees(t, { "Mira" }, "m-2"))
        assertEquals("Only you and Joss", ProgressWords.whoSees(t.copy(sharedWith = listOf(TrackerShare("m-2", false))), { "Joss" }, "m-me"))
        assertEquals("Shared with the group", ProgressWords.whoSees(t.copy(audience = Tracker.Audience.group), { "x" }, "m-me"))
    }

    @Test fun eachPersonsTotalIsByNameNeverRanked() {
        val t = tracker().copy(contributions = listOf(TrackerContribution("m-2", 90.0), TrackerContribution("m-me", 10.0)))
        assertEquals(listOf("Joss Cedar" to "90", "Mira Cedar" to "10"), ProgressWords.breakdown(t) { if (it == "m-2") "Joss Cedar" else "Mira Cedar" })
    }

    @Test fun makingATrackerSendsWhatWasTyped() {
        val b = FakeProgress(); val m = model(b)
        m.startNew()
        m.edit { it.copy(name = " Swim ", unit = "laps", target = "20", deadline = "2027-01-31", marks = listOf(MilestoneRow("Half", "10")), follows = "routine:r1") }
        m.save()
        val r = b.saved!!
        assertEquals("Swim", r.name)
        assertEquals(20.0, r.target!!, 0.0)
        assertEquals("laps", r.unit)
        assertEquals("routine:r1".removePrefix("routine:"), r.routine)
        assertEquals("", r.chore)
        assertEquals(listOf("Half" to 10.0), r.milestones!!.map { it.label to it.at })
        assertEquals(emptyList<TrackerShare>(), r.sharedWith)
        assertEquals(false, r.shared)
        assertEquals(null, m.state.value.draft)
    }

    @Test fun aBadTargetOrMilestoneIsSaidAndNothingIsSent() {
        val b = FakeProgress(); val m = model(b)
        m.startNew(); m.edit { it.copy(name = "A", target = "lots") }; m.save()
        assertEquals(ProgressWords.BAD_TARGET, m.state.value.error)
        m.edit { it.copy(target = "5", marks = listOf(MilestoneRow("Half", ""))) }; m.save()
        assertEquals(ProgressWords.BAD_MILESTONE, m.state.value.error)
        assertTrue(b.log.isEmpty())
    }

    @Test fun sharingWithChosenPeopleAndAGroupTracker() {
        val b = FakeProgress(); val m = model(b)
        m.startNew(); m.edit { it.copy(name = "Fit", who = TrackerWho.Chosen, picked = mapOf("m-2" to true)) }; m.save()
        assertEquals(listOf("m-2" to true), b.saved!!.sharedWith!!.map { it.member to it.canAdd })
        m.startNew(); m.edit { it.copy(name = "Family", who = TrackerWho.Group, contribute = Tracker.Contribute.members) }; m.save()
        assertEquals(true, b.saved!!.shared)
        assertEquals(null, b.saved!!.sharedWith)
        assertEquals(TrackerRequest.Contribute.members, b.saved!!.contribute)
    }

    @Test fun changingStartsFromTheTrackerAndAddingNeedsANumber() {
        val b = FakeProgress(); val m = model(b)
        m.startEdit(b.trackers.first())
        assertEquals("Reading", m.state.value.draft!!.name)
        assertEquals("100", m.state.value.draft!!.target)
        assertEquals("Halfway" to "50", m.state.value.draft!!.marks.single().let { it.label to it.at })
        m.cancel()
        m.startAdding(b.trackers.first()); m.type("abc"); m.add()
        assertEquals(ProgressWords.BAD_ENTRY, m.state.value.error)
        m.type("30"); m.typeNote("Chapter 4"); m.add()
        assertEquals(listOf("add t1 30.0 Chapter 4"), b.log)
        assertEquals(null, m.state.value.adding)
        m.archive(b.trackers.first())
        assertEquals("archive t1", b.log.last())
    }
}
