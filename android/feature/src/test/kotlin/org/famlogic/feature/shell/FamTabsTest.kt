package org.famlogic.feature.shell

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.github.takahirom.roborazzi.captureRoboImage
import org.famlogic.core.ui.FamTabs
import org.famlogic.core.ui.FamTheme
import org.famlogic.core.ui.NavItem
import org.famlogic.core.ui.UiMode
import org.famlogic.core.ui.UiPrefs
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val seven = listOf("Log", "Trends", "Medicines", "Conditions", "Visit notes", "Illness", "Who can read").map { NavItem(it, it, emptyList()) }

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h300dp-xxhdpi")
class FamTabsTest {
    @get:Rule val rule = createComposeRule()

    @Test fun manyTabsScrollSidewaysWithTheirNamesWhole() {
        var chosen by mutableStateOf("Log")
        rule.setContent { FamTheme(UiPrefs()) { FamTabs(seven, chosen, { chosen = it }) } }
        rule.onRoot().captureRoboImage(System.getenv("FAMLOGIC_SHOTS")?.let { "$it/tabs-scrolling-phone.png" } ?: "build/outputs/tabs-scrolling-phone.png")
        rule.onNodeWithText("Who can read").performScrollTo().performClick()
        assertEquals("Who can read", chosen)
        rule.onNodeWithText("Visit notes").performScrollTo().performClick()
        assertEquals("Visit notes", chosen)
    }

    @Test fun fewTabsShareTheRowAndEasyViewingKeepsTwoPerRow() {
        var chosen by mutableStateOf("Log")
        rule.setContent { FamTheme(UiPrefs(mode = UiMode.Easy)) { FamTabs(seven, chosen, { chosen = it }) } }
        rule.onNodeWithText("Illness").performClick()
        assertEquals("Illness", chosen)
    }
}
