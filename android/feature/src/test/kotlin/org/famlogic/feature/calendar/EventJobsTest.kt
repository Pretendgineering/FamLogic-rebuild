package org.famlogic.feature.calendar

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.api.models.CalendarJob
import org.famlogic.core.calendar.EventJobsModel
import org.famlogic.core.ui.FamTheme
import org.famlogic.core.ui.UiPrefs
import org.famlogic.feature.shell.FakeCalendar
import org.famlogic.feature.shell.invite
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h1200dp-xxhdpi")
class EventJobsTest {
    @get:Rule val rule = createComposeRule()

    private fun model(b: FakeCalendar, canEdit: Boolean, recurring: Boolean = false, occurrence: String? = null) =
        EventJobsModel({ b }, CoroutineScope(Dispatchers.Unconfined), "g1", "e1", "m-g1", canEdit, recurring, occurrence)

    private fun show(m: EventJobsModel) = rule.setContent { FamTheme(UiPrefs()) { Column(Modifier.padding(16.dp)) { EventJobsSection(m) } } }

    @Test fun `an invitee takes an open job, ticks it and gives it back, and cannot add or remove`() {
        val b = FakeCalendar().apply {
            inviteList = listOf(invite("m-g1"), invite("m-2"))
            jobList = listOf(CalendarJob("j1", "Bring cups", false), CalendarJob("j2", "Hang banner", false, assignee = "m-2"))
        }
        show(model(b, canEdit = false))
        rule.waitForIdle()
        rule.onNodeWithText("Jobs").assertExists()
        rule.onNodeWithText("Open").assertExists()
        rule.onNodeWithText("Jonas").assertExists()
        rule.onNodeWithContentDescription("Remove, Bring cups").assertDoesNotExist()
        rule.onNodeWithText("New job").assertDoesNotExist()
        rule.onNodeWithContentDescription("Take it, Hang banner").assertDoesNotExist()
        rule.onNodeWithContentDescription("Take it, Bring cups").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Done, Bring cups").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Give back, Bring cups").performClick()
        rule.waitForIdle()
        assertEquals(listOf("mine j1 true", "done j1 true", "mine j1 false"), b.jobLog)
        rule.onNodeWithText("Only the people asked to this event and the people who can edit it see these jobs. No notice goes out when one is added or taken.").assertExists()
    }

    @Test fun `an editor adds a job for someone, and can hand out and remove`() {
        val b = FakeCalendar().apply { inviteList = listOf(invite("m-2")) }
        val m = model(b, canEdit = true)
        show(m)
        rule.waitForIdle()
        rule.onNodeWithText("No jobs yet.").assertExists()
        rule.onNodeWithContentDescription("New job").performTextInput("Bring cups")
        rule.onNodeWithText("Jonas").performClick()
        rule.onNodeWithText("Add job").performClick()
        rule.waitForIdle()
        assertEquals(listOf("add Bring cups null m-2"), b.jobLog)
        rule.onNodeWithText("Bring cups").assertExists()
        rule.onRoot().captureRoboImage(System.getenv("FAMLOGIC_SHOTS")?.let { "$it/event-jobs-phone.png" } ?: "build/outputs/event-jobs-phone.png")
        rule.onNodeWithContentDescription("Remove, Bring cups").performClick()
        rule.waitForIdle()
        assertEquals("remove j1", b.jobLog.last())
    }

    @Test fun `a repeating event keeps jobs per date, so one date must be open`() {
        val b = FakeCalendar().apply { inviteList = listOf(invite("m-2")) }
        show(model(b, canEdit = true, recurring = true))
        rule.waitForIdle()
        rule.onNodeWithText("Open one date of this event to see or add its jobs.").assertExists()
        rule.onNodeWithText("Add job").assertDoesNotExist()
    }

    @Test fun `one date of a repeating event shows and adds only that date's jobs`() {
        val b = FakeCalendar().apply {
            inviteList = listOf(invite("m-2"))
            jobList = listOf(CalendarJob("j1", "Bring cups", false, occurrence = "2026-12-24"), CalendarJob("j2", "Other date", false, occurrence = "2026-12-31"))
        }
        show(model(b, canEdit = true, recurring = true, occurrence = "2026-12-24"))
        rule.waitForIdle()
        rule.onNodeWithText("Bring cups").assertExists()
        rule.onNodeWithText("Other date").assertDoesNotExist()
        rule.onNodeWithContentDescription("New job").performTextInput("Sweep")
        rule.onNodeWithText("Add job").performClick()
        rule.waitForIdle()
        assertEquals("add Sweep 2026-12-24 null", b.jobLog.single())
    }

    @Test fun `someone not asked and not an editor sees nothing`() {
        val b = FakeCalendar().apply { inviteList = listOf(invite("m-2")) }
        show(model(b, canEdit = false))
        rule.waitForIdle()
        rule.onNodeWithText("Jobs").assertDoesNotExist()
    }
}
