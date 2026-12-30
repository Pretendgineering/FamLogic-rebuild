package org.famlogic.feature.updates

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.famlogic.core.appupdate.InMemoryUpdateSettings
import org.famlogic.core.appupdate.OfferedBuild
import org.famlogic.core.appupdate.UpdateActions
import org.famlogic.core.appupdate.UpdateState
import org.famlogic.core.appupdate.UpdateWords
import org.famlogic.core.ui.FamTheme
import org.famlogic.core.ui.UiPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val offer = OfferedBuild("org.famlogic.app.dev", "1.0.0-alpha.14", 14, 20_000_000, "ab".repeat(32), "cd".repeat(32))

class FakeUpdates(first: UpdateState, private val after: UpdateState? = null) : UpdateActions {
    override val state = MutableStateFlow(first)
    val log = mutableListOf<String>()
    override suspend fun check() { log += "check"; after?.let { if (log.size > 1) state.value = it } }
    override suspend fun update() { log += "update" }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h1400dp-xxhdpi")
class UpdatesCardTest {
    @get:Rule val rule = createComposeRule()

    private fun show(a: UpdateActions, s: InMemoryUpdateSettings = InMemoryUpdateSettings(), seen: MutableList<Boolean> = mutableListOf()) {
        rule.setContent { FamTheme(UiPrefs()) { UpdatesCard(AppUpdates(a, s) { seen += it }, {}) } }
    }

    @Test fun checksOnOpenAndOffersTheUpdateWithItsNotes() {
        val a = FakeUpdates(UpdateState.Available(offer, "Chat has polls.", null))
        show(a)
        assertEquals(listOf("check"), a.log)
        rule.onNodeWithText("Version 1.0.0-alpha.14 is on your server.").assertExists()
        rule.onNodeWithText("Chat has polls.").assertExists()
        rule.onNodeWithText("Update").performClick()
        assertEquals(listOf("check", "update"), a.log)
    }

    @Test fun anotherUpdaterLooksAfterThisAppAndHasNoUpdateButton() {
        val a = FakeUpdates(UpdateState.Available(offer, null, "Obtainium"), after = UpdateState.Available(offer, null, null))
        val s = InMemoryUpdateSettings()
        show(a, s)
        rule.onNodeWithText(UpdateWords.managedBy("Obtainium")).assertExists()
        assertTrue(rule.onAllNodesWithTextCount("Update") == 0)
        rule.onNodeWithText("Update here instead").performClick()
        assertTrue(s.updateHere)
        assertEquals(listOf("check", "check"), a.log)
        rule.onNodeWithText("Update").assertExists()
    }

    @Test fun serverOlderOffersNothing() {
        val a = FakeUpdates(UpdateState.ServerOlder("0.9.0", "1.0.0"))
        show(a)
        rule.onNodeWithText(UpdateWords.serverOlder("0.9.0", "1.0.0")).assertExists()
        assertTrue(rule.onAllNodesWithTextCount("Update") == 0)
    }

    @Test fun aRejectedFileShowsItsLineWithNoRetry() {
        show(FakeUpdates(UpdateState.Failed(UpdateWords.FILE_MISMATCH, fileRejected = true)))
        rule.onNodeWithText(UpdateWords.FILE_MISMATCH).assertExists()
        assertTrue(rule.onAllNodesWithTextCount("Try again") == 0)
    }

    @Test fun offlineOffersToTryAgain() {
        val a = FakeUpdates(UpdateState.Failed(UpdateWords.OFFLINE, offline = true))
        show(a)
        rule.onNodeWithText("Try again").performClick()
        assertEquals(listOf("check", "check"), a.log)
    }

    @Test fun downloadingShowsProgressInWords() {
        show(FakeUpdates(UpdateState.Downloading(offer, 5_000_000)))
        rule.onNodeWithText("Downloading, 25 percent.").assertExists()
    }

    @Test fun theAutomaticSwitchIsOffAndTellsTheApp() {
        val seen = mutableListOf<Boolean>()
        val s = InMemoryUpdateSettings()
        show(FakeUpdates(UpdateState.UpToDate("1.0.0")), s, seen)
        assertFalse(s.automatic)
        rule.onNodeWithContentDescription(UpdatesWords.AUTOMATIC).performClick()
        assertTrue(s.automatic)
        assertEquals(listOf(true), seen)
        rule.onNodeWithContentDescription(UpdatesWords.AUTOMATIC).performClick()
        assertFalse(s.automatic)
        assertEquals(listOf(true, false), seen)
    }

    @Test fun pictureOfTheUpdatesScreen() {
        show(FakeUpdates(UpdateState.Available(offer, "Chat has polls. Home opens faster.", null)))
        rule.onRoot().captureRoboImage(System.getenv("FAMLOGIC_SHOTS")?.let { "$it/updates-available-phone.png" } ?: "build/outputs/updates-available-phone.png")
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextCount(t: String) =
        onAllNodesWithText(t, substring = false).fetchSemanticsNodes().size
}
