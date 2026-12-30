package org.famlogic.core.stores

import org.famlogic.core.session.Hardened
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Call
import org.famlogic.core.api.apis.PantryApi
import org.famlogic.core.api.infrastructure.ApiClient
import org.famlogic.core.api.infrastructure.ClientException
import org.famlogic.core.api.models.AddShopStoreRequest
import org.famlogic.core.api.models.AisleGrouping
import org.famlogic.core.api.models.LinkChecklistStoreRequest
import org.famlogic.core.api.models.SetShopStoreItemRequest
import org.famlogic.core.api.models.ShopStore
import org.famlogic.core.api.models.UpdateShopStoreRequest
import org.famlogic.core.session.ApiProblem
import org.famlogic.core.session.ShellProblem

/** The same wording and rules as web/src/pantry/Stores.svelte and web/src/lib/aisles.ts. */
object StoreWords {
    const val INTRO = "Set the aisles of a store in the order you walk them. A shopping list that names the store is then shown by aisle, with anything unknown last under Other. The list itself is never changed."
    const val NO_ITEMS = "Nothing remembered yet. Tell it where an item is and any list line containing that name goes in that aisle."
    const val BAD_AISLE = "Give an aisle name that is not already in the list. \"Other\" is kept for items with no aisle."

    /** Moves the aisle at [from] to sit before the one at [to] (or to the end when [to] is -1). */
    fun moveAisle(list: List<String>, from: Int, to: Int): List<String> {
        if (from < 0 || from >= list.size || from == to) return list
        val rest = list.filterIndexed { i, _ -> i != from }.toMutableList()
        val at = if (to < 0) rest.size else if (to > from) to - 1 else to
        rest.add(at.coerceIn(0, rest.size), list[from])
        return rest
    }

    /** One place up or down; null at either end. */
    fun nudgeAisle(list: List<String>, i: Int, up: Boolean): List<String>? {
        val j = if (up) i - 1 else i + 1
        if (i < 0 || i >= list.size || j < 0 || j >= list.size) return null
        return list.toMutableList().also { val t = it[i]; it[i] = it[j]; it[j] = t }
    }

    /** An aisle name as typed, or empty when it cannot be used (blank, "Other", or already there). */
    fun newAisle(list: List<String>, typed: String): String {
        val w = typed.trim().replace(Regex("\\s+"), " ")
        val k = w.lowercase()
        if (w.isEmpty() || k == "other" || list.any { it.lowercase() == k }) return ""
        return w
    }

    fun aisleLabel(a: String, i: Int, n: Int) = "$a, aisle ${i + 1} of $n"
}

interface StoresBackend {
    suspend fun stores(groupId: String): List<ShopStore>
    suspend fun add(groupId: String, name: String): ShopStore
    suspend fun update(groupId: String, storeId: String, name: String, aisles: List<String>): ShopStore
    suspend fun remove(groupId: String, storeId: String)
    suspend fun setItem(groupId: String, storeId: String, name: String, aisle: String): ShopStore
    suspend fun aisles(groupId: String, taskId: String): AisleGrouping
    suspend fun link(groupId: String, taskId: String, storeId: String): AisleGrouping
}

object NoStoresBackend : StoresBackend {
    override suspend fun stores(groupId: String): List<ShopStore> = emptyList()
    override suspend fun add(groupId: String, name: String): ShopStore = error("no server")
    override suspend fun update(groupId: String, storeId: String, name: String, aisles: List<String>): ShopStore = error("no server")
    override suspend fun remove(groupId: String, storeId: String) = error("no server")
    override suspend fun setItem(groupId: String, storeId: String, name: String, aisle: String): ShopStore = error("no server")
    override suspend fun aisles(groupId: String, taskId: String): AisleGrouping = error("no server")
    override suspend fun link(groupId: String, taskId: String, storeId: String): AisleGrouping = error("no server")
}

