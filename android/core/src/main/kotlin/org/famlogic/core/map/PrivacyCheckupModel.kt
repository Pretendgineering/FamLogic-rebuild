package org.famlogic.core.map

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Call
import org.famlogic.core.api.apis.MapApi
import org.famlogic.core.api.infrastructure.ClientException
import org.famlogic.core.api.models.PrivacyCheckup
import org.famlogic.core.session.ApiProblem
import org.famlogic.core.session.Hardened
import org.famlogic.core.session.ShellProblem

/** The yearly privacy check-up: who can see what about me, read fresh from my own settings. It changes nothing itself. */
interface PrivacyCheckupBackend {
    suspend fun checkup(groupId: String): PrivacyCheckup
    suspend fun finish(groupId: String): PrivacyCheckup
}

object NoPrivacyCheckupBackend : PrivacyCheckupBackend {
    override suspend fun checkup(groupId: String): PrivacyCheckup = error("no server")
    override suspend fun finish(groupId: String): PrivacyCheckup = error("no server")
}

class ApiPrivacyCheckupBackend(baseUrl: String, client: Call.Factory = Hardened.client) : PrivacyCheckupBackend {
    private val api = MapApi(baseUrl, client)
    override suspend fun checkup(groupId: String) = guarded { api.getPrivacyCheckup(groupId) }
    override suspend fun finish(groupId: String) = guarded { api.finishPrivacyCheckup(groupId) }

    private suspend fun <T> guarded(block: suspend () -> T): T = try {
        block()
    } catch (e: java.io.IOException) {
        throw ShellProblem("Cannot reach the server. Check the connection and try again.", offline = true)
    } catch (e: ClientException) {
        throw if (e.statusCode == 401) ShellProblem("You were signed out. Sign in again.", signedOut = true) else ShellProblem(ApiProblem.message(e), conflict = e.statusCode == 409)
    }
}

/** The same words as web/src/map/Checkup.svelte. */
object CheckupWords {
    private val screens = mapOf("map:sharing" to "Sharing", "map:zones" to "Private zones", "map:history" to "History", "map:journeys" to "Journeys", "safety:contacts" to "Safety")
    fun where(code: String?) = code?.let { "Change in ${screens[it] ?: "its own screen"}." }
    fun intro(c: PrivacyCheckup) = if (c.due) (if (c.lastDoneAt.isNotEmpty()) "It has been a year since your last privacy check-up." else "Take a look at what you share and who can see it.")
        else "You finished this on ${c.lastDoneAt.take(10)}. It is here whenever you want to look again."
    const val ABOUT = "This only reads your own choices. Nothing changes until you change it where it lives."
    const val THANKS = "Thank you. This will be offered again in a year."
}

data class PrivacyCheckupState(val loaded: Boolean = false, val data: PrivacyCheckup? = null, val busy: Boolean = false, val error: String = "", val note: String = "")

class PrivacyCheckupModel(
    private val backend: () -> PrivacyCheckupBackend?,
    private val scope: CoroutineScope,
    private val onSignedOut: () -> Unit = {},
) {
    private val _state = MutableStateFlow(PrivacyCheckupState())
    val state: StateFlow<PrivacyCheckupState> = _state
    private var groupId: String? = null

    fun open(groupId: String) {
        if (this.groupId == groupId && _state.value.loaded) return
        this.groupId = groupId
        _state.value = PrivacyCheckupState()
        scope.launch {
            val b = backend() ?: return@launch
            try { _state.update { it.copy(loaded = true, data = b.checkup(groupId)) } } catch (e: ShellProblem) { fail(e, "Could not load this.") }
        }
    }

    fun clear() { groupId = null; _state.value = PrivacyCheckupState() }

    private fun fail(e: ShellProblem, fallback: String) {
        if (e.signedOut) onSignedOut()
        _state.update { it.copy(busy = false, loaded = true, error = e.message ?: fallback) }
    }

    fun finish() {
        val g = groupId ?: return
        _state.update { it.copy(busy = true, error = "", note = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try { _state.update { it.copy(busy = false, data = b.finish(g), note = CheckupWords.THANKS) } } catch (e: ShellProblem) { fail(e, "That did not work. Try again.") }
        }
    }
}
