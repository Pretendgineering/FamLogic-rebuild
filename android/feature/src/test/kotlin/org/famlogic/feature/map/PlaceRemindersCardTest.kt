package org.famlogic.feature.map

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.api.models.Place
import org.famlogic.core.api.models.PlaceReminder
import org.famlogic.core.api.models.PlaceReminderRequest
import org.famlogic.core.api.models.PurchaseLine
import org.famlogic.core.map.PlaceRemindersBackend
import org.famlogic.core.map.PlaceRemindersModel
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

private class FakeReminders : PlaceRemindersBackend {
    val log = mutableListOf<String>()
    val all = mutableListOf<PlaceReminder>()
    override suspend fun list(groupId: String): List<PlaceReminder> = all.toList()
    override suspend fun add(groupId: String, request: PlaceReminderRequest): PlaceReminder {
        log += "add ${request.direction.value} ${request.text} ask=${request.askPurchase}"
        val r = PlaceReminder("r1", request.placeId, "Corner shop", PlaceReminder.Direction.valueOf(request.direction.value), request.text, request.once ?: false, 30, "", false, request.askPurchase)
        all += r
        return r
    }
    override suspend fun remove(groupId: String, id: String) { log += "remove $id"; all.removeAll { it.id == id } }
    override suspend fun addToPantry(groupId: String, lines: List<PurchaseLine>) { log += "pantry " + lines.joinToString { "${it.name} ${it.quantity}" } }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w390dp-h3000dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlaceRemindersCardTest {
    @get:Rule val rule = createComposeRule()

    private val shop = Place("p1", "m1", true, "Corner shop", "", Place.Color.blue, Place.Shape.circle, org.famlogic.core.api.models.PlacePoint(10.0, 20.0), 100, emptyList(), "", true, "x")

    @Test fun aLeaveReminderAsksWhatWasBoughtAndPantryChangesOnlyOnConfirm() {
        val b = FakeReminders()
        val m = PlaceRemindersModel({ b }, CoroutineScope(Dispatchers.Unconfined)).also { it.open("g1") }
        rule.setContent { FamTheme(UiPrefs(), systemDark = false) { PlaceRemindersCard(m, listOf(shop)) } }
        rule.onNodeWithText("No place reminders yet. Only you see the ones you add.").assertExists()
        rule.onNodeWithText("Corner shop").performClick()
        rule.onNodeWithText("I leave").performClick()
        rule.onNodeWithText("Ask what I bought").performClick()
        rule.onNodeWithText("Save reminder").performClick(); rule.waitForIdle()
        assertEquals("add leave What did you buy? ask=true", b.log.last())
        rule.onNodeWithText("Reminder saved.").assertExists()
        rule.onAllNodesWithText("What did you buy?").assertCountEquals(2) // the reminder and its button
        assertTrue(b.log.none { it.startsWith("pantry") })
    }

    @Test fun theAnswerGoesToPantryOnlyWhenAddedAndAZeroAmountIsRefused() {
        val b = FakeReminders().also { it.all += PlaceReminder("r9", "p1", "Corner shop", PlaceReminder.Direction.leave, "Shop check", false, 30, "", false, true) }
        val m = PlaceRemindersModel({ b }, CoroutineScope(Dispatchers.Unconfined)).also { it.open("g1") }
        rule.setContent { FamTheme(UiPrefs(), systemDark = false) { PlaceRemindersCard(m, listOf(shop)) } }
        rule.onNodeWithText("What did you buy?").performClick(); rule.waitForIdle()
        assertTrue(b.log.none { it.startsWith("pantry") })
        rule.onNodeWithContentDescription("Item").performTextReplacement("Oat milk")
        rule.onNodeWithContentDescription("Amount").performTextReplacement("0")
        rule.onNodeWithText("Add to Pantry").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Give each thing a name and an amount above zero.").assertExists()
        assertTrue(b.log.none { it.startsWith("pantry") })
        rule.onNodeWithContentDescription("Amount").performTextReplacement("2")
        rule.onNodeWithText("Add to Pantry").performClick(); rule.waitForIdle()
        assertEquals("pantry Oat milk 2.0", b.log.last())
        rule.onNodeWithText("Added to Pantry.").assertExists()
    }
}
