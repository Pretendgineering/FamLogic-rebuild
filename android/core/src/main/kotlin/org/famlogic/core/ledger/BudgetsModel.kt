package org.famlogic.core.ledger

import org.famlogic.core.session.Hardened
import java.io.IOException
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Call
import org.famlogic.core.api.apis.LedgerApi
import org.famlogic.core.api.infrastructure.ApiClient
import org.famlogic.core.api.infrastructure.ClientException
import org.famlogic.core.api.models.LedgerBudget
import org.famlogic.core.api.models.LedgerBudgetLine
import org.famlogic.core.api.models.LedgerBudgetReport
import org.famlogic.core.api.models.LedgerBudgetRequest
import org.famlogic.core.session.ApiProblem
import org.famlogic.core.session.ShellProblem

/** What Budgets shows (the same words as web/src/ledger/Budgets.svelte). */
object BudgetWords {
    val periods = listOf(
        LedgerBudgetRequest.Period.month to "A month",
        LedgerBudgetRequest.Period.week to "A week",
        LedgerBudgetRequest.Period.custom to "Dates I pick",
    )

    fun period(b: LedgerBudget) = when (b.period) {
        LedgerBudget.Period.month -> "Monthly"
        LedgerBudget.Period.week -> "Weekly"
        LedgerBudget.Period.custom -> "From ${b.start} to ${b.end}"
    } + (if (b.rollover) ", unspent money carries over" else "")
}

interface BudgetsBackend {
    suspend fun budgets(groupId: String): List<LedgerBudget>
    suspend fun report(groupId: String, budgetId: String): LedgerBudgetReport
    suspend fun create(groupId: String, request: LedgerBudgetRequest)
    suspend fun update(groupId: String, budgetId: String, request: LedgerBudgetRequest)
    suspend fun delete(groupId: String, budgetId: String)
}

object NoBudgetsBackend : BudgetsBackend {
    override suspend fun budgets(groupId: String): List<LedgerBudget> = emptyList()
    override suspend fun report(groupId: String, budgetId: String): LedgerBudgetReport = error("no server")
    override suspend fun create(groupId: String, request: LedgerBudgetRequest) = error("no server")
    override suspend fun update(groupId: String, budgetId: String, request: LedgerBudgetRequest) = error("no server")
    override suspend fun delete(groupId: String, budgetId: String) = error("no server")
}

class ApiBudgetsBackend(baseUrl: String, client: Call.Factory = Hardened.client) : BudgetsBackend {
    private val api = LedgerApi(baseUrl, client)
    override suspend fun budgets(groupId: String) = guardedLedger { api.listLedgerBudgets(groupId).budgets }
    override suspend fun report(groupId: String, budgetId: String) = guardedLedger { api.getLedgerBudgetReport(groupId, budgetId) }
    override suspend fun create(groupId: String, request: LedgerBudgetRequest) { guardedLedger { api.createLedgerBudget(groupId, request) } }
    override suspend fun update(groupId: String, budgetId: String, request: LedgerBudgetRequest) { guardedLedger { api.updateLedgerBudget(groupId, budgetId, request) } }
    override suspend fun delete(groupId: String, budgetId: String) { guardedLedger { api.deleteLedgerBudget(groupId, budgetId) } }
}

/** One place for how Budget calls turn failures into plain words. */
internal suspend fun <T> guardedLedger(block: suspend () -> T): T = try {
    block()
} catch (e: ClientException) {
    throw when (e.statusCode) {
        401 -> ShellProblem("You were signed out. Sign in again.", signedOut = true)
        403 -> ShellProblem("Budget is off for this group, or you do not have a ledger here.")
        else -> ShellProblem(ApiProblem.message(e), conflict = e.statusCode == 409)
    }
} catch (e: IOException) {
    throw ShellProblem("Cannot reach the server. Check the connection and try again.", offline = true)
}

/** A new budget as typed: each ticked category has a limit box, read in the budget's currency when saved. */
data class BudgetForm(
    val name: String = "",
    val currency: String = "",
    val period: LedgerBudgetRequest.Period = LedgerBudgetRequest.Period.month,
    val start: String = "",
    val end: String = "",
    val rollover: Boolean = false,
    /** Category id to the limit text typed for it; a category is in the budget when it has an entry. */
    val limits: Map<String, String> = emptyMap(),
    val changeId: String = UUID.randomUUID().toString(),
)

data class BudgetsState(
    val loaded: Boolean = false,
    val budgets: List<LedgerBudget> = emptyList(),
    val selectedId: String? = null,
    val report: LedgerBudgetReport? = null,
    val form: BudgetForm? = null,
    val busy: Boolean = false,
    val error: String = "",
) {
    val selected: LedgerBudget? get() = budgets.firstOrNull { it.id == selectedId }
}

