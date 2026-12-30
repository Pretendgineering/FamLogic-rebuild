package org.famlogic.feature.shell

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.clock.ClockBackend
import org.famlogic.core.clock.ClockModel
import org.famlogic.core.clock.ClockStyle
import org.famlogic.core.groupdefaults.GroupDefault
import org.famlogic.core.groupdefaults.GroupDefaultsBackend
import org.famlogic.core.groupdefaults.GroupDefaultsModel
import org.famlogic.core.ui.FamTheme
import org.famlogic.core.ui.UiPrefs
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
class AppearanceClockTest {
    @get:Rule val rule = createComposeRule()

    @Test fun theClockChoiceIsOfferedWithWebsNamesAndSaved() {
        val saved = mutableListOf<String>()
        val b = object : ClockBackend {
            override suspend fun style(groupId: String) = ClockStyle.Twelve
            override suspend fun setStyle(groupId: String, style: ClockStyle) { saved += style.id }
        }
        val m = ClockModel({ b }, CoroutineScope(Dispatchers.Unconfined)).also { it.open("g1") }
        rule.setContent { FamTheme(UiPrefs()) { AppearanceCard(UiPrefs(), false, m) {} } }
        rule.onNodeWithText("24-hour").assertExists()
        rule.onNodeWithText("This device's choice").assertExists()
        rule.onNodeWithText("24-hour").performClick()
        assertEquals(listOf("24"), saved)
    }

    @Test fun noClockChoiceWithoutAGroup() {
        rule.setContent { FamTheme(UiPrefs()) { AppearanceCard(UiPrefs(), false, null) {} } }
        rule.onNodeWithText("Appearance").assertExists()
        assertEquals(0, rule.onAllNodesWithText("24-hour").fetchSemanticsNodes().size)
    }

    private class Defaults : GroupDefaultsBackend {
        val log = mutableListOf<String>()
        var now = GroupDefault("display.clock_style", "Clock style", listOf("12", "24", "phone"), "12", null, false)
        override suspend fun list(groupId: String) = listOf(now)
        override suspend fun set(groupId: String, key: String, value: String?, isBoolean: Boolean): GroupDefault { log += "$key $value"; now = now.copy(value = value); return now }
    }

    @Test fun aGroupAdminSetsTheGroupsClockDefaultAndItIsSaid() {
        val d = Defaults()
        val m = GroupDefaultsModel({ d }, CoroutineScope(Dispatchers.Unconfined)).also { it.open("g1") }
        rule.setContent { FamTheme(UiPrefs()) { AppearanceCard(UiPrefs(), false, null, m to "Cedar Home") {} } }
        rule.onNodeWithText("Defaults for Cedar Home").assertExists()
        rule.onNodeWithText("People in this group use these until they choose for themselves. A person's own choice always comes first.").assertExists()
        rule.onNodeWithText("Each person's device").assertExists()
        rule.onAllNodesWithText("24-hour")[0].performClick()
        assertEquals(listOf("display.clock_style 24"), d.log)
        rule.onNodeWithText("Clock style: 24-hour.").assertExists()
        rule.onRoot().captureRoboImage(System.getenv("FAMLOGIC_SHOTS")?.let { "$it/appearance-group-defaults-phone.png" } ?: "build/outputs/appearance-group-defaults-phone.png")
        rule.onNodeWithText("No group default (12-hour)").performClick()
        assertEquals("display.clock_style null", d.log.last())
    }

    @Test fun noGroupDefaultsForAnyoneElse() {
        rule.setContent { FamTheme(UiPrefs()) { AppearanceCard(UiPrefs(), false, null, null) {} } }
        assertEquals(0, rule.onAllNodesWithText("Defaults for Cedar Home").fetchSemanticsNodes().size)
    }
}
