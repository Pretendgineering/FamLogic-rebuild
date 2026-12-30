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
import org.famlogic.core.calendar.EventGuestLinksModel
import org.famlogic.core.ui.FamTheme
import org.famlogic.core.ui.UiPrefs
import org.famlogic.feature.shell.FakeCalendar
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h1600dp-xxhdpi")
class EventGuestLinksTest {
    @get:Rule val rule = createComposeRule()

    private fun model(b: FakeCalendar, canEdit: Boolean = true) = EventGuestLinksModel({ b }, CoroutineScope(Dispatchers.Unconfined), "g1", "e1", canEdit)
    private fun show(m: EventGuestLinksModel) = rule.setContent { FamTheme(UiPrefs()) { Column(Modifier.padding(16.dp)) { EventGuestLinksSection(m) } } }

    @Test fun `an organiser makes a link with chosen options, sees it once, and stops it`() {
        val b = FakeCalendar()
        show(model(b))
        rule.waitForIdle()
        rule.onNodeWithText("Guests without an account").assertExists()
        rule.onNodeWithContentDescription("Who is it for (only you see this)").performTextInput("Aunt Rosa")
        rule.onNodeWithText("90 days").performClick()
        rule.onNodeWithText("Show the place").performClick()
        rule.onNodeWithText("2").performClick()
        rule.onNodeWithText("Make a link").performClick()
        rule.waitForIdle()
        assertEquals(listOf("make Aunt Rosa days=90 place=true notes=false extra=2 ask=null"), b.guestLog)
        rule.onNodeWithText("Aunt Rosa: send them this link now. It is not shown again.").assertExists()
        rule.onNodeWithText("https://home.example/#/guest/gl9").assertExists()
        rule.onNodeWithText("No answer yet").assertExists()
        rule.onRoot().captureRoboImage(System.getenv("FAMLOGIC_SHOTS")?.let { "$it/guest-links-phone.png" } ?: "build/outputs/guest-links-phone.png")
        rule.onNodeWithContentDescription("Stop the link for Aunt Rosa").performClick()
        rule.waitForIdle()
        assertEquals("stop gl1", b.guestLog.last())
    }

    @Test fun `a link cannot be made without saying who it is for`() {
        val b = FakeCalendar()
        val m = model(b)
        show(m)
        rule.waitForIdle()
        m.make()
        assertEquals(emptyList<String>(), b.guestLog)
    }

    @Test fun `someone who cannot edit the event has no section`() {
        show(model(FakeCalendar(), canEdit = false))
        rule.waitForIdle()
        rule.onNodeWithText("Guests without an account").assertDoesNotExist()
    }
}
