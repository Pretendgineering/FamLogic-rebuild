package org.famlogic.core.map

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Call
import org.famlogic.core.api.apis.MapApi
import org.famlogic.core.api.infrastructure.ClientException
import org.famlogic.core.api.models.LocationPower
import org.famlogic.core.session.ApiProblem
import org.famlogic.core.session.Hardened
import org.famlogic.core.session.ShellProblem

/** What the phone does when its charge is low, and whether people who already see my battery are told. */
interface BatteryPlanBackend {
    suspend fun plan(groupId: String): LocationPower
    suspend fun save(groupId: String, plan: LocationPower): LocationPower
}

object NoBatteryPlanBackend : BatteryPlanBackend {
    override suspend fun plan(groupId: String): LocationPower = error("no server")
    override suspend fun save(groupId: String, plan: LocationPower): LocationPower = error("no server")
}

class ApiBatteryPlanBackend(baseUrl: String, client: Call.Factory = Hardened.client) : BatteryPlanBackend {
    private val api = MapApi(baseUrl, client)
    override suspend fun plan(groupId: String) = guarded { api.getLocationPower(groupId) }
    override suspend fun save(groupId: String, plan: LocationPower) = guarded { api.setLocationPower(groupId, plan) }

    private suspend fun <T> guarded(block: suspend () -> T): T = try {
        block()
    } catch (e: java.io.IOException) {
        throw ShellProblem("Cannot reach the server. Check the connection and try again.", offline = true)
    } catch (e: ClientException) {
        throw if (e.statusCode == 401) ShellProblem("You were signed out. Sign in again.", signedOut = true) else ShellProblem(ApiProblem.message(e), conflict = e.statusCode == 409)
    }
}

/** The same words as web/src/map/BatteryPlan.svelte. */
object BatteryWords {
    val choices = listOf(LocationPower.Saver.off to "Keep reporting as usual", LocationPower.Saver.saver to "Report less often", LocationPower.Saver.minimal to "Report rarely")
    const val ABOUT = "This shares nothing new. If I am not sharing my battery, nobody is told. A safety check or an SOS is never slowed down by saving power."
}

data class BatteryPlanState(
    val loaded: Boolean = false,
    val low: String = "20",
    val critical: String = "10",
    val saver: LocationPower.Saver = LocationPower.Saver.off,
    val every: String = "0",
    val alert: Boolean = false,
    val busy: Boolean = false,
    val error: String = "",
    val note: String = "",
)

class BatteryPlanModel(
    private val backend: () -> BatteryPlanBackend?,
    private val scope: CoroutineScope,
    private val onSignedOut: () -> Unit = {},
) {
    private val _state = MutableStateFlow(BatteryPlanState())
    val state: StateFlow<BatteryPlanState> = _state
    private var groupId: String? = null

    fun open(groupId: String) {
        if (this.groupId == groupId && _state.value.loaded) return
        this.groupId = groupId
        _state.value = BatteryPlanState()
        scope.launch {
            val b = backend() ?: return@launch
            try {
                val p = b.plan(groupId)
                _state.update { it.copy(loaded = true, low = p.lowPercent.toString(), critical = p.criticalPercent.toString(), saver = p.saver, every = p.minIntervalSec.toString(), alert = p.lowAlert) }
            } catch (e: ShellProblem) { fail(e, "Could not load this.") }
        }
    }

    fun clear() { groupId = null; _state.value = BatteryPlanState() }

    private fun fail(e: ShellProblem, fallback: String) {
        if (e.signedOut) onSignedOut()
        _state.update { it.copy(busy = false, loaded = true, error = e.message ?: fallback) }
    }

    private fun digits(v: String) = v.filter(Char::isDigit).take(4)
    fun low(v: String) = _state.update { it.copy(low = digits(v), note = "") }
    fun critical(v: String) = _state.update { it.copy(critical = digits(v), note = "") }
    fun every(v: String) = _state.update { it.copy(every = digits(v), note = "") }
    fun saver(v: LocationPower.Saver) = _state.update { it.copy(saver = v, note = "") }
    fun alert(on: Boolean) = _state.update { it.copy(alert = on, note = "") }

    fun save() {
        val g = groupId ?: return
        val s = _state.value
        val plan = LocationPower(s.low.toIntOrNull() ?: 0, s.critical.toIntOrNull() ?: 0, s.saver, s.every.toIntOrNull() ?: 0, s.alert)
        _state.update { it.copy(busy = true, error = "", note = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                val saved = b.save(g, plan)
                _state.update { it.copy(busy = false, low = saved.lowPercent.toString(), critical = saved.criticalPercent.toString(), saver = saved.saver, every = saved.minIntervalSec.toString(), alert = saved.lowAlert, note = "Battery plan saved.") }
            } catch (e: ShellProblem) { fail(e, "That did not work. Try again.") }
        }
    }
}