class ApiStoresBackend(baseUrl: String, client: Call.Factory = Hardened.client) : StoresBackend {
    private val api = PantryApi(baseUrl, client)
    override suspend fun stores(groupId: String) = guarded { api.listShopStores(groupId).stores }
    override suspend fun add(groupId: String, name: String) = guarded { api.addShopStore(groupId, AddShopStoreRequest(name)) }
    override suspend fun update(groupId: String, storeId: String, name: String, aisles: List<String>) = guarded { api.updateShopStore(groupId, storeId, UpdateShopStoreRequest(name, aisles)) }
    override suspend fun remove(groupId: String, storeId: String) { guarded { api.deleteShopStore(groupId, storeId) } }
    override suspend fun setItem(groupId: String, storeId: String, name: String, aisle: String) = guarded { api.setShopStoreItem(groupId, storeId, SetShopStoreItemRequest(name, aisle)) }
    override suspend fun aisles(groupId: String, taskId: String) = guarded { api.getChecklistAisles(groupId, taskId) }
    override suspend fun link(groupId: String, taskId: String, storeId: String) = guarded { api.linkChecklistStore(groupId, taskId, LinkChecklistStoreRequest(storeId)) }

    private suspend fun <T> guarded(block: suspend () -> T): T = try {
        block()
    } catch (e: ClientException) {
        throw when (e.statusCode) {
            401 -> ShellProblem("You were signed out. Sign in again.", signedOut = true)
            403 -> ShellProblem("You may not change stores here.")
            400 -> ShellProblem("A store with that name is already here.", conflict = false)
            else -> ShellProblem(ApiProblem.message(e), conflict = e.statusCode == 409)
        }
    } catch (e: IOException) {
        throw ShellProblem("Cannot reach the server. Check the connection and try again.", offline = true)
    }
}

data class StoresState(
    val loaded: Boolean = false,
    val stores: List<ShopStore> = emptyList(),
    val openId: String = "",
    val storeName: String = "",
    val aisleName: String = "",
    val itemName: String = "",
    val itemAisle: String = "",
    val busy: Boolean = false,
    val error: String = "",
    /** How each shopping checklist is shown, by task id. A task with no entry, or no groups, is shown plainly as always. */
    val groupings: Map<String, AisleGrouping> = emptyMap(),
) {
    val store: ShopStore? get() = stores.firstOrNull { it.id == openId }
}

