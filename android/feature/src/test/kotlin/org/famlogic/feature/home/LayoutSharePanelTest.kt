package org.famlogic.feature.home

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.home.HomeEditor
import org.famlogic.core.home.HomeGrid
import org.famlogic.core.home.HomeState
import org.famlogic.core.home.LayoutPackage
import org.famlogic.core.home.LayoutShareBackend
import org.famlogic.core.home.LayoutShareModel
import org.famlogic.core.home.PackagePage
import org.famlogic.core.home.PackageTile
import org.famlogic.core.home.ShareRow
import org.famlogic.core.home.SharePerson
import org.famlogic.core.home.TileItem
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

private class Fake : LayoutShareBackend {
    val log = mutableListOf<String>()
    val pkg = LayoutPackage(4, 4, listOf(PackagePage("School week", listOf(PackageTile("clock", 2, 1, 0, 0), PackageTile("meals", 2, 1, 2, 0), PackageTile("checklists", 2, 1, 0, 1)))))
    override suspend fun templates(groupId: String) = listOf(ShareRow("tpl1", "Quiet mornings", 1, 2))
    override suspend fun offers(groupId: String, incoming: Boolean) =
        if (incoming) listOf(ShareRow("o1", "Cedar start", 1, 3, from = "m-2", fromName = "Joss Cedar")) else listOf(ShareRow("o2", "Mira's Home", 2, 4, to = "m-3"))
    override suspend fun people(groupId: String) = listOf(SharePerson("m-me", "Mira Cedar"), SharePerson("m-2", "Joss Cedar"), SharePerson("m-3", "Tali Cedar"))
    override suspend fun template(groupId: String, id: String) = pkg
    override suspend fun offer(groupId: String, id: String) = pkg
    override suspend fun keepTemplate(groupId: String, name: String, pkg: LayoutPackage) { log += "keep $name" }
    override suspend fun deleteTemplate(groupId: String, id: String) { log += "delete $id" }
    override suspend fun send(groupId: String, to: String, name: String, pkg: LayoutPackage) { log += "send $to $name" }
    override suspend fun answer(groupId: String, id: String, action: String) { log += "$action $id" }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h2400dp-xxhdpi")
class LayoutSharePanelTest {
    @get:Rule val rule = createComposeRule()
    private val grid = HomeGrid(4, 4, listOf(TileItem("c1", "clock", 2, 1, 0, 0), TileItem("t1", "tasks.mine", 2, 2, 2, 0)))
    private fun share(b: LayoutShareBackend) = LayoutShareModel({ b }, CoroutineScope(Dispatchers.Unconfined)).also { it.open("g1", "m-me") }

    @Test fun layoutsSentToMeTemplatesAndOnesIHaveSentAreAllShown() {
        val m = share(Fake())
        val editor = HomeEditor({ null }, CoroutineScope(Dispatchers.Unconfined))
        rule.setContent { FamTheme(UiPrefs(), systemDark = false) { androidx.compose.foundation.layout.Column { LayoutSharePanel(HomeState.Ready(grid, managed = false, saved = true, arranging = true), editor, m) } } }
        rule.onNodeWithText("Templates and sharing").performClick()
        rule.onNodeWithText("Cedar start from Joss Cedar, 1 page").assertExists()
        rule.onNodeWithText("Quiet mornings, 1 page").assertExists()
        rule.onNodeWithText("Mira's Home to Tali Cedar, waiting").assertExists()
        rule.onNodeWithText("Send your layout to someone").assertExists()
        rule.onRoot().captureRoboImage(System.getenv("FAMLOGIC_SHOTS")?.let { "$it/layout-sharing-phone.png" } ?: "build/outputs/layout-sharing-phone.png")
    }

    @Test fun aPreviewComesFirstAndAddingKeepsEverythingTheOwnerHad() {
        val b = Fake(); val m = share(b)
        val real = HomeEditor({ null }, CoroutineScope(Dispatchers.Unconfined))
        rule.setContent { FamTheme(UiPrefs(), systemDark = false) { androidx.compose.foundation.layout.Column { LayoutSharePanel(HomeState.Ready(grid, managed = false, saved = true, arranging = true), real, m) } } }
        rule.onNodeWithText("Templates and sharing").performClick()
        rule.onNodeWithText("Preview Cedar start").performClick()
        rule.onNodeWithText("What this adds").assertExists()
        rule.onNodeWithText("This adds 1 page with 3 tiles after your own. Nothing you have is changed.").assertExists()
        rule.onNodeWithText("1 tile needs you to choose what it shows.").assertExists()
        assertEquals(emptyList<String>(), b.log)
        rule.onNodeWithText("Add these pages").performClick()
        assertEquals(listOf("accept o1"), b.log)
        assertTrue(m.state.value.loaded == null)
    }

    @Test fun sendingNeedsAPersonThenGoesToTheServer() {
        val b = Fake(); val m = share(b)
        val editor = HomeEditor({ null }, CoroutineScope(Dispatchers.Unconfined))
        rule.setContent { FamTheme(UiPrefs(), systemDark = false) { androidx.compose.foundation.layout.Column { LayoutSharePanel(HomeState.Ready(grid, managed = false, saved = true, arranging = true), editor, m) } } }
        rule.onNodeWithText("Templates and sharing").performClick()
        rule.onNodeWithText("Send").performClick()
        rule.onNodeWithText("Choose who to send it to.").assertExists()
        rule.onNodeWithText("Joss Cedar").performClick()
        m.sendName("Cedar start")
        rule.onNodeWithText("Send").performClick()
        assertEquals(listOf("send m-2 Cedar start"), b.log)
    }
}
