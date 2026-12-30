package org.famlogic.feature.health

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.api.models.HealthEntry
import org.famlogic.core.api.models.HealthGoal
import org.famlogic.core.health.HealthBackend
import org.famlogic.core.health.HealthModel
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

private class FakeGoals : HealthBackend {
    val log = mutableListOf<String>()
    var goals = listOf<HealthGoal>()
    var refuse = ""
    override suspend fun entries(groupId: String) = listOf(
        entry("w1", HealthEntry.Kind.water, "500", "ml", at = "2026-12-23T08:00:00Z"),
        entry("w2", HealthEntry.Kind.water, "2200", "ml", at = "2026-12-24T08:00:00Z"),
    )
    override suspend fun goals(groupId: String) = goals
    override suspend fun setGoal(groupId: String, kind: HealthGoal.Kind, target: String, unit: String) {
        if (refuse.isNotEmpty()) throw ShellProblem(refuse)
        log += "set ${kind.value} $target $unit"
        goals = listOf(HealthGoal(kind, target, unit))
    }
    override suspend fun clearGoal(groupId: String, kind: HealthGoal.Kind) { log += "clear ${kind.value}"; goals = emptyList() }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h4200dp-xxhdpi")
class GoalsTest {
    @get:Rule val rule = createComposeRule()

    private fun show(b: FakeGoals): HealthModel {
        val m = HealthModel({ b }, CoroutineScope(Dispatchers.Unconfined), clock = { Instant.parse("2026-12-24T09:00:00Z") }, zone = ZoneOffset.UTC)
        m.open("g1")
        rule.setContent { FamTheme(UiPrefs()) { Column(Modifier.padding(16.dp)) { HealthCard(m) } } }
        rule.waitForIdle()
        rule.onNodeWithText("Trends").performClick(); rule.waitForIdle()
        return m
    }

    @Test fun aWaterGoalIsSavedShownWithTheDaysItWasReachedAndCleared() {
        val b = FakeGoals()
        show(b)
        rule.onNodeWithText("Your goal", substring = true).assertDoesNotExist()
        rule.onNodeWithContentDescription("Goal a day").performTextReplacement("2000")
        rule.onNodeWithText("Save goal").performClick(); rule.waitForIdle()
        assertEquals("set water 2000 ml", b.log.last())
        rule.onNodeWithText("Your goal: 2000 ml a day. Reached on 1 of the last 14 days.").assertExists()
        rule.onNodeWithText("Clear goal").performClick(); rule.waitForIdle()
        assertEquals("clear water", b.log.last())
        rule.onNodeWithText("Your goal", substring = true).assertDoesNotExist()
    }

    @Test fun aRefusedGoalShowsTheServersWords() {
        val b = FakeGoals().also { it.refuse = "Give a goal above zero." }
        show(b)
        rule.onNodeWithContentDescription("Goal a day").performTextReplacement("0")
        rule.onNodeWithText("Save goal").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Give a goal above zero.").assertExists()
    }
}
