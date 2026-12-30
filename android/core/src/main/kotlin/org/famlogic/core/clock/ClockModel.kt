package org.famlogic.core.clock

import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Call
import org.famlogic.core.api.apis.SettingsApi
import org.famlogic.core.api.infrastructure.ApiClient
import org.famlogic.core.api.infrastructure.ClientException
import org.famlogic.core.api.models.SetMySettingRequest
import org.famlogic.core.session.ShellProblem

/** The person's own clock style in a group (the "display.clock_style" setting): 12-hour by default, 24-hour, or the device's own way. */
enum class ClockStyle(val id: String, val label: String) {
    Twelve("12", "12-hour"),
    TwentyFour("24", "24-hour"),
    Phone("phone", "This device's choice");

    companion object {
        fun from(value: Any?): ClockStyle = entries.firstOrNull { it.id == value } ?: Twelve
    }
}

object ClockFormat {
    const val KEY = "display.clock_style"

    /** Whether a clock shows 24 hours. A tile's own choice wins over the person's style, and the device's way is the fallback for "phone". */
    fun hour24(style: ClockStyle, tileChoice: Boolean?, deviceIs24: Boolean): Boolean =
        tileChoice ?: if (style == ClockStyle.Phone) deviceIs24 else style == ClockStyle.TwentyFour
}

interface ClockBackend {
    suspend fun style(groupId: String): ClockStyle
    suspend fun setStyle(groupId: String, style: ClockStyle)
}

object NoClockBackend : ClockBackend {
    override suspend fun style(groupId: String) = ClockStyle.Twelve
    override suspend fun setStyle(groupId: String, style: ClockStyle) = error("no server")
}

class ApiClockBackend(baseUrl: String, client: Call.Factory = ApiClient.defaultClient) : ClockBackend {
    private val api = SettingsApi(baseUrl, client)
    override suspend fun style(groupId: String) = guarded { ClockStyle.from(api.listMySettings(groupId).settings.firstOrNull { it.key == ClockFormat.KEY }?.value) }
    override suspend fun setStyle(groupId: String, style: ClockStyle) { guarded { api.setMySetting(groupId, ClockFormat.KEY, SetMySettingRequest(style.id)) } }

    private suspend fun <T> guarded(block: suspend () -> T): T = try {
        block()
    } catch (e: ClientException) {
        throw when (e.statusCode) {
            401 -> ShellProblem("You were signed out. Sign in again.", signedOut = true)
            else -> ShellProblem("Could not save the clock choice.")
        }
    } catch (e: IOException) {
        throw ShellProblem("Cannot reach the server. Check the connection and try again.", offline = true)
    }
}

data class ClockState(val style: ClockStyle = ClockStyle.Twelve, val error: String = "")

class ClockModel(
    private val backend: () -> ClockBackend?,
    private val scope: CoroutineScope,
    private val onSignedOut: () -> Unit = {},
) {
    private val _state = MutableStateFlow(ClockState())
    val state: StateFlow<ClockState> = _state
    private var groupId: String? = null

    fun open(groupId: String) {
        if (this.groupId != groupId) _state.value = ClockState()
        this.groupId = groupId
        scope.launch {
            val b = backend() ?: return@launch
            try { _state.update { it.copy(style = b.style(groupId), error = "") } } catch (e: ShellProblem) { if (e.signedOut) onSignedOut() }
        }
    }

    fun clear() { groupId = null; _state.value = ClockState() }

    /** Shows the choice at once and keeps it on the server; if that fails the old choice comes back with the reason. */
    fun choose(style: ClockStyle) {
        val g = groupId ?: return
        val before = _state.value.style
        _state.value = ClockState(style)
        scope.launch {
            val b = backend() ?: return@launch
            try { b.setStyle(g, style) } catch (e: ShellProblem) {
                if (e.signedOut) onSignedOut()
                _state.value = ClockState(before, e.message ?: "Could not save the clock choice.")
            }
        }
    }
}
