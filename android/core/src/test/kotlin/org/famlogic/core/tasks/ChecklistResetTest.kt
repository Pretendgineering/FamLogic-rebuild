package org.famlogic.core.tasks

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.api.models.ChecklistReset
import org.famlogic.core.api.models.ChecklistResetRequest
import org.famlogic.core.api.models.ChecklistRound
import org.famlogic.core.api.models.Task
import org.famlogic.core.api.models.TaskAudience
import org.famlogic.core.api.models.TaskWaiting
import org.famlogic.core.session.ShellProblem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.OffsetDateTime

internal fun checklist(id: String = "t1", title: String = "Morning list") = Task(
    id = id, revision = 2, kind = Task.Kind.checklist, title = title, notes = "", priority = Task.Priority.normal, status = Task.Status.open, start = "", due = "",
    assignees = emptyList(), items = emptyList(), prerequisites = emptyList(), waiting = TaskWaiting(false, emptyList(), 0), owner = "m1", `private` = false,
    audience = TaskAudience(TaskAudience.Kind.everyone), completedAt = "", completedBy = "", history = emptyList(),
)

internal class FakeReset : ChecklistResetBackend {
    var current: ChecklistReset? = null
    var refuse: ShellProblem? = null
    val log = mutableListOf<String>()
    override suspend fun reset(groupId: String, taskId: String) = current
    override suspend fun rounds(groupId: String, taskId: String) = listOf(ChecklistRound(1, OffsetDateTime.parse("2026-12-20T07:00:00Z"), OffsetDateTime.parse("2026-12-27T07:00:00Z"), ChecklistRound.How.schedule, 4, 5, emptyList()))
    override suspend fun save(groupId: String, taskId: String, request: ChecklistResetRequest): ChecklistReset {
        refuse?.let { throw it }
        log += "save ${request.rule} ${request.start} ${request.zone} ${request.carryOver} ${request.onlyKinds} ${request.exceptKinds}"
        return ChecklistReset(request.rule, request.start, request.zone ?: "", 1, OffsetDateTime.parse("2026-12-30T07:00:00Z"), request.carryOver, request.onlyKinds, request.exceptKinds, 0).also { current = it }
    }
    override suspend fun stop(groupId: String, taskId: String) { log += "stop"; current = null }
    override suspend fun startNow(groupId: String, taskId: String) { log += "now" }
    override suspend fun dayKinds(groupId: String) = listOf("k1" to "School day", "k2" to "Weekend")
}

class ChecklistResetTest {
    @Test fun theRulesAreTheOnesTheServerKeepsAndReadBackIntoTheForm() {
        val weekly = ResetPlan(ResetFreq.Weekly, "SA", time = "07:30")
        assertEquals("FREQ=WEEKLY;BYDAY=SA", ResetRules.ruleFor(weekly))
        assertEquals("FREQ=DAILY", ResetRules.ruleFor(ResetPlan(ResetFreq.Daily)))
        assertEquals("FREQ=MONTHLY;BYMONTHDAY=28", ResetRules.ruleFor(ResetPlan(ResetFreq.Monthly, monthDay = 31)))
        assertEquals("2026-12-30T07:30:00", ResetRules.startFor("07:30", LocalDate.of(2026, 12, 30)))
        assertEquals("2026-12-30T07:00:00", ResetRules.startFor("late", LocalDate.of(2026, 12, 30)))
        assertEquals(weekly, ResetRules.planFrom("FREQ=WEEKLY;BYDAY=SA", "2026-12-30T07:30:00"))
        assertEquals(ResetPlan(ResetFreq.Monthly, monthDay = 5, time = "06:00"), ResetRules.planFrom("FREQ=MONTHLY;BYMONTHDAY=5", "2026-12-30T06:00:00"))
        assertNull(ResetRules.planFrom("FREQ=YEARLY", "2026-12-30T06:00:00"))
        assertEquals("every Saturday at 07:30", ResetRules.describe(weekly))
        assertEquals("on a custom schedule", ResetRules.describe(null))
    }

    @Test fun aScheduleIsSavedWithTheZoneAndKindsOfDayAndCanBeStoppedOrStartedNow() {
        val b = FakeReset()
        var changed = 0
        val m = ChecklistResetModel({ b }, CoroutineScope(Dispatchers.Unconfined), onChanged = { changed++ }, zone = { "Europe/London" }, today = { LocalDate.of(2026, 12, 30) })
        m.open("g1", checklist())
        assertEquals(listOf("k1" to "School day", "k2" to "Weekend"), m.state.value.kinds)
        assertEquals(1, m.state.value.rounds.size)
        m.freq(ResetFreq.Weekly); m.day("SU"); m.time("08:15"); m.carry(true); m.onlyOn("k1"); m.exceptOn("k2")
        m.save()
        assertEquals(listOf("save FREQ=WEEKLY;BYDAY=SU 2026-12-30T08:15:00 Europe/London true [k1] [k2]"), b.log)
        assertEquals("Saved.", m.state.value.note)
        assertEquals("FREQ=WEEKLY;BYDAY=SU", m.state.value.current?.rule)
        m.startNow()
        assertEquals("now", b.log.last())
        m.stop()
        assertEquals("stop", b.log.last())
        assertNull(m.state.value.current)
        assertEquals(3, changed)
    }

    @Test fun aRefusalIsShownInTheServersWordsAndTheEditsStay() {
        val b = FakeReset().apply { refuse = ShellProblem("Only the owner can change this.") }
        val m = ChecklistResetModel({ b }, CoroutineScope(Dispatchers.Unconfined))
        m.open("g1", checklist())
        m.day("MO"); m.save()
        assertEquals("Only the owner can change this.", m.state.value.error)
        assertEquals("MO", m.state.value.plan.day)
    }
}
