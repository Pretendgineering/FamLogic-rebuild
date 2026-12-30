package org.famlogic.feature.map

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.api.models.LocationPower
import org.famlogic.core.map.BatteryPlanBackend
import org.famlogic.core.map.BatteryPlanModel
import org.famlogic.core.ui.FamTheme
import org.famlogic.core.ui.UiPrefs
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h1500dp-xxhdpi")
class BatteryPlanCardTest {
    @get:Rule val rule = createComposeRule()

    @Test fun theThreeChoicesAreShownAndASavedPlanSaysSo() {
        val saved = mutableListOf<LocationPower>()
        val b = object : BatteryPlanBackend {
            override suspend fun plan(groupId: String) = LocationPower(20, 10, LocationPower.Saver.off, 0, false)
            override suspend fun save(groupId: String, plan: LocationPower) = plan.also { saved += it }
        }
        val m = BatteryPlanModel({ b }, CoroutineScope(Dispatchers.Unconfined))
        m.open("g1")
        rule.setContent { FamTheme(UiPrefs(), systemDark = false) { BatteryPlanCard(m) } }
        rule.onNodeWithText("Keep reporting as usual", substring = true).assertExists()
        rule.onNodeWithText("Report rarely").assertExists()
        rule.onNodeWithText("Report less often").performClick()
        rule.onNodeWithText("Save battery plan").performClick()
        rule.waitForIdle()
        assertEquals(LocationPower.Saver.saver, saved.single().saver)
        rule.onNodeWithText("Battery plan saved.").assertExists()
        File(System.getenv("FAMLOGIC_SHOTS") ?: "build/screenshots").also { it.mkdirs() }.let { rule.onRoot().captureRoboImage(File(it, "battery-plan-phone.png").path) }
    }

    @Test fun thePrivacyCheckupListsWhatIsSharedAndWhereToChangeIt() {
        val b = object : org.famlogic.core.map.PrivacyCheckupBackend {
            val d = org.famlogic.core.api.models.PrivacyCheckup(listOf(org.famlogic.core.api.models.PrivacyCheckupSection("sharing", "Who sees where I am", listOf(
                org.famlogic.core.api.models.PrivacyCheckupItem("Jonas sees my position.", "map:sharing"), org.famlogic.core.api.models.PrivacyCheckupItem("Nobody sees my battery.")))), "", true)
            override suspend fun checkup(groupId: String) = d
            override suspend fun finish(groupId: String) = d.copy(lastDoneAt = "2026-12-30T10:00:00Z", due = false)
        }
        val m = org.famlogic.core.map.PrivacyCheckupModel({ b }, CoroutineScope(Dispatchers.Unconfined))
        m.open("g1")
        rule.setContent { FamTheme(UiPrefs(), systemDark = false) { PrivacyCheckupCard(m) } }
        rule.onNodeWithText("Take a look at what you share and who can see it.").assertExists()
        rule.onNodeWithText("Jonas sees my position.").assertExists()
        rule.onNodeWithText("Change in Sharing.").assertExists()
        File(System.getenv("FAMLOGIC_SHOTS") ?: "build/screenshots").also { it.mkdirs() }.let { rule.onRoot().captureRoboImage(File(it, "privacy-checkup-phone.png").path) }
        rule.onNodeWithText("I have looked at this").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Thank you. This will be offered again in a year.").assertExists()
    }
}
