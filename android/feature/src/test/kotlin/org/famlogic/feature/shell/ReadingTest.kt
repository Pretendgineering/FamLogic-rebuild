package org.famlogic.feature.shell

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.sp
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import org.famlogic.core.ui.Fam
import org.famlogic.core.ui.FamTheme
import org.famlogic.core.ui.Reading
import org.famlogic.core.ui.ReadingAlign
import org.famlogic.core.ui.ReadingFont
import org.famlogic.core.ui.ReadingSize
import org.famlogic.core.ui.ReadingSpacing
import org.famlogic.core.ui.ReadingWeight
import org.famlogic.core.ui.ReadingWidth
import org.famlogic.core.ui.UiPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h4200dp-xxhdpi")
class ReadingTest {
    @get:Rule val rule = createComposeRule()

    private fun shot(name: String) = File(System.getenv("FAMLOGIC_SHOTS") ?: "build/screenshots").also { it.mkdirs() }.let { rule.onRoot().captureRoboImage(File(it, name).path) }

    @Test fun eachChoiceIsKeptAndTheRestStayAndBackToStandardClearsThemAll() {
        var prefs by mutableStateOf(UiPrefs())
        rule.setContent { FamTheme(prefs) { AppearanceCard(prefs, false, null) { prefs = it } } }
        rule.onNodeWithText("Back to standard").assertIsNotEnabled()
        rule.onNodeWithText("Atkinson Hyperlegible (clear letters)", substring = true).performClick()
        rule.onNodeWithText("Largest", substring = true).performClick()
        rule.onNodeWithText("Wider", substring = true).performClick()
        rule.onNodeWithText("Bolder", substring = true).performClick()
        rule.onNodeWithText("Always from the left", substring = true).performClick()
        rule.onNodeWithText("Narrower", substring = true).performClick()
        assertEquals(Reading(ReadingFont.Clear, ReadingSize.Largest, ReadingSpacing.Wider, ReadingWeight.Bold, ReadingAlign.Left, ReadingWidth.Narrow), prefs.reading)
        rule.onNodeWithText("Back to standard").assertIsEnabled().performClick()
        assertEquals(Reading(), prefs.reading)
        // It changes only how things look; the view, theme and colours are untouched.
        assertEquals(UiPrefs(), prefs)
    }

    @Test fun textGrowsByTheSameStepsAsTheWebAndTheLettersChange() {
        var prefs by mutableStateOf(UiPrefs())
        var body = 0f
        var title = 0f
        rule.setContent { FamTheme(prefs) { body = Fam.sizes.fontBody.value; title = Fam.sizes.fontTitle.value } }
        for ((size, easy, want) in listOf(
            Triple(ReadingSize.Standard, false, 16f to 28f),
            Triple(ReadingSize.Larger, false, 18f to 31f),
            Triple(ReadingSize.Largest, false, 20f to 34f),
            Triple(ReadingSize.Larger, true, 22f to 37f),
            Triple(ReadingSize.Largest, true, 24f to 40f),
        )) {
            prefs = UiPrefs(mode = if (easy) org.famlogic.core.ui.UiMode.Easy else org.famlogic.core.ui.UiMode.Standard, reading = Reading(size = size))
            rule.waitForIdle()
            assertEquals("body ${size.id} easy=$easy", want.first, body)
            assertEquals("title ${size.id} easy=$easy", want.second, title)
        }
        assertNull(ReadingFont.Standard.family)
        assertNotNull(ReadingFont.Clear.family)
        assertNotNull(ReadingFont.Dyslexia.family)
    }

    @Test fun unknownSavedValuesFallBackToStandard() {
        assertEquals(Reading(), Reading.from("zzz", null, "", "x", "y", "?"))
        assertEquals(Reading(font = ReadingFont.Dyslexia, spacing = ReadingSpacing.Wide), Reading.from("dyslexia", null, "wide", null, null, null))
    }

    @Test fun theBarsKeepTheLettersButNeverTheSizeOrSpacing() {
        val r = Reading(ReadingFont.Dyslexia, ReadingSize.Largest, ReadingSpacing.Wider, ReadingWeight.Bold, ReadingAlign.Left, ReadingWidth.Narrow)
        assertEquals(Reading(font = ReadingFont.Dyslexia), r.forBars())
        var label = 0f
        rule.setContent { FamTheme(UiPrefs(reading = r)) { org.famlogic.core.ui.FamBars { label = Fam.sizes.fontBody.value } } }
        assertEquals(16f, label)
    }

    @Test fun pictures() {
        var prefs by mutableStateOf(UiPrefs())
        rule.setContent { FamTheme(prefs) { AppearanceCard(prefs, false, null) {} } }
        for ((name, r) in listOf(
            "reading-standard" to Reading(),
            "reading-clear-larger" to Reading(ReadingFont.Clear, ReadingSize.Larger, ReadingSpacing.Wide),
            "reading-dyslexia-wider" to Reading(ReadingFont.Dyslexia, ReadingSize.Largest, ReadingSpacing.Wider, ReadingWeight.Bold),
        )) {
            prefs = UiPrefs(reading = r)
            rule.waitForIdle()
            shot("$name-phone.png")
        }
    }
}
