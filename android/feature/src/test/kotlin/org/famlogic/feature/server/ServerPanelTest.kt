package org.famlogic.feature.server

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.api.models.AuditChain
import org.famlogic.core.api.models.AuditEntry
import org.famlogic.core.api.models.AuditLog
import org.famlogic.core.api.models.ServerStatus
import org.famlogic.core.server.ServerAdminBackend
import org.famlogic.core.server.ServerAdminModel
import org.famlogic.core.session.ShellProblem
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
import java.time.OffsetDateTime

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h2600dp-xxhdpi")
class ServerPanelTest {
    @get:Rule val rule = createComposeRule()

    @Test fun aServerAdminOpensTheServerWithThePasswordAndReadsItsHealthAndAuditLog() {
        val log = mutableListOf<String>()
        val b = object : ServerAdminBackend {
            override suspend fun unlock(password: String, groupId: String) { if (password != "right password") throw ShellProblem("That password is not right."); log += "unlock" }
            override suspend fun status() = ServerStatus(
                "1.0.0-alpha.13", OffsetDateTime.parse("2026-12-29T10:00:00Z"), 93600, 61, 100_000_000_000, 40_000_000_000, 52_000_000, true, 7, 3, 4_000_000, true, true, false, 0, 0, 0, 2, emptyList(),
                OffsetDateTime.parse("2026-12-30T03:00:00Z"), OffsetDateTime.parse("2026-12-30T03:05:00Z"), null, null,
            )
            override suspend fun checkNewestBackup() = status().also { log += "check" }
            override suspend fun releaseOutbound() = status()
            override suspend fun audit() = AuditLog(listOf(
                AuditEntry("a1", OffsetDateTime.parse("2026-12-30T09:00:00Z"), "elevation.started", false, actor = "mira"),
                AuditEntry("a2", OffsetDateTime.parse("2026-12-30T09:05:00Z"), "delete.retireRecipe", false, actor = "mira", detail = "Soup"),
            ), AuditChain(2, true))
            override suspend fun lock() { log += "lock" }
        }
        val m = ServerAdminModel({ b }, CoroutineScope(Dispatchers.Unconfined))
        rule.setContent { FamTheme(UiPrefs(), systemDark = false) { ServerPanel(m, "g1") } }
        rule.waitForIdle()
        rule.onNodeWithText("Open server administration").assertExists()
        rule.onNodeWithContentDescription("Your password").performTextInput("wrong")
        rule.onNodeWithText("Open server administration").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("That password is not right.").assertExists()
        rule.onNodeWithContentDescription("Your password").performTextReplacement("right password")
        rule.onNodeWithText("Open server administration").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Nothing needs attention.").assertExists()
        rule.onNodeWithText("1.0.0-alpha.13, database schema 61").assertExists()
        rule.onNodeWithText("Turned on Server Admin Mode").assertExists()
        rule.onNodeWithText("Removed: recipe").assertExists()
        rule.onNodeWithText("The chain is whole (2 entries).").assertExists()
        File(System.getenv("FAMLOGIC_SHOTS") ?: "build/screenshots").also { it.mkdirs() }.let { rule.onRoot().captureRoboImage(File(it, "server-phone.png").path) }
        rule.onNodeWithText("Deletions only").performClick()
        rule.onNodeWithText("Turned on Server Admin Mode").assertDoesNotExist()
        rule.onNodeWithText("Removed: recipe").assertExists()
        rule.onNodeWithText("Check newest backup").performClick()
        rule.waitForIdle()
        assertEquals(listOf("unlock", "check"), log)
    }
}
