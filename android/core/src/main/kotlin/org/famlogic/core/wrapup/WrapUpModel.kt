package org.famlogic.core.wrapup

import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Call
import org.famlogic.core.api.apis.WrapupApi
import org.famlogic.core.api.infrastructure.ClientException
import org.famlogic.core.api.models.WrapUpSetting
import org.famlogic.core.api.models.WrapUpToday
import org.famlogic.core.session.ApiProblem
import org.famlogic.core.session.Hardened
import org.famlogic.core.session.ShellProblem

/** Words for the end-of-day wrap-up (the same as web/src/notifications/WrapUp.svelte). */
object WrapUpWords {
    const val TITLE = "End-of-day wrap-up"
    const val ASK = "Tell me how the day went"
    const val NOTE = "The notice shows no details. Open it to read the day."
    val hours = (0..23).toList()
    fun hourWords(h: Int): String = "%02d:00".format(h)
    fun counts(t: WrapUpToday) = "${t.done} finished today. ${t.stillDue} still to do."
    fun tomorrow(t: WrapUpToday): String? =
        if (t.tomorrow.isEmpty()) null else "Tomorrow: ${t.tomorrow.joinToString(", ")}" + (if ((t.moreAfter ?: 0) > 0) " and ${t.moreAfter} more" else "") + "."
}

interface WrapUpBackend {
    suspend fun setting(groupId: String): WrapUpSetting
    suspend fun today(groupId: String): WrapUpToday
    suspend fun set(groupId: String, setting: WrapUpSetting): WrapUpSetting = error("no server")
}

object NoWrapUpBackend : WrapUpBackend {
    override suspend fun setting(groupId: String) = WrapUpSetting(false, 20)
    override suspend fun today(groupId: String) = WrapUpToday("", 0, 0, emptyList())
}

class ApiWrapUpBackend(baseUrl: String, client: Call.Factory = Hardened.client) : WrapUpBackend {
    private val api = WrapupApi(baseUrl, client)
    override suspend fun setting(groupId: String) = guarded { api.getWrapUp(groupId) }
    override suspend fun today(groupId: String) = guarded { api.getWrapUpToday(groupId) }
    override suspend fun set(groupId: String, setting: WrapUpSetting) = guarded { api.setWrapUp(groupId, setting) }

    private suspend fun <T> guarded(block: suspend () -> T): T = try {
        block()
    } catch (e: ClientException) {
        throw if (e.statusCode == 401) ShellProblem("You were signed out. Sign in again.", signedOut = true)
        else ShellProblem(ApiProblem.message(e), forbidden = e.statusCode == 403)
    } catch (e: IOException) {
        throw ShellProblem("Cannot reach the server. Check the connection and try again.", offline = true)
    }
}

data class WrapUpState(
    /** Null until it loads, and when the person is not offered it (a younger person; the server refuses it). */
    val setting: WrapUpSetting? = null,
    val today: WrapUpToday? = null,
    val busy: Boolean = false,
    val error: String = "",
)

/** The optional end-of-day wrap-up: off until the person turns it on for themselves, and it changes nothing. */
class WrapUpModel(
    private val backend: () -> WrapUpBackend?,
    private val scope: CoroutineScope,
    private val onSignedOut: () -> Unit = {},
) {
    private val _state = MutableStateFlow(WrapUpState())
    val state: StateFlow<WrapUpState> = _state
    var groupId: String? = null
        private set

    fun open(groupId: String) {
        if (this.groupId != groupId) _state.value = WrapUpState()
        this.groupId = groupId
        scope.launch {
            val b = backend() ?: return@launch
            try {
                val t = b.today(groupId)
                val s = b.setting(groupId)
                _state.update { it.copy(setting = s, today = t, error = "") }
            } catch (e: ShellProblem) {
                if (e.signedOut) onSignedOut()
                // A refusal means this person is not offered it: leave the section out. Anything else is shown.
                _state.update { it.copy(setting = null, today = null, error = if (e.forbidden || e.signedOut) "" else e.message ?: "Could not load the wrap-up.") }
            }
        }
    }

    fun clear() { groupId = null; _state.value = WrapUpState() }

    fun change(enabled: Boolean = _state.value.setting?.enabled ?: false, hour: Int = _state.value.setting?.hour ?: 20) {
        val g = groupId ?: return
        val next = WrapUpSetting(enabled, hour.coerceIn(0, 23))
        _state.update { it.copy(busy = true, error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                val saved = b.set(g, next)
                _state.update { it.copy(setting = saved) }
            } catch (e: ShellProblem) {
                if (e.signedOut) onSignedOut()
                _state.update { it.copy(error = e.message ?: "Could not save the wrap-up.") }
            }
            _state.update { it.copy(busy = false) }
        }
    }
}
