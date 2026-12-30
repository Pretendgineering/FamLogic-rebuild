package org.famlogic.feature.progress

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.api.models.Tracker
import org.famlogic.core.api.models.TrackerEntry
import org.famlogic.core.api.models.TrackerMilestoneRow
import org.famlogic.core.api.models.TrackerRequest
import org.famlogic.core.progress.FollowChoice
import org.famlogic.core.progress.ProgressBackend
import org.famlogic.core.progress.ProgressModel
import org.famlogic.core.ui.FamTheme
import org.famlogic.core.ui.UiPrefs
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private class Fake : ProgressBackend {
    val log = mutableListOf<String>()
    val reading = Tracker(
        "t1", "m-me", "Reading", "minutes", Tracker.Kind.count, Tracker.Direction.up, Tracker.Audience.`private`, canAdd = true, canEdit = true, current = 40.0, reached = false, streak = 5,
        propertyEntries = listOf(TrackerEntry("e1", "2026-12-20", 10.0, "m-me"), TrackerEntry("e2", "2026-12-21", 15.0, "m-me"), TrackerEntry("e3", "2026-12-22", 15.0, "m-me")),
        target = 100.0, fraction = 0.4, milestones = listOf(TrackerMilestoneRow("Halfway", 50.0, false), TrackerMilestoneRow("First step", 10.0, true)),
    )
    override suspend fun list(groupId: String) = listOf(reading)
    override suspend fun members(groupId: String) = mapOf("m-me" to "Mira Cedar", "m-2" to "Joss Cedar")
    override suspend fun follows(groupId: String) = emptyList<FollowChoice>()
    override suspend fun save(groupId: String, id: String?, request: TrackerRequest) { log += "save $id ${request.name}" }
    override suspend fun addEntry(groupId: String, trackerId: String, value: Double, note: String?) { log += "add $trackerId $value" }
    override suspend fun archive(groupId: String, trackerId: String) { log += "archive $trackerId" }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h2400dp-xxhdpi")
class ProgressPanelTest {
    @get:Rule val rule = createComposeRule()
    private fun model(b: ProgressBackend) = ProgressModel({ b }, CoroutineScope(Dispatchers.Unconfined)).also { it.open("g1") }

    @Test fun aTrackerShowsWhereItIsWithItsBarChartMilestonesAndStreak() {
        val m = model(Fake())
        rule.setContent { FamTheme(UiPrefs()) { androidx.compose.foundation.layout.Column { ProgressPanel(m, "m-me") } } }
        rule.onNodeWithText("Reading").assertExists()
        rule.onNodeWithText("Only you").assertExists()
        rule.onNodeWithText("40 of 100 minutes").assertExists()
        rule.onNodeWithContentDescription("Reading progress").assertExists()
        rule.onNodeWithContentDescription("Reading over time").assertExists()
        rule.onNodeWithText("Halfway at 50 minutes").assertExists()
        rule.onNodeWithText("First step at 10 minutes, reached").assertExists()
        rule.onNodeWithText("5 days in a row").assertExists()
        rule.onRoot().captureRoboImage(System.getenv("FAMLOGIC_SHOTS")?.let { "$it/progress-tracker-phone.png" } ?: "build/outputs/progress-tracker-phone.png")
    }

    @Test fun addingAReadingAndMakingATracker() {
        val b = Fake(); val m = model(b)
        rule.setContent { FamTheme(UiPrefs()) { androidx.compose.foundation.layout.Column { ProgressPanel(m, "m-me") } } }
        rule.onNodeWithText("Add to Reading").performClick()
        rule.onNodeWithText("How much").assertExists()
        m.type("30"); m.add()
        assertEquals("add t1 30.0", b.log.last())
        rule.onNodeWithText("New tracker").performClick()
        rule.onNodeWithText("Who can see it").assertExists()
        rule.onNodeWithText("Milestones along the way").assertExists()
        rule.onNodeWithText("Cancel").performClick()
        rule.onNodeWithText("New tracker").assertExists()
    }
}
