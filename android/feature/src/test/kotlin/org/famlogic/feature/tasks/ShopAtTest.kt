package org.famlogic.feature.tasks

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.api.models.AisleGroup
import org.famlogic.core.api.models.AisleGrouping
import org.famlogic.core.api.models.ShopStore
import org.famlogic.core.stores.NoStoresBackend
import org.famlogic.core.stores.StoresBackend
import org.famlogic.core.stores.StoresModel
import org.famlogic.core.tasks.TaskTab
import org.famlogic.core.tasks.TasksModel
import org.famlogic.core.ui.FamTheme
import org.famlogic.core.ui.UiPrefs
import org.famlogic.feature.shell.FakeTasks
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private class FakeAisles(var stores: List<ShopStore>) : StoresBackend by NoStoresBackend {
    val log = mutableListOf<String>()
    override suspend fun stores(groupId: String) = stores
    override suspend fun aisles(groupId: String, taskId: String) = AisleGrouping("", "", emptyList())
    override suspend fun link(groupId: String, taskId: String, storeId: String): AisleGrouping {
        log += "link $taskId $storeId"
        // Sunscreen is in Sun care, towels are in no known aisle so they come last under Other.
        return if (storeId.isEmpty()) AisleGrouping("", "", emptyList())
        else AisleGrouping(storeId, "Cedar Market", listOf(AisleGroup("Sun care", listOf("i2")), AisleGroup("Other", listOf("i1"))))
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h2400dp-xxhdpi")
class ShopAtTest {
    @get:Rule val rule = createComposeRule()

    private fun show(b: FakeAisles) {
        val tasks = TasksModel({ FakeTasks() }, CoroutineScope(Dispatchers.Unconfined)).also { it.open("g1"); it.selectTab(TaskTab.Checklists) }
        val stores = StoresModel({ b }, CoroutineScope(Dispatchers.Unconfined)).also { it.open("g1") }
        rule.setContent { FamTheme(UiPrefs()) { val s by tasks.state.collectAsState(); TasksScreen(s, tasks, "Cedar family", stores = stores) } }
    }

    @Test fun noStoresMeansTheListLooksAsItAlwaysDid() {
        show(FakeAisles(emptyList()))
        rule.waitForIdle()
        rule.onAllNodesWithText("Shop at").assertCountEquals(0)
        rule.onNodeWithText("Towels").assertExists()
    }

    @Test fun choosingAStoreShowsTheItemsByAisleAndNoStoreShowsThemPlainly() {
        val b = FakeAisles(listOf(ShopStore("s1", "Cedar Market", listOf("Sun care"), emptyList())))
        show(b)
        rule.waitForIdle()
        rule.onNodeWithText("Shop at").assertExists()
        rule.onAllNodesWithText("Sun care").assertCountEquals(0)
        rule.onNodeWithText("Cedar Market").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Sun care in Cedar Market").assertExists()
        rule.onNodeWithContentDescription("Other in Cedar Market").assertExists()
        rule.onRoot().captureRoboImage(System.getenv("FAMLOGIC_SHOTS")?.let { "$it/checklist-by-aisle-phone.png" } ?: "build/outputs/checklist-by-aisle-phone.png")
        rule.onNodeWithText("No store").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("Sun care").assertCountEquals(0)
        assertEquals(listOf("link t3 s1", "link t3 "), b.log)
    }
}
