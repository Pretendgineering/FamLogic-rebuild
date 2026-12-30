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
import org.famlogic.core.api.models.LedgerSubscription
import org.famlogic.core.api.models.LedgerSubscriptionRequest
import org.famlogic.core.api.models.LedgerSubscriptionTotal
import org.famlogic.core.session.ShellProblem

/** What Subscriptions shows (the same words as web/src/ledger/Subscriptions.svelte). */
object SubscriptionWords {
    val cycles = listOf(
        LedgerSubscriptionRequest.Cycle.weekly to "Every week", LedgerSubscriptionRequest.Cycle.monthly to "Every month",
        LedgerSubscriptionRequest.Cycle.quarterly to "Every three months", LedgerSubscriptionRequest.Cycle.yearly to "Every year",
    )
    val states = listOf(
        LedgerSubscriptionRequest.State.keep to "Keep", LedgerSubscriptionRequest.State.review_later to "Review later",
        LedgerSubscriptionRequest.State.plan_to_cancel to "Plan to cancel", LedgerSubscriptionRequest.State.cancelled to "Cancelled",
    )

    fun state(s: LedgerSubscription.State) = states.first { it.first.value == s.value }.second
    fun cycle(c: LedgerSubscription.Cycle) = cycles.first { it.first.value == c.value }.second

    fun flag(f: LedgerSubscription.Flags) = when (f) {
        LedgerSubscription.Flags.trial_ending -> "Trial ending"
        LedgerSubscription.Flags.cancel_soon -> "Cancel by soon"
        LedgerSubscription.Flags.renews_soon -> "Renews soon"
        LedgerSubscription.Flags.review_due -> "Review due"
        LedgerSubscription.Flags.possible_overlap -> "Possible overlap"
    }

    /** "Every month, 9.99 USD, next renewal 2027-01-05". */
    fun line(s: LedgerSubscription, digits: Int) = cycle(s.cycle) + ", " + Money.format(s.amount, s.currency, digits) + ", next renewal " + s.nextRenewal
}

interface SubscriptionsBackend {
    suspend fun subscriptions(groupId: String): Pair<List<LedgerSubscription>, List<LedgerSubscriptionTotal>>
    suspend fun create(groupId: String, request: LedgerSubscriptionRequest)
    suspend fun update(groupId: String, id: String, request: LedgerSubscriptionRequest)
    suspend fun delete(groupId: String, id: String)
}

object NoSubscriptionsBackend : SubscriptionsBackend {
    override suspend fun subscriptions(groupId: String) = emptyList<LedgerSubscription>() to emptyList<LedgerSubscriptionTotal>()
    override suspend fun create(groupId: String, request: LedgerSubscriptionRequest) = error("no server")
    override suspend fun update(groupId: String, id: String, request: LedgerSubscriptionRequest) = error("no server")
    override suspend fun delete(groupId: String, id: String) = error("no server")
}

class ApiSubscriptionsBackend(baseUrl: String, client: Call.Factory = Hardened.client) : SubscriptionsBackend {
    private val api = LedgerApi(baseUrl, client)
    override suspend fun subscriptions(groupId: String) = guardedLedger { api.listLedgerSubscriptions(groupId).let { it.subscriptions to it.totals } }
    override suspend fun create(groupId: String, request: LedgerSubscriptionRequest) { guardedLedger { api.createLedgerSubscription(groupId, request) } }
    override suspend fun update(groupId: String, id: String, request: LedgerSubscriptionRequest) { guardedLedger { api.updateLedgerSubscription(groupId, id, request) } }
    override suspend fun delete(groupId: String, id: String) { guardedLedger { api.deleteLedgerSubscription(groupId, id) } }
}

class ApiHouseholdSubscriptionsBackend(baseUrl: String, client: Call.Factory = Hardened.client) : SubscriptionsBackend {
    private val api = HouseholdBillsApi(baseUrl, client)
    override suspend fun subscriptions(groupId: String) = guardedLedger { api.listHouseholdSubscriptions(groupId).let { it.subscriptions to it.totals } }
    override suspend fun create(groupId: String, request: LedgerSubscriptionRequest) { guardedLedger { api.createHouseholdSubscription(groupId, request) } }
    override suspend fun update(groupId: String, id: String, request: LedgerSubscriptionRequest) { guardedLedger { api.updateHouseholdSubscription(groupId, id, request) } }
    override suspend fun delete(groupId: String, id: String) { guardedLedger { api.deleteHouseholdSubscription(groupId, id) } }
}

