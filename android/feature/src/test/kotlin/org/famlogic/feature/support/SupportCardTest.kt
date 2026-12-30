package org.famlogic.feature.support

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.session.ShellProblem
import org.famlogic.core.support.NoSupportBackend
import org.famlogic.core.support.SupportBackend
import org.famlogic.core.support.SupportModel
import org.famlogic.core.support.SupportWords
import org.famlogic.core.ui.FamTheme
import org.famlogic.core.ui.UiPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private class FakeSupport(var fail: ShellProblem? = null) : SupportBackend by NoSupportBackend {
    val asked = mutableListOf<String>()
    override suspend fun report(words: String): String {
        fail?.let { throw it }
        asked += words
        return "FamLogic report\nApp: FamLogic 1.0.0\nDevice: Android 15\nWhat happened: $words"
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h1400dp-xxhdpi")
class SupportCardTest {
    @get:Rule val rule = createComposeRule()
    private fun model(b: SupportBackend) = SupportModel({ b }, CoroutineScope(Dispatchers.Unconfined))

    @Test fun makesTheReportFromTheWordsAndShowsItToRead() {
        val b = FakeSupport()
        val m = model(b)
        rule.setContent { FamTheme(UiPrefs()) { SupportCard(m) } }
        rule.onNodeWithContentDescription(SupportWords.WORDS).performTextReplacement("The map did not open")
        rule.onNodeWithText("Make the report").performClick()
        assertEquals(listOf("The map did not open"), b.asked)
        rule.onNodeWithContentDescription("The report").assertExists()
        rule.onNodeWithText("Copy").assertExists()
        rule.onNodeWithText("Save as a file").assertExists()
        rule.onRoot().captureRoboImage(System.getenv("FAMLOGIC_SHOTS")?.let { "$it/report-a-problem-phone.png" } ?: "build/outputs/report-a-problem-phone.png")
    }

    @Test fun nothingIsShownBeforeTheReportIsMadeAndAFailureSaysSo() {
        val m = model(FakeSupport(ShellProblem(SupportWords.COULD_NOT_MAKE)))
        rule.setContent { FamTheme(UiPrefs()) { SupportCard(m) } }
        assertEquals(0, rule.onAllNodesWithText("Copy").fetchSemanticsNodes().size)
        rule.onNodeWithText("Make the report").performClick()
        rule.onNodeWithText(SupportWords.COULD_NOT_MAKE).assertExists()
        assertEquals("", m.state.value.text)
    }

    @Test fun theWordsAreCappedAtTwoThousand() {
        val m = model(FakeSupport())
        m.edit("x".repeat(2500))
        assertEquals(SupportWords.MAX_WORDS, m.state.value.words.length)
        assertTrue(m.state.value.note.isEmpty())
    }
}