/** Budgets: a plan for a month, a week or a range, in one currency, laid against what happened. Money is whole minor units and never crosses currencies. */
class BudgetsModel(
    private val backend: () -> BudgetsBackend?,
    private val scope: CoroutineScope,
    /** Digits after the decimal point for a currency, from the ledger. */
    private val digits: (String) -> Int,
    /** Re-read the categories after a change that needs them (the ledger owns them). */
    private val onSignedOut: () -> Unit = {},
    private val today: () -> LocalDate = { LocalDate.now() },
) {
    private val _state = MutableStateFlow(BudgetsState())
    val state: StateFlow<BudgetsState> = _state
    private var groupId: String? = null

    fun open(groupId: String) {
        if (this.groupId != groupId) _state.value = BudgetsState()
        this.groupId = groupId
        scope.launch { load() }
    }

    fun clear() { groupId = null; _state.value = BudgetsState() }

    private fun problem(e: ShellProblem, fallback: String) {
        if (e.signedOut) onSignedOut()
        _state.update { it.copy(error = e.message ?: fallback) }
    }

    private suspend fun load() {
        val b = backend() ?: return
        val g = groupId ?: return
        try {
            val list = b.budgets(g)
            val keep = _state.value.selectedId?.takeIf { id -> list.any { it.id == id } } ?: list.firstOrNull { !it.archived }?.id ?: list.firstOrNull()?.id
            _state.update { it.copy(loaded = true, budgets = list, selectedId = keep, error = "") }
            loadReport()
        } catch (e: ShellProblem) {
            _state.update { it.copy(loaded = true) }
            problem(e, "Could not load the budgets.")
        }
    }

    private suspend fun loadReport() {
        val b = backend() ?: return
        val g = groupId ?: return
        val id = _state.value.selectedId
        if (id == null) { _state.update { it.copy(report = null) }; return }
        try {
            val r = b.report(g, id)
            _state.update { if (it.selectedId == id) it.copy(report = r) else it }
        } catch (e: ShellProblem) {
            problem(e, "Could not load the budget.")
        }
    }

    fun select(id: String) {
        _state.update { it.copy(selectedId = id, report = null, error = "") }
        scope.launch { loadReport() }
    }

    fun start(currency: String) = _state.update { it.copy(form = BudgetForm(currency = currency, start = today().toString(), end = today().plusDays(30).toString())) }
    fun edit(f: BudgetForm) = _state.update { it.copy(form = f) }
    fun cancel() = _state.update { it.copy(form = null, error = "") }

    fun canSave(f: BudgetForm?): Boolean = f != null && f.name.isNotBlank() && f.currency.length == 3 && f.limits.isNotEmpty() && f.limits.values.all { it.isNotBlank() }

    fun save() {
        val g = groupId ?: return
        val f = _state.value.form ?: return
        if (!canSave(f)) return
        val d = digits(f.currency)
        val lines = f.limits.map { (cat, text) ->
            val n = Money.parse(text, d)
            if (n == null || n <= 0) { _state.update { it.copy(error = "Every limit needs an amount above zero, such as 400 or 400.00.") }; return }
            LedgerBudgetLine(categoryId = cat, limit = n)
        }
        val custom = f.period == LedgerBudgetRequest.Period.custom
        if (custom && (f.start.isBlank() || f.end.isBlank() || f.end < f.start)) { _state.update { it.copy(error = "Pick a start day and an end day that is not before it.") }; return }
        val req = LedgerBudgetRequest(
            name = f.name.trim(), currency = f.currency, period = f.period, lines = lines, changeId = f.changeId,
            start = if (custom) f.start else null, end = if (custom) f.end else null, rollover = f.rollover,
        )
        run(failedKeepsForm = true) { it.create(g, req) }
    }

    fun archive(archived: Boolean) {
        val g = groupId ?: return
        val b = _state.value.selected ?: return
        val req = LedgerBudgetRequest(name = b.name, currency = b.currency, period = LedgerBudgetRequest.Period.valueOf(b.period.name), lines = b.lines, changeId = UUID.randomUUID().toString(),
            start = b.start, end = b.end, since = b.since, rollover = b.rollover, archived = archived)
        run(false) { it.update(g, b.id, req) }
    }

    fun delete() {
        val g = groupId ?: return
        val b = _state.value.selected ?: return
        run(false) { it.delete(g, b.id) }
    }

    private fun run(failedKeepsForm: Boolean, call: suspend (BudgetsBackend) -> Unit) {
        _state.update { it.copy(busy = true, error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            var failed = false
            try { call(b) } catch (e: ShellProblem) { failed = true; problem(e, "That did not work.") }
            _state.update { it.copy(busy = false, form = if (failed && failedKeepsForm) it.form else null) }
            val keep = _state.value.error.takeIf { failed }
            load()
            if (keep != null) _state.update { it.copy(error = keep) }
        }
    }
}