data class SubscriptionForm(
    val name: String = "",
    val provider: String = "",
    val currency: String = "",
    val cycle: LedgerSubscriptionRequest.Cycle = LedgerSubscriptionRequest.Cycle.monthly,
    val amount: String = "",
    val renews: String,
    val trialEnds: String = "",
    val cancelBy: String = "",
    val changeId: String = UUID.randomUUID().toString(),
)

data class SubscriptionsState(
    val loaded: Boolean = false,
    val subscriptions: List<LedgerSubscription> = emptyList(),
    val totals: List<LedgerSubscriptionTotal> = emptyList(),
    val form: SubscriptionForm? = null,
    val busy: Boolean = false,
    val error: String = "",
    val refused: Boolean = false,
)

/** Subscriptions, mine or the family's: what each costs a year, when it renews, and what to cancel or review. Per currency, never across. */
class SubscriptionsModel(
    private val backend: () -> SubscriptionsBackend?,
    private val scope: CoroutineScope,
    private val digits: (String) -> Int,
    private val onSignedOut: () -> Unit = {},
    private val today: () -> LocalDate = { LocalDate.now() },
) {
    private val _state = MutableStateFlow(SubscriptionsState())
    val state: StateFlow<SubscriptionsState> = _state
    private var groupId: String? = null

    fun open(groupId: String) {
        if (this.groupId != groupId) _state.value = SubscriptionsState()
        this.groupId = groupId
        scope.launch { load() }
    }

    fun clear() { groupId = null; _state.value = SubscriptionsState() }
    fun digitsOf(currency: String) = digits(currency)

    private fun problem(e: ShellProblem, fallback: String) {
        if (e.signedOut) onSignedOut()
        _state.update { it.copy(error = e.message ?: fallback) }
    }

    private suspend fun load() {
        val b = backend() ?: return
        val g = groupId ?: return
        try {
            val (s, t) = b.subscriptions(g)
            _state.update { it.copy(loaded = true, subscriptions = s, totals = t, error = "", refused = false) }
        } catch (e: ShellProblem) {
            _state.update { it.copy(loaded = true, refused = e.message?.startsWith("Budget is off") == true) }
            if (!_state.value.refused) problem(e, "Could not load the subscriptions.")
        }
    }

    fun startAdd(currency: String) = _state.update { it.copy(form = SubscriptionForm(currency = currency, renews = today().toString())) }
    fun edit(f: SubscriptionForm) = _state.update { it.copy(form = f) }
    fun cancel() = _state.update { it.copy(form = null, error = "") }
    fun canSave(f: SubscriptionForm?) = f != null && f.name.isNotBlank() && f.currency.length == 3 && f.amount.isNotBlank() && f.renews.isNotBlank()

    fun save() {
        val g = groupId ?: return
        val f = _state.value.form ?: return
        if (!canSave(f)) return
        val d = digits(f.currency)
        val n = Money.parse(f.amount, d)
        if (n == null || n <= 0) { _state.update { it.copy(error = "Enter the price as a plain number above zero with up to $d decimals, such as 9.99.") }; return }
        val req = LedgerSubscriptionRequest(
            name = f.name.trim(), cycle = f.cycle, amount = n, renews = f.renews, changeId = f.changeId,
            provider = f.provider.trim().ifEmpty { null }, currency = f.currency,
            trialEnds = f.trialEnds.ifEmpty { null }, cancelBy = f.cancelBy.ifEmpty { null },
        )
        run(true) { it.create(g, req) }
    }

    /** The same subscription with a new state or "I looked it over today"; nothing else about it changes. */
    fun change(s: LedgerSubscription, state: LedgerSubscriptionRequest.State? = null, reviewed: Boolean = false) {
        val g = groupId ?: return
        val req = LedgerSubscriptionRequest(
            name = s.name, cycle = LedgerSubscriptionRequest.Cycle.valueOf(s.cycle.name), amount = s.amount, renews = s.renews, changeId = UUID.randomUUID().toString(),
            provider = s.provider, kind = s.kind, trialEnds = s.trialEnds, cancelBy = s.cancelBy, cancelUrl = s.cancelUrl, cancelNotes = s.cancelNotes, notes = s.notes,
            state = state ?: LedgerSubscriptionRequest.State.valueOf(s.state.name), review = LedgerSubscriptionRequest.Review.valueOf(s.review.name), reviewed = reviewed,
        )
        run(false) { it.update(g, s.id, req) }
    }

    fun delete(s: LedgerSubscription) {
        val g = groupId ?: return
        run(false) { it.delete(g, s.id) }
    }

    private fun run(keepFormOnFailure: Boolean, call: suspend (SubscriptionsBackend) -> Unit) {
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
