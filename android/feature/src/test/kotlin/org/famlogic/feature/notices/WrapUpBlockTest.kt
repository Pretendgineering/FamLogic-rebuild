package org.famlogic.feature.notices

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.api.models.WrapUpSetting
import org.famlogic.core.api.models.WrapUpToday
import org.famlogic.core.session.ShellProblem
import org.famlogic.core.ui.FamTheme
import org.famlogic.core.ui.UiPrefs
import org.famlogic.core.wrapup.WrapUpBackend
import org.famlogic.core.wrapup.WrapUpModel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private class FakeWrapUp(var refuse: Boolean = false) : WrapUpBackend {
    val log = mutableListOf<String>()
    var now = WrapUpSetting(false, 20)
    override suspend fun setting(groupId: String) = if (refuse) throw ShellProblem("You cannot do that here.", forbidden = true) else now
    override suspend fun today(groupId: String) = if (refuse) throw ShellProblem("You cannot do that here.", forbidden = true)
        else WrapUpToday("2026-12-20", 3, 2, listOf("Swim", "Dentist"), 1)
    override suspend fun set(groupId: String, setting: WrapUpSetting): WrapUpSetting { log += "set ${setting.enabled} ${setting.hour}"; now = setting; return setting }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w390dp-h3000dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WrapUpBlockTest {
    @get:Rule val rule = createComposeRule()

    private fun model(b: WrapUpBackend) = WrapUpModel({ b }, CoroutineScope(Dispatchers.Unconfined)).also { it.open("g1") }

    @Test fun itIsOffUntilTurnedOnThenAnHourIsChosenAndTheDayIsRead() {
        val b = FakeWrapUp()
        val m = model(b)
        rule.setContent { FamTheme(UiPrefs(), systemDark = false) { WrapUpBlock(m) } }
        rule.onNodeWithText("3 finished today. 2 still to do.").assertExists()
        rule.onNodeWithText("Tomorrow: Swim, Dentist and 1 more.").assertExists()
        rule.onNodeWithText("Each day at").assertDoesNotExist()
        rule.onNodeWithText("Tell me how the day went").performClick(); rule.waitForIdle()
        assertEquals("set true 20", b.log.last())
        rule.onNodeWithText("Each day at").assertExists()
        rule.onNodeWithText("07:00").performClick(); rule.waitForIdle()
        assertEquals("set true 7", b.log.last())
    }

    @Test fun aPersonWhoIsNotOfferedItSeesNothing() {
        val m = model(FakeWrapUp(refuse = true))
        rule.setContent { FamTheme(UiPrefs(), systemDark = false) { WrapUpBlock(m) } }
        rule.onNodeWithText("End-of-day wrap-up").assertDoesNotExist()
    }
}
