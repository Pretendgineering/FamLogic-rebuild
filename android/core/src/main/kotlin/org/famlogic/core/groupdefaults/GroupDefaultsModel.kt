package org.famlogic.core.groupdefaults

import org.famlogic.core.session.Hardened
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.Call
import org.famlogic.core.api.apis.SettingsApi
import org.famlogic.core.api.infrastructure.ApiClient
import org.famlogic.core.api.infrastructure.ClientException
import org.famlogic.core.api.models.GroupSettingDefault
import org.famlogic.core.api.models.SetMySettingRequest
import org.famlogic.core.session.ShellProblem

/** One personal setting a Group Admin can give a default to: a choose-one or an on and off setting. */
data class GroupDefault(
    val key: String,
    val label: String,
    val choices: List<String>,
    /** What people get when the group has no default of its own, as a choice. */
    val standard: String,
    /** The group's default, or null when the group has none. */
    val value: String?,
    val isBoolean: Boolean,
)

object GroupDefaultWords {
    const val NOTE = "People in this group use these until they choose for themselves. A person's own choice always comes first."
    const val COULD_NOT_LOAD = "Could not load the group defaults."
    const val COULD_NOT_SAVE = "Could not save the group default."
    fun title(groupName: String) = "Defaults for $groupName"
    fun none(key: String, standard: String) = "No group default (${choice(key, standard)})"

    private val named = mapOf(
        "display.clock_style" to mapOf("12" to "12-hour", "24" to "24-hour", "phone" to "Each person's device"),
    )

    fun choice(key: String, value: String): String = named[key]?.get(value) ?: when (value) { "true" -> "On"; "false" -> "Off"; else -> value }
    fun saved(label: String, key: String, value: String?) = "$label: " + (if (value == null) "no group default" else choice(key, value)) + "."
}

interface GroupDefaultsBackend {
    suspend fun list(groupId: String): List<GroupDefault>
    /** Sets the default, or clears it when [value] is null; returns the setting as it now stands. */
    suspend fun set(groupId: String, key: String, value: String?, isBoolean: Boolean): GroupDefault
}

object NoGroupDefaultsBackend : GroupDefaultsBackend {
    override suspend fun list(groupId: String) = emptyList<GroupDefault>()
    override suspend fun set(groupId: String, key: String, value: String?, isBoolean: Boolean) = error("no server")
}

private fun GroupSettingDefault.toDefault(): GroupDefault? {
    val isBoolean = type == GroupSettingDefault.Type.boolean
    val choices = if (isBoolean) listOf("true", "false") else if (type == GroupSettingDefault.Type.`enum`) allowed?.map { it.toString() }.orEmpty() else emptyList()
    if (choices.isEmpty()) return null
    return GroupDefault(key, label, choices, catalogDefault.toString(), `value`?.toString(), isBoolean)
}

class ApiGroupDefaultsBackend(baseUrl: String, client: Call.Factory = Hardened.client) : GroupDefaultsBackend {
    private val api = SettingsApi(baseUrl, client)
    override suspend fun list(groupId: String) = guarded(GroupDefaultWords.COULD_NOT_LOAD) { api.listGroupSettingDefaults(groupId).settings.mapNotNull { it.toDefault() } }
    override suspend fun set(groupId: String, key: String, value: String?, isBoolean: Boolean): GroupDefault = guarded(GroupDefaultWords.COULD_NOT_SAVE) {
        val now = if (value == null) api.clearGroupSettingDefault(groupId, key)
        else api.setGroupSettingDefault(groupId, key, SetMySettingRequest(if (isBoolean) value == "true" else value))
        now.toDefault() ?: error("not a choice setting")
    }

    private suspend fun <T> guarded(failure: String, block: suspend () -> T): T = try {
        block()
    } catch (e: ClientException) {
        throw when (e.statusCode) {
            401 -> ShellProblem("You were signed out. Sign in again.", signedOut = true)
            else -> ShellProblem(failure)
        }
    } catch (e: IOException) {
        throw ShellProblem("Cannot reach the server. Check the connection and try again.", offline = true)
    }
}

data class GroupDefaultsState(val loaded: Boolean = false, val settings: List<GroupDefault> = emptyList(), val saved: String = "", val error: String = "")

/** A Group Admin's defaults for personal settings. Only a Group Admin opens it; the server enforces that too. */
class GroupDefaultsModel(
    private val backend: () -> GroupDefaultsBackend?,
    private val scope: CoroutineScope,
    private val onSignedOut: () -> Unit = {},
) {
    private val _state = MutableStateFlow(GroupDefaultsState())
    val state: StateFlow<GroupDefaultsState> = _state
    private var groupId: String? = null

    fun open(groupId: String) {
        if (this.groupId != groupId) _state.value = GroupDefaultsState()
        this.groupId = groupId
        load()
    }

    fun clear() { groupId = null; _state.value = GroupDefaultsState() }

    private fun load() {
        val g = groupId ?: return
        scope.launch {
            val b = backend() ?: return@launch
            try { _state.value = _state.value.copy(loaded = true, settings = b.list(g)) } catch (e: ShellProblem) {
                if (e.signedOut) onSignedOut()
                _state.value = _state.value.copy(loaded = true, error = e.message ?: GroupDefaultWords.COULD_NOT_LOAD)
            }
        }
    }

    /** Gives [key] the default [value], or takes the group's default away when [value] is null. */
    fun pick(key: String, value: String?) {
        val g = groupId ?: return
        val s = _state.value.settings.firstOrNull { it.key == key } ?: return
        scope.launch {
            val b = backend() ?: return@launch
            try {
                val now = b.set(g, key, value, s.isBoolean)
                _state.value = _state.value.copy(settings = _state.value.settings.map { if (it.key == key) now else it }, saved = GroupDefaultWords.saved(s.label, key, now.value), error = "")
            } catch (e: ShellProblem) {
                if (e.signedOut) onSignedOut()
                _state.value = _state.value.copy(saved = "", error = e.message ?: GroupDefaultWords.COULD_NOT_SAVE)
                load()
            }
        }
    }
}
