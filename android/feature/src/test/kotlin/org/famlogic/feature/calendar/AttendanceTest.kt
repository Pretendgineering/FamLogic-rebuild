package org.famlogic.feature.calendar

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.api.models.CalendarAttendance
import org.famlogic.core.calendar.AttendanceModel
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
class AttendanceTest {
    @get:Rule val rule = createComposeRule()

    private fun model(b: FakeCalendar, canEdit: Boolean = true, recurring: Boolean = false, occurrence: String? = null) =
        AttendanceModel({ b }, CoroutineScope(Dispatchers.Unconfined), "g1", "e1", canEdit, recurring, occurrence)

    private fun show(m: AttendanceModel) = rule.setContent { FamTheme(UiPrefs()) { Column(Modifier.padding(16.dp)) { AttendanceSection(m) } } }

    private val invited = listOf(invite("m-2"), invite("m-3"))

    @Test fun `an editor notes who came, and choosing the same button again clears it`() {
        val b = FakeCalendar().apply { inviteList = invited }
        val m = model(b)
        show(m)
        rule.waitForIdle()
        rule.onNodeWithText("Who came").assertExists()
        rule.onNodeWithContentDescription("Came, Jonas").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Did not come, Ada").performClick()
        rule.waitForIdle()
        assertEquals(listOf("m-2 came null", "m-3 did_not_come null"), b.attendanceLog)
        assertEquals(org.famlogic.core.api.models.SetCalendarAttendanceRequest.Status.came, m.markOf("m-2"))
        assertEquals(org.famlogic.core.api.models.SetCalendarAttendanceRequest.Status.did_not_come, m.markOf("m-3"))
        rule.onNodeWithContentDescription("Came, Jonas").performClick()
        rule.waitForIdle()
        assertEquals("m-2 null null", b.attendanceLog.last())
        rule.onRoot().captureRoboImage(System.getenv("FAMLOGIC_SHOTS")?.let { "$it/who-came-phone.png" } ?: "build/outputs/who-came-phone.png")
        rule.onNodeWithText("Only you and others who can edit this event see these notes. Nobody is told, and nobody's answer changes. Choose a button again to clear it. You can note this once the event has started.").assertExists()
    }

    @Test fun `a repeating event is noted per date, so one date must be open`() {
        val b = FakeCalendar().apply { inviteList = invited }
        show(model(b, recurring = true))
        rule.waitForIdle()
        rule.onNodeWithText("Open one date of this event to note who came.").assertExists()
        rule.onNodeWithContentDescription("Came, Jonas").assertDoesNotExist()
    }

    @Test fun `one date of a repeating event is saved with that date`() {
        val b = FakeCalendar().apply { inviteList = invited }
        show(model(b, recurring = true, occurrence = "2026-12-24T15:00:00"))
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Came, Jonas").performClick()
        rule.waitForIdle()
        assertEquals(listOf("m-2 came 2026-12-24T15:00:00"), b.attendanceLog)
    }

    @Test fun `a person who may not edit sees no section`() {
        val b = FakeCalendar().apply { inviteList = invited }
        show(model(b, canEdit = false))
        rule.waitForIdle()
        rule.onNodeWithText("Who came").assertDoesNotExist()
    }

    @Test fun `an event with nobody invited has no section, and a note already made is shown pressed`() {
        val none = FakeCalendar()
        show(model(none))
        rule.waitForIdle()
        rule.onNodeWithText("Who came").assertDoesNotExist()
        val m = model(FakeCalendar().apply { inviteList = invited; marks = listOf(CalendarAttendance("m-2", "", CalendarAttendance.Status.came)) })
        assertEquals(org.famlogic.core.api.models.SetCalendarAttendanceRequest.Status.came, m.markOf("m-2"))
        assertEquals(null, m.markOf("m-3"))
    }
}
