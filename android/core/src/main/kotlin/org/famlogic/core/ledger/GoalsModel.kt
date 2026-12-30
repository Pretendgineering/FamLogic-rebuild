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
import org.famlogic.core.api.apis.LedgerApi
import org.famlogic.core.api.infrastructure.ApiClient
import org.famlogic.core.api.models.LedgerContributionRequest
import org.famlogic.core.api.models.LedgerGoal
import org.famlogic.core.api.models.LedgerGoalRequest
import org.famlogic.core.session.ShellProblem

object GoalWords {
    /** "Saved 300.00 USD of 1,200.00 USD, 25%". */
    fun progress(g: LedgerGoal, digits: Int) =
        "Saved " + Money.format(g.saved, g.currency, digits) + " of " + Money.format(g.target, g.currency, digits) + ", " + (g.permille / 10) + "%"

    /** "Put by 100.00 USD, 100.00 USD, 100.00 USD" for the months left; empty when nothing is planned. */
    fun plan(g: LedgerGoal, digits: Int): String = g.plan.orEmpty().joinToString(", ") { Money.format(it, g.currency, digits) }
}

interface GoalsBackend {
    suspend fun goals(groupId: String): List<LedgerGoal>
    suspend fun create(groupId: String, request: LedgerGoalRequest)
    suspend fun contribute(groupId: String, goalId: String, request: LedgerContributionRequest)
    suspend fun update(groupId: String, goalId: String, request: LedgerGoalRequest)
    suspend fun delete(groupId: String, goalId: String)
}

object NoGoalsBackend : GoalsBackend {
    override suspend fun goals(groupId: String): List<LedgerGoal> = emptyList()
    override suspend fun create(groupId: String, request: LedgerGoalRequest) = error("no server")
    override suspend fun contribute(groupId: String, goalId: String, request: LedgerContributionRequest) = error("no server")
    override suspend fun update(groupId: String, goalId: String, request: LedgerGoalRequest) = error("no server")
    override suspend fun delete(groupId: String, goalId: String) = error("no server")
}

class ApiGoalsBackend(baseUrl: String, client: Call.Factory = Hardened.client) : GoalsBackend {
    private val api = LedgerApi(baseUrl, client)
    override suspend fun goals(groupId: String) = guardedLedger { api.listLedgerGoals(groupId).goals }
    override suspend fun create(groupId: String, request: LedgerGoalRequest) { guardedLedger { api.createLedgerGoal(groupId, request) } }
    override suspend fun contribute(groupId: String, goalId: String, request: LedgerContributionRequest) { guardedLedger { api.addLedgerContribution(groupId, goalId, request) } }
    override suspend fun update(groupId: String, goalId: String, request: LedgerGoalRequest) { guardedLedger { api.updateLedgerGoal(groupId, goalId, request) } }
    override suspend fun delete(groupId: String, goalId: String) { guardedLedger { api.deleteLedgerGoal(groupId, goalId) } }
}

sealed interface GoalForm {
    data class Add(
        val name: String = "",
        val currency: String = "",
        val target: String = "",
        val deadline: String = "",
        val changeId: String = UUID.randomUUID().toString(),
    ) : GoalForm

    /** Money put toward [goal]. */
    data class Put(
        val goal: LedgerGoal,
        val amount: String = "",
        val date: String,
        val note: String = "",
        val changeId: String = UUID.randomUUID().toString(),
    ) : GoalForm
}

data class GoalsState(
    val loaded: Boolean = false,
    val goals: List<LedgerGoal> = emptyList(),
    val form: GoalForm? = null,
    val busy: Boolean = false,
    val error: String = "",
)

/** Savings goals: a target in one currency, what has been put toward it, and an exact plan for the months left. */
class GoalsModel(
    private val backend: () -> GoalsBackend?,
    private val scope: CoroutineScope,
    private val digits: (String) -> Int,
    private val onSignedOut: () -> Unit = {},
    private val today: () -> LocalDate = { LocalDate.now() },
) {
    private val _state = MutableStateFlow(GoalsState())
    val state: StateFlow<GoalsState> = _state
    private var groupId: String? = null

    fun open(groupId: String) {
        if (this.groupId != groupId) _state.value = GoalsState()
        this.groupId = groupId
        scope.launch { load() }
    }

    fun clear() { groupId = null; _state.value = GoalsState() }
    fun digitsOf(currency: String) = digits(currency)

    private fun problem(e: ShellProblem, fallback: String) {
        if (e.signedOut) onSignedOut()
        _state.update { it.copy(error = e.message ?: fallback) }
    }

    private suspend fun load() {
        val b = backend() ?: return
        val g = groupId ?: return
        try {
            _state.update { it.copy(loaded = true, goals = b.goals(g), error = "") }
        } catch (e: ShellProblem) {
            _state.update { it.copy(loaded = true) }
            problem(e, "Could not load the goals.")
        }
    }

    fun startAdd(currency: String) = _state.update { it.copy(form = GoalForm.Add(currency = currency)) }
    fun startPut(goal: LedgerGoal) = _state.update { it.copy(form = GoalForm.Put(goal, date = today().toString())) }
    fun edit(f: GoalForm) = _state.update { it.copy(form = f) }
    fun cancel() = _state.update { it.copy(form = null, error = "") }

    fun canSave(f: GoalForm?): Boolean = when (f) {
        is GoalForm.Add -> f.name.isNotBlank() && f.currency.length == 3 && f.target.isNotBlank()
        is GoalForm.Put -> f.amount.isNotBlank() && f.date.isNotBlank()
        null -> false
    }

    fun save() {
        val g = groupId ?: return
        val f = _state.value.form ?: return
        if (!canSave(f)) return
        when (f) {
            is GoalForm.Add -> {
                val n = Money.parse(f.target, digits(f.currency))
                if (n == null || n <= 0) { _state.update { it.copy(error = "Enter a target above zero, such as 1200 or 1200.00.") }; return }
                run(true) { it.create(g, LedgerGoalRequest(name = f.name.trim(), target = n, changeId = f.changeId, currency = f.currency, deadline = f.deadline.ifEmpty { null })) }
            }
            is GoalForm.Put -> {
                val n = Money.parse(f.amount, digits(f.goal.currency))
                if (n == null || n <= 0) { _state.update { it.copy(error = "Enter an amount above zero, such as 50 or 50.00.") }; return }
                run(true) { it.contribute(g, f.goal.id, LedgerContributionRequest(date = f.date, amount = n, changeId = f.changeId, note = f.note.trim().ifEmpty { null })) }
            }
        }
    }

    fun delete(goal: LedgerGoal) {
        val g = groupId ?: return
        run(false) { it.delete(g, goal.id) }
    }

    private fun run(keepFormOnFailure: Boolean, call: suspend (GoalsBackend) -> Unit) {
        _state.update { it.copy(busy = true, error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            var failed = false
            try { call(b) } catch (e: ShellProblem) { failed = true; problem(e, "That did not work.") }
            _state.update { it.copy(busy = false, form = if (failed && keepFormOnFailure) it.form else null) }
            val keep = _state.value.error.takeIf { failed }
            load()
            if (keep != null) _state.update { it.copy(error = keep) }
        }
    }
}
