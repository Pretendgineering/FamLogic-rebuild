package org.famlogic.core.map

import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Call
import org.famlogic.core.api.apis.MapApi
import org.famlogic.core.api.apis.PantryApi
import org.famlogic.core.api.infrastructure.ClientException
import org.famlogic.core.api.models.ConfirmPurchaseRequest
import org.famlogic.core.api.models.Place
import org.famlogic.core.api.models.PlaceReminder
import org.famlogic.core.api.models.PlaceReminderRequest
import org.famlogic.core.api.models.PurchaseLine
import org.famlogic.core.session.ApiProblem
import org.famlogic.core.session.Hardened
import org.famlogic.core.session.ShellProblem

/** Words for a person's own place reminders (the same as web/src/map/PlaceReminders.svelte). */
object PlaceReminderWords {
    const val TITLE = "My reminders"
    const val EMPTY = "No place reminders yet. Only you see the ones you add."
    const val ASK_TEXT = "What did you buy?"
    const val PANTRY_NOTE = "Nothing goes to Pantry until you press Add to Pantry."
    fun line(r: PlaceReminder): String =
        (if (r.direction == PlaceReminder.Direction.leave) "When I leave" else "When I arrive at") + " ${r.placeName.ifEmpty { "a place that is gone" }}" +
            (if (r.once) ", once" else "") + (if (r.done) ", done" else "")
}

interface PlaceRemindersBackend {
    suspend fun list(groupId: String): List<PlaceReminder>
    suspend fun add(groupId: String, request: PlaceReminderRequest): PlaceReminder = error("no server")
    suspend fun remove(groupId: String, id: String): Unit = error("no server")
    /** Puts what was bought into Pantry. Only called when the person confirms. */
    suspend fun addToPantry(groupId: String, lines: List<PurchaseLine>): Unit = error("no server")
}

object NoPlaceRemindersBackend : PlaceRemindersBackend {
    override suspend fun list(groupId: String): List<PlaceReminder> = emptyList()
}

class ApiPlaceRemindersBackend(baseUrl: String, client: Call.Factory = Hardened.client) : PlaceRemindersBackend {
    private val api = MapApi(baseUrl, client)
    private val pantry = PantryApi(baseUrl, client)
    override suspend fun list(groupId: String) = guarded { api.listPlaceReminders(groupId).reminders }
    override suspend fun add(groupId: String, request: PlaceReminderRequest) = guarded { api.createPlaceReminder(groupId, request) }
    override suspend fun remove(groupId: String, id: String) = guarded { api.removePlaceReminder(groupId, id) }
    override suspend fun addToPantry(groupId: String, lines: List<PurchaseLine>) { guarded { pantry.confirmPurchase(groupId, ConfirmPurchaseRequest(lines)) } }

    private suspend fun <T> guarded(block: suspend () -> T): T = try {
        block()
    } catch (e: ClientException) {
        throw if (e.statusCode == 401) ShellProblem("You were signed out. Sign in again.", signedOut = true)
        else ShellProblem(ApiProblem.message(e), forbidden = e.statusCode == 403)
    } catch (e: IOException) {
        throw ShellProblem("Cannot reach the server. Check the connection and try again.", offline = true)
    }
}

data class BoughtLine(val name: String = "", val quantity: String = "1", val unit: String = "")

data class PlaceRemindersState(
    val loaded: Boolean = false,
    val reminders: List<PlaceReminder> = emptyList(),
    // The form for a new reminder.
    val placeId: String = "",
    val leave: Boolean = false,
    val text: String = "",
    val ask: Boolean = false,
    val once: Boolean = false,
    // The shop answer, for one reminder at a time.
    val answering: String = "",
    val lines: List<BoughtLine> = emptyList(),
    val note: String = "",
    val busy: Boolean = false,
    val error: String = "",
) {
    val canSave get() = placeId.isNotEmpty() && (text.isNotBlank() || (ask && leave))
}

/** A person's own "when I arrive" and "when I leave" notes. A leave note can ask what was bought; the answer reaches Pantry only on confirm. */
class PlaceRemindersModel(
    private val backend: () -> PlaceRemindersBackend?,
    private val scope: CoroutineScope,
    private val onSignedOut: () -> Unit = {},
) {
    private val _state = MutableStateFlow(PlaceRemindersState())
    val state: StateFlow<PlaceRemindersState> = _state
    var groupId: String? = null
        private set

    fun open(groupId: String) {
        if (this.groupId != groupId) _state.value = PlaceRemindersState()
        this.groupId = groupId
        scope.launch {
            val b = backend() ?: return@launch
            try {
                _state.update { it.copy(loaded = true, reminders = b.list(groupId), error = "") }
            } catch (e: ShellProblem) { problem(e, "Could not load your reminders.") }
        }
    }

    fun clear() { groupId = null; _state.value = PlaceRemindersState() }

    private fun problem(e: ShellProblem, fallback: String) {
        if (e.signedOut) onSignedOut()
        _state.update { it.copy(loaded = true, error = e.message ?: fallback) }
    }

    fun edit(f: (PlaceRemindersState) -> PlaceRemindersState) = _state.update(f)

    private fun act(fallback: String, block: suspend (PlaceRemindersBackend, String) -> Unit) {
        val g = groupId ?: return
        _state.update { it.copy(busy = true, error = "", note = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try { block(b, g) } catch (e: ShellProblem) { problem(e, fallback) }
            _state.update { it.copy(busy = false) }
        }
    }

    fun save() {
        val s = _state.value
        if (!s.canSave) return
        val said = s.text.trim().ifEmpty { PlaceReminderWords.ASK_TEXT }
        val dir = if (s.leave) PlaceReminderRequest.Direction.leave else PlaceReminderRequest.Direction.arrive
        val req = PlaceReminderRequest(s.placeId, dir, said, once = s.once.takeIf { it }, askPurchase = (s.ask && s.leave).takeIf { it })
        act("Could not save the reminder.") { b, g ->
            val r = b.add(g, req)
            _state.update { it.copy(reminders = it.reminders + r, text = "", ask = false, note = "Reminder saved.") }
        }
    }

    fun remove(r: PlaceReminder) = act("Could not remove the reminder.") { b, g ->
        b.remove(g, r.id)
        _state.update { it.copy(reminders = it.reminders.filter { x -> x.id != r.id }, answering = it.answering.takeIf { a -> a != r.id }.orEmpty()) }
    }

    fun answer(r: PlaceReminder) = _state.update { it.copy(answering = r.id, lines = listOf(BoughtLine())) }
    fun notNow() = _state.update { it.copy(answering = "", lines = emptyList()) }
    fun addLine() = _state.update { it.copy(lines = it.lines + BoughtLine()) }
    fun editLine(i: Int, f: (BoughtLine) -> BoughtLine) = _state.update { s -> s.copy(lines = s.lines.mapIndexed { j, l -> if (j == i) f(l) else l }) }

    /** Sends the list to Pantry. Nothing is sent before this, and an empty or zero amount line is refused here. */
    fun addToPantry() {
        val bought = _state.value.lines.filter { it.name.isNotBlank() }.map { PurchaseLine(it.name.trim(), it.quantity.trim().toDoubleOrNull() ?: 0.0, it.unit.trim().ifEmpty { null }) }
        if (bought.isEmpty() || bought.any { it.quantity <= 0.0 }) {
            _state.update { it.copy(error = "Give each thing a name and an amount above zero.") }
            return
        }
        act("Could not add to Pantry.") { b, g ->
            b.addToPantry(g, bought)
            _state.update { it.copy(answering = "", lines = emptyList(), note = "Added to Pantry.") }
        }
    }
}
