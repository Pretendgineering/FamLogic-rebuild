package org.famlogic.core.ledger

import org.famlogic.core.session.Hardened
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Call
import org.famlogic.core.api.apis.HouseholdBillsApi
import org.famlogic.core.api.apis.LedgerApi
import org.famlogic.core.api.infrastructure.ApiClient
import org.famlogic.core.api.models.LedgerForecast
import org.famlogic.core.api.models.LedgerPay
import org.famlogic.core.api.models.LedgerPayRequest
import org.famlogic.core.session.ShellProblem

/** What Forecast shows (the same words as web/src/ledger/Forecast.svelte). Looks only at what is recorded; no income is guessed. */
object ForecastWords {
    val aheads = listOf(30 to "30 days", 60 to "60 days", 90 to "90 days", 180 to "6 months")
    val periods = listOf("week" to "Each week", "fortnight" to "Every two weeks", "month" to "Each month")
    val rules = listOf("FREQ=MONTHLY" to "Every month", "FREQ=WEEKLY;INTERVAL=2" to "Every two weeks", "FREQ=WEEKLY" to "Every week", "" to "Once")
    fun rule(r: String?) = rules.firstOrNull { it.first == (r ?: "") }?.second ?: "Every month"
}

interface ForecastBackend {
    suspend fun forecast(groupId: String, days: Int, period: String): LedgerForecast
    suspend fun pays(groupId: String): List<LedgerPay> = emptyList()
    suspend fun savePay(groupId: String, id: String?, request: LedgerPayRequest) { error("no server") }
    suspend fun deletePay(groupId: String, id: String) { error("no server") }
}

object NoForecastBackend : ForecastBackend {
    override suspend fun forecast(groupId: String, days: Int, period: String) = LedgerForecast(
        from = "", to = "", period = LedgerForecast.Period.month, items = emptyList(), currencies = emptyList(), accounts = emptyList(), periods = emptyList(),
    )
}

class ApiForecastBackend(baseUrl: String, client: Call.Factory = Hardened.client) : ForecastBackend {
    private val api = LedgerApi(baseUrl, client)
    override suspend fun forecast(groupId: String, days: Int, period: String) =
        guardedLedger { api.getLedgerForecast(groupId, days, LedgerApi.PeriodGetLedgerForecast.valueOf(period)) }
    override suspend fun pays(groupId: String) = guardedLedger { api.listLedgerPays(groupId).pays }
    override suspend fun savePay(groupId: String, id: String?, request: LedgerPayRequest) {
        guardedLedger { if (id == null) api.createLedgerPay(groupId, request) else api.updateLedgerPay(groupId, id, request) }
    }
    override suspend fun deletePay(groupId: String, id: String) { guardedLedger { api.deleteLedgerPay(groupId, id) } }
}

class ApiHouseholdForecastBackend(baseUrl: String, client: Call.Factory = Hardened.client) : ForecastBackend {
    private val api = HouseholdBillsApi(baseUrl, client)
    override suspend fun forecast(groupId: String, days: Int, period: String) =
        guardedLedger { api.getHouseholdForecast(groupId, days, HouseholdBillsApi.PeriodGetHouseholdForecast.valueOf(period)) }
}

/** A pay schedule as typed: what I expect, entered by hand and private to me. */
data class PayForm(
    val id: String? = null,
    val name: String = "",
    val currency: String = "",
    val amount: String = "",
    val start: String,
    val rule: String = "FREQ=MONTHLY",
    val accountId: String = "",
    val changeId: String = UUID.randomUUID().toString(),
)

data class ForecastState(
    val loaded: Boolean = false,
    val forecast: LedgerForecast? = null,
    val pays: List<LedgerPay> = emptyList(),
    val days: Int = 60,
    val period: String = "month",
    val form: PayForm? = null,
    val busy: Boolean = false,
    val error: String = "",
    val refused: Boolean = false,
)

/** Forecast, mine or the family's: bills still to pay and subscriptions about to renew against cash on hand, one currency at a time. */
class ForecastModel(
    private val backend: () -> ForecastBackend?,
    private val scope: CoroutineScope,
    private val digits: (String) -> Int,
    private val shared: Boolean,
    private val onSignedOut: () -> Unit = {},
    private val today: () -> LocalDate = { LocalDate.now() },
) {
    private val _state = MutableStateFlow(ForecastState())
    val state: StateFlow<ForecastState> = _state
    private var groupId: String? = null

    fun open(groupId: String) {
        if (this.groupId != groupId) _state.value = ForecastState()
        this.groupId = groupId
        scope.launch { load() }
    }

    fun clear() { groupId = null; _state.value = ForecastState() }
    fun digitsOf(currency: String) = digits(currency)

    private fun problem(e: ShellProblem, fallback: String) {
        if (e.signedOut) onSignedOut()
        _state.update { it.copy(error = e.message ?: fallback) }
    }

    private suspend fun load() {
        val b = backend() ?: return
        val g = groupId ?: return
        val s = _state.value
        try {
            val f = b.forecast(g, s.days, s.period)
            val p = if (shared) emptyList() else runCatching { b.pays(g) }.getOrDefault(emptyList())
            _state.update { it.copy(loaded = true, forecast = f, pays = p, error = "", refused = false) }
        } catch (e: ShellProblem) {
            _state.update { it.copy(loaded = true, refused = e.message?.startsWith("Budget is off") == true) }
            if (!_state.value.refused) problem(e, "Could not load the forecast.")
        }
    }

    fun look(days: Int = _state.value.days, period: String = _state.value.period) {
        _state.update { it.copy(days = days, period = period) }
        scope.launch { load() }
    }

    fun startPay(currency: String, existing: LedgerPay? = null) = _state.update {
        it.copy(form = if (existing == null) PayForm(currency = currency, start = today().toString())
        else PayForm(id = existing.id, name = existing.name, currency = existing.currency, amount = Money.editable(existing.amount, digits(existing.currency)),
            start = existing.start, rule = existing.rule ?: "", accountId = existing.accountId ?: ""))
    }
    fun edit(f: PayForm) = _state.update { it.copy(form = f) }
    fun cancel() = _state.update { it.copy(form = null, error = "") }
    fun canSave(f: PayForm?) = f != null && f.name.isNotBlank() && f.start.isNotBlank() && f.currency.length == 3

    fun savePay() {
        val g = groupId ?: return
        val f = _state.value.form ?: return
        if (!canSave(f)) return
        val d = digits(f.currency)
        val n = Money.parse(f.amount, d)
        if (n == null || n <= 0) { _state.update { it.copy(error = "Enter the amount as a number above zero with up to $d decimals.") }; return }
        val req = LedgerPayRequest(
            name = f.name.trim(), amount = n, start = f.start, changeId = f.changeId,
            currency = if (f.id == null) f.currency else null, rule = f.rule, accountId = f.accountId.ifEmpty { null },
        )
        run(true) { it.savePay(g, f.id, req) }
    }

    fun removePay(p: LedgerPay) {
        val g = groupId ?: return
        run(false) { it.deletePay(g, p.id) }
    }

    private fun run(keepFormOnFailure: Boolean, call: suspend (ForecastBackend) -> Unit) {
        _state.update { it.copy(busy = true, error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            var failed = false
            try { call(b) } catch (e: ShellProblem) { failed = true; problem(e, "Could not save the pay schedule.") }
            _state.update { it.copy(busy = false, form = if (failed && keepFormOnFailure) it.form else null) }
            val keep = _state.value.error.takeIf { failed }
            load()
            if (keep != null) _state.update { it.copy(error = keep) }
        }
    }
}
