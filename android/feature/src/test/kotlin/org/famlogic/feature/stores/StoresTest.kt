package org.famlogic.feature.stores

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.semantics.SemanticsActions
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.api.models.AisleGrouping
import org.famlogic.core.api.models.ShopKnownItem
import org.famlogic.core.api.models.ShopStore
import org.famlogic.core.stores.NoStoresBackend
import org.famlogic.core.stores.StoreWords
import org.famlogic.core.stores.StoresBackend
import org.famlogic.core.stores.StoresModel
import org.famlogic.core.ui.FamTheme
import org.famlogic.core.ui.UiPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

class FakeStores : StoresBackend by NoStoresBackend {
    val log = mutableListOf<String>()
    var all = mutableListOf(ShopStore("s1", "Cedar Market", listOf("Produce", "Dairy", "Bakery"), listOf(ShopKnownItem("milk", "Dairy"))))
    override suspend fun stores(groupId: String) = all.toList()
    override suspend fun add(groupId: String, name: String): ShopStore { log += "add $name"; return ShopStore("s${all.size + 1}", name, emptyList(), emptyList()).also { all += it } }
    override suspend fun update(groupId: String, storeId: String, name: String, aisles: List<String>): ShopStore {
        log += "aisles ${aisles.joinToString(",")}"
        val s = all.first { it.id == storeId }.copy(name = name, aisles = aisles)
        all = all.map { if (it.id == storeId) s else it }.toMutableList()
        return s
    }
    override suspend fun remove(groupId: String, storeId: String) { log += "remove $storeId"; all.removeAll { it.id == storeId } }
    override suspend fun setItem(groupId: String, storeId: String, name: String, aisle: String): ShopStore {
        log += "item $name $aisle"
        val s = all.first { it.id == storeId }
        val items = s.items.filter { it.name != name } + if (aisle.isEmpty()) emptyList() else listOf(ShopKnownItem(name, aisle))
        return s.copy(items = items).also { n -> all = all.map { if (it.id == storeId) n else it }.toMutableList() }
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h2400dp-xxhdpi")
class StoresTest {
    @get:Rule val rule = createComposeRule()
    private fun model(b: StoresBackend) = StoresModel({ b }, CoroutineScope(Dispatchers.Unconfined)).also { it.open("g1") }

    @Test fun aisleHelpersMatchTheWeb() {
        val l = listOf("A", "B", "C")
        assertEquals(listOf("B", "A", "C"), StoreWords.moveAisle(l, 1, 0))
        assertEquals(listOf("B", "C", "A"), StoreWords.moveAisle(l, 0, -1))
        assertEquals(listOf("A", "C", "B"), StoreWords.moveAisle(l, 1, 3).let { StoreWords.moveAisle(l, 1, -1) })
        assertNull(StoreWords.nudgeAisle(l, 0, true))
        assertEquals(listOf("B", "A", "C"), StoreWords.nudgeAisle(l, 0, false))
        assertEquals("", StoreWords.newAisle(l, " other "))
        assertEquals("", StoreWords.newAisle(l, "a"))
        assertEquals("Frozen foods", StoreWords.newAisle(l, "  Frozen   foods "))
    }

    @Test fun showsAislesAndAddsOne() {
        val b = FakeStores()
        val m = model(b)
        rule.setContent { FamTheme(UiPrefs()) { StoresCard(m, {}) } }
        rule.onNodeWithContentDescription("Produce, aisle 1 of 3").assertExists()
        rule.onNodeWithContentDescription("New aisle").performTextReplacement("Frozen")
        rule.onNodeWithText("Add the aisle").performClick()
        assertEquals(listOf("aisles Produce,Dairy,Bakery,Frozen"), b.log)
    }

    @Test fun aScreenReaderMovesAnAisleWithItsActions() {
        val b = FakeStores()
        val m = model(b)
        rule.setContent { FamTheme(UiPrefs()) { StoresCard(m, {}) } }
        val node = rule.onNodeWithContentDescription("Dairy, aisle 2 of 3").fetchSemanticsNode()
        node.config[SemanticsActions.CustomActions].first { it.label == "Move Dairy up" }.action()
        assertEquals(listOf("aisles Dairy,Produce,Bakery"), b.log)
    }

    @Test fun aRepeatedAisleIsRefusedAndNothingIsSent() {
        val b = FakeStores()
        val m = model(b)
        m.edit(aisleName = "dairy")
        m.addAisle()
        assertEquals(StoreWords.BAD_AISLE, m.state.value.error)
        assertTrue(b.log.isEmpty())
    }

    @Test fun rememberingAndForgettingWhereAnItemIs() {
        val b = FakeStores()
        val m = model(b)
        m.edit(itemName = "bread", itemAisle = "Bakery")
        m.remember()
        m.forget("milk")
        assertEquals(listOf("item bread Bakery", "item milk "), b.log)
        assertEquals(listOf("bread"), m.state.value.store!!.items.map { it.name })
    }

    @Test fun addingARemovingAStore() {
        val b = FakeStores()
        val m = model(b)
        m.edit(storeName = "Lake Grocer")
        m.addStore()
        assertEquals("Lake Grocer", m.state.value.store?.name)
        m.removeStore()
        assertEquals("Cedar Market", m.state.value.store?.name)
        assertEquals(listOf("add Lake Grocer", "remove s2"), b.log)
    }

    @Test fun pictureOfStoresAndAisles() {
        val m = model(FakeStores())
        rule.setContent { FamTheme(UiPrefs()) { StoresCard(m, {}) } }
        rule.onRoot().captureRoboImage(System.getenv("FAMLOGIC_SHOTS")?.let { "$it/stores-aisles-phone.png" } ?: "build/outputs/stores-aisles-phone.png")
    }
}