/** Stores and their aisle order. A store keeps its aisles in walking order and remembers which aisle an item name belongs to. */
class StoresModel(
    private val backend: () -> StoresBackend?,
    private val scope: CoroutineScope,
    private val onSignedOut: () -> Unit = {},
) {
    private val _state = MutableStateFlow(StoresState())
    val state: StateFlow<StoresState> = _state
    private var groupId: String? = null

    fun open(groupId: String) {
        if (this.groupId != groupId) _state.value = StoresState()
        this.groupId = groupId
        scope.launch { load() }
    }

    fun clear() { groupId = null; _state.value = StoresState() }

    private fun problem(e: ShellProblem, fallback: String) {
        if (e.signedOut) onSignedOut()
        _state.update { it.copy(error = e.message ?: fallback) }
    }

    private suspend fun load() {
        val b = backend() ?: return
        val g = groupId ?: return
        try {
            val list = b.stores(g)
            _state.update { s -> s.copy(loaded = true, stores = list, openId = s.openId.takeIf { id -> list.any { it.id == id } } ?: list.firstOrNull()?.id.orEmpty(), error = "") }
        } catch (e: ShellProblem) {
            _state.update { it.copy(loaded = true) }
            problem(e, "Could not load the stores.")
        }
    }

    /** Asks how a checklist's items fall into the aisles of its store. Only worth asking once the group has stores. */
    fun loadAisles(taskId: String) {
        val g = groupId ?: return
        if (_state.value.stores.isEmpty()) return
        scope.launch {
            val b = backend() ?: return@launch
            try {
                val r = b.aisles(g, taskId)
                _state.update { it.copy(groupings = it.groupings + (taskId to r)) }
            } catch (e: ShellProblem) { problem(e, "Could not load the aisles.") }
        }
    }

    /** Chooses the store a checklist is shown by; an empty id shows it plainly. The items and their own order are never changed. */
    fun link(taskId: String, storeId: String) {
        val g = groupId ?: return
        scope.launch {
            val b = backend() ?: return@launch
            try {
                val r = b.link(g, taskId, storeId)
                _state.update { it.copy(groupings = it.groupings + (taskId to r)) }
            } catch (e: ShellProblem) { problem(e, "That did not work.") }
        }
    }

    fun choose(id: String) = _state.update { it.copy(openId = id, aisleName = "", itemName = "", itemAisle = "") }
    fun edit(storeName: String? = null, aisleName: String? = null, itemName: String? = null, itemAisle: String? = null) =
        _state.update { it.copy(storeName = storeName ?: it.storeName, aisleName = aisleName ?: it.aisleName, itemName = itemName ?: it.itemName, itemAisle = itemAisle ?: it.itemAisle) }

    private fun act(fallback: String, call: suspend (StoresBackend, String) -> ShopStore?) {
        val g = groupId ?: return
        _state.update { it.copy(busy = true, error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                val r = call(b, g)
                if (r != null) _state.update { s -> s.copy(stores = s.stores.map { if (it.id == r.id) r else it }) }
            } catch (e: ShellProblem) { problem(e, fallback) }
            _state.update { it.copy(busy = false) }
        }
    }

    fun addStore() {
        val n = _state.value.storeName.trim()
        if (n.isEmpty()) return
        val g = groupId ?: return
        _state.update { it.copy(busy = true, error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                val s = b.add(g, n)
                _state.update { st -> st.copy(stores = (st.stores + s).sortedBy { it.name.lowercase() }, openId = s.id, storeName = "") }
            } catch (e: ShellProblem) { problem(e, "Could not add the store.") }
            _state.update { it.copy(busy = false) }
        }
    }

    fun saveAisles(list: List<String>) {
        val s = _state.value.store ?: return
        act("That did not work.") { b, g -> b.update(g, s.id, s.name, list) }
    }

    fun addAisle() {
        val s = _state.value.store ?: return
        val a = StoreWords.newAisle(s.aisles, _state.value.aisleName)
        if (a.isEmpty()) { _state.update { it.copy(error = StoreWords.BAD_AISLE) }; return }
        _state.update { it.copy(aisleName = "") }
        saveAisles(s.aisles + a)
    }

    fun dropAisle(i: Int) { val s = _state.value.store ?: return; saveAisles(s.aisles.filterIndexed { j, _ -> j != i }) }
    fun moveAisle(from: Int, to: Int) { val s = _state.value.store ?: return; val n = StoreWords.moveAisle(s.aisles, from, to); if (n != s.aisles) saveAisles(n) }
    fun nudgeAisle(i: Int, up: Boolean) { val s = _state.value.store ?: return; StoreWords.nudgeAisle(s.aisles, i, up)?.let(::saveAisles) }

    fun removeStore() {
        val g = groupId ?: return
        val s = _state.value.store ?: return
        _state.update { it.copy(busy = true, error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                b.remove(g, s.id)
                _state.update { st -> val rest = st.stores.filter { it.id != s.id }; st.copy(stores = rest, openId = rest.firstOrNull()?.id.orEmpty()) }
            } catch (e: ShellProblem) { problem(e, "That did not work.") }
            _state.update { it.copy(busy = false) }
        }
    }

    fun remember() {
        val st = _state.value
        val s = st.store ?: return
        val n = st.itemName.trim()
        if (n.isEmpty() || st.itemAisle.isEmpty()) return
        _state.update { it.copy(itemName = "") }
        act("That did not work.") { b, g -> b.setItem(g, s.id, n, st.itemAisle) }
    }

    fun forget(name: String) {
        val s = _state.value.store ?: return
        act("That did not work.") { b, g -> b.setItem(g, s.id, name, "") }
    }
}
