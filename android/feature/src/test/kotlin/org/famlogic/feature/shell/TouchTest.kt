package org.famlogic.feature.shell

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import org.junit.Assert.assertTrue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import org.famlogic.core.ui.Fam
import org.famlogic.core.ui.FamButton
import org.famlogic.core.ui.FamTheme
import org.famlogic.core.ui.Touch
import org.famlogic.core.ui.TouchSize
import org.famlogic.core.ui.UiMode
import org.famlogic.core.ui.UiPrefs
import org.famlogic.core.ui.famClickable
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h5200dp-xxhdpi")
class TouchTest {
    @get:Rule val rule = createComposeRule()

    @Test fun controlsGrowByTheWebsStepsInEitherView() {
        var prefs by mutableStateOf(UiPrefs())
        var min = 0f
        rule.setContent { FamTheme(prefs) { min = Fam.sizes.controlMin.value } }
        for ((mode, size, want) in listOf(
            Triple(UiMode.Standard, TouchSize.Standard, 48f), Triple(UiMode.Standard, TouchSize.Larger, 56f), Triple(UiMode.Standard, TouchSize.Largest, 64f),
            Triple(UiMode.Easy, TouchSize.Standard, 56f), Triple(UiMode.Easy, TouchSize.Larger, 64f), Triple(UiMode.Easy, TouchSize.Largest, 72f),
        )) {
            prefs = UiPrefs(mode = mode, touch = Touch(size = size))
            rule.waitForIdle()
            assertEquals("$mode $size", want, min)
        }
    }

    @Test fun aRepeatPressWithinTheTimeIsIgnoredOnlyWhenAskedFor() {
        var presses = 0
        var prefs by mutableStateOf(UiPrefs())
        rule.setContent { FamTheme(prefs) { FamButton("Go", { presses++ }) } }
        rule.onNodeWithText("Go").performClick(); rule.onNodeWithText("Go").performClick()
        assertEquals(2, presses)
        prefs = UiPrefs(touch = Touch(ignoreRepeat = true))
        rule.waitForIdle()
        presses = 0
        Thread.sleep(Touch.REPEAT_MS + 100)   // the first two presses were just now
        rule.onNodeWithText("Go").performClick(); rule.onNodeWithText("Go").performClick()
        assertEquals(1, presses)
        Thread.sleep(Touch.REPEAT_MS + 100)
        rule.onNodeWithText("Go").performClick()
        assertEquals(2, presses)
    }

    @Test fun theChoicesAreKeptAndBackToStandardClearsThem() {
        var prefs by mutableStateOf(UiPrefs())
        rule.setContent { FamTheme(prefs) { Column { TouchSection(prefs) { prefs = it } } } }
        rule.onNodeWithText("Back to standard touch settings").assertIsNotEnabled()
        rule.onAllNodesWithText("Largest")[1].performClick()
        rule.onNodeWithContentDescription("Thick focus ring for keyboard and switch users").performClick()
        rule.onNodeWithContentDescription("Ignore a second press of the same control within 0.7 seconds").performClick()
        rule.onNodeWithContentDescription("No movement: no animations or transitions").performClick()
        assertEquals(Touch(TouchSize.Largest, thickFocus = true, ignoreRepeat = true, noMovement = true), prefs.touch)
        rule.onNodeWithText("Back to standard touch settings").assertIsEnabled().performClick()
        assertEquals(UiPrefs(), prefs)
        assertEquals(Touch(), Touch.from("zzz", null, "", "x"))
    }

    @Test fun theThickRingShowsOnlyWhereFocusIsAndOnlyWhenAskedFor() {
        val out = File(System.getenv("FAMLOGIC_SHOTS") ?: "build/screenshots").also { it.mkdirs() }
        val source = androidx.compose.foundation.interaction.MutableInteractionSource()
        var prefs by mutableStateOf(UiPrefs(touch = Touch(TouchSize.Largest, thickFocus = true)))
        rule.setContent {
            FamTheme(prefs) {
                Column(Modifier.padding(24.dp)) {
                    FamButton("Save", {})
                    androidx.compose.foundation.layout.Box(
                        Modifier.padding(top = 24.dp).androidx_size().famClickable(interactionSource = source, onClick = {}),
                    )
                    TouchSection(prefs) { prefs = it }
                }
            }
        }
        val tmp = File(System.getProperty("java.io.tmpdir"), "famlogic-touch").also { it.mkdirs() }
        fun look(name: String) = File(tmp, "$name.png").also { rule.onRoot().captureRoboImage(it.path) }.readBytes()
        val blank = look("blank")
        rule.runOnUiThread { source.tryEmit(androidx.compose.foundation.interaction.FocusInteraction.Focus()) }
        rule.waitForIdle()
        val ringed = look("ringed")
        rule.onRoot().captureRoboImage(File(out, "touch-largest-focus-phone.png").path)
        assertTrue("the ring is drawn on the focused control", !blank.contentEquals(ringed))
        prefs = UiPrefs(touch = Touch(TouchSize.Largest, thickFocus = false))
        rule.waitForIdle()
        val offFocused = look("off-focused")
        val focus = androidx.compose.foundation.interaction.FocusInteraction.Focus()
        rule.runOnUiThread { source.tryEmit(androidx.compose.foundation.interaction.FocusInteraction.Unfocus(focus)) }
        rule.waitForIdle()
        assertTrue("without the choice nothing is drawn, focused or not", offFocused.contentEquals(look("off-unfocused")))
    }

    private fun Modifier.androidx_size() = this.then(Modifier.size(120.dp, 64.dp))
}
