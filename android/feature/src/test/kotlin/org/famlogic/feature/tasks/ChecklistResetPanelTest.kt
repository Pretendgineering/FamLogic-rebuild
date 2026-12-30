package org.famlogic.feature.tasks

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.api.models.ChecklistReset
import org.famlogic.core.api.models.ChecklistResetRequest
import org.famlogic.core.api.models.ChecklistRound
import org.famlogic.core.api.models.Task
import org.famlogic.core.api.models.TaskAudience
import org.famlogic.core.api.models.TaskWaiting
import org.famlogic.core.tasks.ChecklistResetBackend
import org.famlogic.core.tasks.ChecklistResetModel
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
@Config(sdk = [35], qualifiers = "w390dp-h2200dp-xxhdpi")
class ChecklistResetPanelTest {
    @get:Rule val rule = createComposeRule()

    @Test fun aChecklistCanStartAgainByItselfAndShowsItsFinishedRounds() {
        val sent = mutableListOf<String>()
        var current: ChecklistReset? = ChecklistReset("FREQ=WEEKLY;BYDAY=SA", "2026-12-26T07:00:00", "Europe/London", 3, OffsetDateTime.parse("2026-12-26T07:00:00Z"), true, listOf("k1"), emptyList(), 2)
        val b = object : ChecklistResetBackend {
            override suspend fun reset(groupId: String, taskId: String) = current
            override suspend fun rounds(groupId: String, taskId: String) = listOf(
                ChecklistRound(2, OffsetDateTime.parse("2026-12-19T07:00:00Z"), OffsetDateTime.parse("2026-12-26T07:00:00Z"), ChecklistRound.How.schedule, 4, 5, emptyList()),
                ChecklistRound(1, OffsetDateTime.parse("2026-12-12T07:00:00Z"), OffsetDateTime.parse("2026-12-19T07:00:00Z"), ChecklistRound.How.manual, 5, 5, emptyList()),
            )
            override suspend fun save(groupId: String, taskId: String, request: ChecklistResetRequest): ChecklistReset { sent += request.rule; return current!! }
            override suspend fun stop(groupId: String, taskId: String) { sent += "stop"; current = null }
            override suspend fun startNow(groupId: String, taskId: String) { sent += "now" }
            override suspend fun dayKinds(groupId: String) = listOf("k1" to "School day", "k2" to "Weekend")
        }
        val task = Task(
            id = "t1", revision = 2, kind = Task.Kind.checklist, title = "Morning list", notes = "", priority = Task.Priority.normal, status = Task.Status.open, start = "", due = "",
            assignees = emptyList(), items = emptyList(), prerequisites = emptyList(), waiting = TaskWaiting(false, emptyList(), 0), owner = "m1", `private` = false,
            audience = TaskAudience(TaskAudience.Kind.everyone), completedAt = "", completedBy = "", history = emptyList(),
        )
        val m = ChecklistResetModel({ b }, CoroutineScope(Dispatchers.Unconfined))
        m.open("g1", task)
        rule.setContent { FamTheme(UiPrefs(), systemDark = false) { ChecklistResetPanel(m) } }
        rule.waitForIdle()
        rule.onNodeWithText("Starts again: Morning list").assertExists()
        rule.onNodeWithText("Starts again every Saturday at 07:00.", substring = true).assertExists()
        rule.onNodeWithText("Round 1, ended", substring = true).assertExists()
        File(System.getenv("FAMLOGIC_SHOTS") ?: "build/screenshots").also { it.mkdirs() }.let { rule.onRoot().captureRoboImage(File(it, "checklist-reset-phone.png").path) }
        rule.onNodeWithText("Start a fresh round now").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Stop starting again").performClick()
        rule.waitForIdle()
        assertEquals(listOf("now", "stop"), sent)
        rule.onNodeWithText("It no longer starts again by itself.").assertExists()
    }
}
