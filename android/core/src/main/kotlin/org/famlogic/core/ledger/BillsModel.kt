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
import org.famlogic.core.api.models.LedgerBill
import org.famlogic.core.api.models.LedgerBillMarkRequest
import org.famlogic.core.api.models.LedgerBillNewEntry
import org.famlogic.core.api.models.LedgerBillOccurrence
import org.famlogic.core.api.models.LedgerBillPaymentRequest
import org.famlogic.core.api.models.LedgerBillRequest
import org.famlogic.core.session.ShellProblem

/** What Bills shows (the same words as web/src/ledger/Bills.svelte). */
object BillWords {
    val status = mapOf(
        LedgerBillOccurrence.Status.upcoming to "Coming up", LedgerBillOccurrence.Status.due_soon to "Due soon", LedgerBillOccurrence.Status.due_today to "Due today",
        LedgerBillOccurrence.Status.grace to "Just past due", LedgerBillOccurrence.Status.overdue to "Overdue", LedgerBillOccurrence.Status.partial to "Part paid",
        LedgerBillOccurrence.Status.scheduled to "Scheduled", LedgerBillOccurrence.Status.paid to "Paid", LedgerBillOccurrence.Status.skipped to "Skipped",
        LedgerBillOccurrence.Status.disputed to "Disputed",
    )

    /** A repeat rule as the server reads it, with the words shown for it. */
    val repeats = listOf(
        "FREQ=MONTHLY" to "Every month", "FREQ=MONTHLY;INTERVAL=3" to "Every three months", "FREQ=YEARLY" to "Every year",
        "FREQ=WEEKLY" to "Every week", "FREQ=WEEKLY;INTERVAL=2" to "Every two weeks", "" to "Once",
    )

    /** How far ahead of each due date a bill can make a chore (days, and the words shown), as on the web. */
    val chorePlans = listOf(0 to "No chore", 1 to "The day before", 3 to "3 days before", 7 to "1 week before", 14 to "2 weeks before")
    const val CHORE_FAMILY = "Only people who can see the family's bills are given it. Finishing the chore never marks the bill paid."
    const val CHORE_MINE = "The chore is private to you. Finishing it never marks the bill paid."

    fun repeat(b: LedgerBill): String = repeats.firstOrNull { it.first == (b.terms.lastOrNull()?.rule ?: "") }?.second ?: "Own schedule"

    /** "Rent, 2026-12-01: 1,200.00 USD, 400.00 USD paid, 800.00 USD to go". */
    fun line(o: LedgerBillOccurrence, digits: Int): String {
        val expected = if (o.variable && o.expected == 0L) "amount changes" else Money.format(o.expected, o.currency, digits)
        return o.date + (if (!o.payee.isNullOrBlank()) ", ${o.payee}" else "") + ": " + expected +
            (if (o.paid > 0) ", " + Money.format(o.paid, o.currency, digits) + " paid" else "") +
            (if (o.paid > 0 && o.outstanding > 0) ", " + Money.format(o.outstanding, o.currency, digits) + " to go" else "")
    }
}

interface BillsBackend {
    suspend fun occurrences(groupId: String): List<LedgerBillOccurrence>
    suspend fun bills(groupId: String): List<LedgerBill>
    suspend fun create(groupId: String, request: LedgerBillRequest)
    /** Changes a bill; the new amount or schedule starts on the request's effectiveFrom and earlier months keep what they had. */
    suspend fun update(groupId: String, billId: String, request: LedgerBillRequest): Unit = error("no server")
    suspend fun delete(groupId: String, billId: String)
    suspend fun pay(groupId: String, billId: String, request: LedgerBillPaymentRequest)
    suspend fun unpay(groupId: String, billId: String, paymentId: String)
    suspend fun mark(groupId: String, billId: String, date: String, request: LedgerBillMarkRequest)
    /** The people a family bill's chore can be for (membership id and name); empty where it does not apply. */
    suspend fun people(groupId: String): List<Pair<String, String>> = emptyList()
}

object NoBillsBackend : BillsBackend {
    override suspend fun occurrences(groupId: String): List<LedgerBillOccurrence> = emptyList()
    override suspend fun bills(groupId: String): List<LedgerBill> = emptyList()
    override suspend fun create(groupId: String, request: LedgerBillRequest) = error("no server")
    override suspend fun delete(groupId: String, billId: String) = error("no server")
    override suspend fun pay(groupId: String, billId: String, request: LedgerBillPaymentRequest) = error("no server")
    override suspend fun unpay(groupId: String, billId: String, paymentId: String) = error("no server")
    override suspend fun mark(groupId: String, billId: String, date: String, request: LedgerBillMarkRequest) = error("no server")
}

/** The bills in my own ledger. */
class ApiBillsBackend(baseUrl: String, client: Call.Factory = Hardened.client) : BillsBackend {
    private val api = LedgerApi(baseUrl, client)
    override suspend fun occurrences(groupId: String) = guardedLedger { api.listLedgerBillOccurrences(groupId).occurrences }
    override suspend fun bills(groupId: String) = guardedLedger { api.listLedgerBills(groupId).bills }
    override suspend fun create(groupId: String, request: LedgerBillRequest) { guardedLedger { api.createLedgerBill(groupId, request) } }
    override suspend fun update(groupId: String, billId: String, request: LedgerBillRequest) { guardedLedger { api.updateLedgerBill(groupId, billId, request) } }
    override suspend fun delete(groupId: String, billId: String) { guardedLedger { api.deleteLedgerBill(groupId, billId) } }
    override suspend fun pay(groupId: String, billId: String, request: LedgerBillPaymentRequest) { guardedLedger { api.addLedgerBillPayment(groupId, billId, request) } }
    override suspend fun unpay(groupId: String, billId: String, paymentId: String) { guardedLedger { api.deleteLedgerBillPayment(groupId, billId, paymentId) } }
    override suspend fun mark(groupId: String, billId: String, date: String, request: LedgerBillMarkRequest) { guardedLedger { api.markLedgerBillOccurrence(groupId, billId, date, request) } }
}

/** The family's bills, which are for grown-ups by default; a person the server does not allow gets a plain refusal. */
class ApiHouseholdBillsBackend(baseUrl: String, client: Call.Factory = Hardened.client) : BillsBackend {
    private val api = HouseholdBillsApi(baseUrl, client)
    override suspend fun occurrences(groupId: String) = guardedLedger { api.listHouseholdBillOccurrences(groupId).occurrences }
    override suspend fun bills(groupId: String) = guardedLedger { api.listHouseholdBills(groupId).bills }
    override suspend fun create(groupId: String, request: LedgerBillRequest) { guardedLedger { api.createHouseholdBill(groupId, request) } }
    override suspend fun update(groupId: String, billId: String, request: LedgerBillRequest) { guardedLedger { api.updateHouseholdBill(groupId, billId, request) } }
    override suspend fun delete(groupId: String, billId: String) { guardedLedger { api.deleteHouseholdBill(groupId, billId) } }
    override suspend fun pay(groupId: String, billId: String, request: LedgerBillPaymentRequest) { guardedLedger { api.addHouseholdBillPayment(groupId, billId, request) } }
    override suspend fun unpay(groupId: String, billId: String, paymentId: String) { guardedLedger { api.deleteHouseholdBillPayment(groupId, billId, paymentId) } }
    override suspend fun mark(groupId: String, billId: String, date: String, request: LedgerBillMarkRequest) { guardedLedger { api.markHouseholdBillOccurrence(groupId, billId, date, request) } }
    private val groups = org.famlogic.core.api.apis.GroupsApi(baseUrl, client)
    override suspend fun people(groupId: String) = guardedLedger { groups.listMembers(groupId).members.filter { !it.suspended }.map { it.membershipId to it.displayName } }
}

sealed interface BillForm {
    data class Add(
        val name: String = "",
        val payee: String = "",
        val currency: String = "",
        val amount: String = "",
        val variable: Boolean = false,
        val start: String,
        val rule: String = "FREQ=MONTHLY",
        val changeId: String = UUID.randomUUID().toString(),
        /** Days ahead of each due date to make a chore (0 for none), and for the family's bills who it is for. */
        val choreLead: Int = 0,
        val choreWho: Set<String> = emptySet(),
        /** Set while changing a bill: its id, the day a new amount or schedule starts, and the paid-automatically note. */
        val editId: String = "",
        val from: String = "",
        val autopay: Boolean = false,
    ) : BillForm

    /** Money paid toward one due date. [accountId] adds an expense to that account as well (my own bills only). */
    data class Pay(
        val occurrence: LedgerBillOccurrence,
        val amount: String,
        val date: String,
        val note: String = "",
        val accountId: String = "",
        val changeId: String = UUID.randomUUID().toString(),
    ) : BillForm
}

data class BillsState(
    val loaded: Boolean = false,
    val occurrences: List<LedgerBillOccurrence> = emptyList(),
    val bills: List<LedgerBill> = emptyList(),
    val form: BillForm? = null,
    /** Who a family bill's chore can be for; empty for my own bills. */
    val people: List<Pair<String, String>> = emptyList(),
    val busy: Boolean = false,
    val error: String = "",
    /** Set when the server says this person may not see these bills; the screen then says so instead of showing an empty list. */
    val refused: Boolean = false,
)

/** Bills, mine or the family's (one model for each): what is due, what was paid, and how to record it. Amounts are whole minor units. */
class BillsModel(
    private val backend: () -> BillsBackend?,
    private val scope: CoroutineScope,
    private val digits: (String) -> Int,
    private val onSignedOut: () -> Unit = {},
    private val today: () -> LocalDate = { LocalDate.now() },
) {
    private val _state = MutableStateFlow(BillsState())
    val state: StateFlow<BillsState> = _state
    private var groupId: String? = null

    fun open(groupId: String) {
        if (this.groupId != groupId) _state.value = BillsState()
        this.groupId = groupId
        scope.launch { load() }
    }

    fun clear() { groupId = null; _state.value = BillsState() }
    fun digitsOf(currency: String) = digits(currency)

    private fun problem(e: ShellProblem, fallback: String) {
        if (e.signedOut) onSignedOut()
        _state.update { it.copy(error = e.message ?: fallback) }
    }

    private suspend fun load() {
        val b = backend() ?: return
        val g = groupId ?: return
        try {
            val o = b.occurrences(g)
            val l = b.bills(g)
            _state.update { it.copy(loaded = true, occurrences = o, bills = l, error = "", refused = false) }
        } catch (e: ShellProblem) {
            _state.update { it.copy(loaded = true, refused = e.message?.startsWith("Budget is off") == true) }
            if (!_state.value.refused) problem(e, "Could not load the bills.")
        }
    }

    fun startAdd(currency: String) {
        _state.update { it.copy(form = BillForm.Add(currency = currency, start = today().toString())) }
        val g = groupId ?: return
        if (_state.value.people.isEmpty()) scope.launch {
            val p = try { backend()?.people(g).orEmpty() } catch (e: ShellProblem) { if (e.signedOut) onSignedOut(); emptyList() }
            _state.update { it.copy(people = p) }
        }
    }

    /** Opens the form with what the bill has now (its latest terms); saving changes it from [from] on. */
    fun startEdit(b: LedgerBill) {
        val t = b.terms.lastOrNull()
        val d = digits(b.currency)
        _state.update {
            it.copy(form = BillForm.Add(
                name = b.name, payee = b.payee.orEmpty(), currency = b.currency, amount = Money.editable(t?.amount ?: 0, d), variable = t?.variable ?: false,
                start = t?.start ?: today().toString(), rule = t?.rule.orEmpty(), changeId = UUID.randomUUID().toString(),
                choreLead = b.choreLead ?: 0, choreWho = b.choreAssignees.orEmpty().toSet(), editId = b.id, from = today().toString(), autopay = b.autopay,
            ))
        }
        val g = groupId ?: return
        if (_state.value.people.isEmpty()) scope.launch {
            val p = try { backend()?.people(g).orEmpty() } catch (e: ShellProblem) { if (e.signedOut) onSignedOut(); emptyList() }
            _state.update { it.copy(people = p) }
        }
    }

    fun startPay(o: LedgerBillOccurrence) {
        val d = digits(o.currency)
        _state.update { it.copy(form = BillForm.Pay(o, Money.editable(if (o.outstanding > 0) o.outstanding else o.expected, d), today().toString())) }
    }

    fun edit(f: BillForm) = _state.update { it.copy(form = f) }
    fun cancel() = _state.update { it.copy(form = null, error = "") }

    fun canSave(f: BillForm?): Boolean = when (f) {
        is BillForm.Add -> f.name.isNotBlank() && f.currency.length == 3 && f.start.isNotBlank() && (f.variable || f.amount.isNotBlank())
        is BillForm.Pay -> f.amount.isNotBlank() && f.date.isNotBlank()
        null -> false
    }

    fun save() {
        val g = groupId ?: return
        val f = _state.value.form ?: return
        if (!canSave(f)) return
        when (f) {
            is BillForm.Add -> {
                val d = digits(f.currency)
                val n = if (f.variable && f.amount.isBlank()) 0L else Money.parse(f.amount, d)
                if (n == null || n < 0 || (!f.variable && n == 0L)) { _state.update { it.copy(error = "Enter the amount as a plain number with up to $d decimals, such as 1200 or 1200.00.") }; return }
                val request = LedgerBillRequest(name = f.name.trim(), amount = n, start = f.start, changeId = f.changeId, payee = f.payee.trim().ifEmpty { null }, currency = f.currency, variable = f.variable, rule = f.rule,
                    choreLead = f.choreLead, choreAssignees = if (f.choreLead > 0 && _state.value.people.isNotEmpty()) f.choreWho.toList() else emptyList(),
                    autopay = f.autopay, effectiveFrom = f.from.ifEmpty { null })
                if (f.editId.isEmpty()) run(true) { it.create(g, request.copy(currency = f.currency, effectiveFrom = null, autopay = null, choreLead = f.choreLead.takeIf { l -> l > 0 }, choreAssignees = request.choreAssignees?.takeIf { w -> w.isNotEmpty() })) }
                else run(true) { it.update(g, f.editId, request.copy(currency = null)) }
            }
            is BillForm.Pay -> {
                val d = digits(f.occurrence.currency)
                val n = Money.parse(f.amount, d)
                if (n == null || n <= 0) { _state.update { it.copy(error = "Enter an amount above zero with up to $d decimals.") }; return }
                run(true) {
                    it.pay(g, f.occurrence.billId, LedgerBillPaymentRequest(occurrence = f.occurrence.date, amount = n, date = f.date, changeId = f.changeId,
                        note = f.note.trim().ifEmpty { null }, newEntry = f.accountId.takeIf { a -> a.isNotEmpty() }?.let { a -> LedgerBillNewEntry(accountId = a) }))
                }
            }
        }
    }

    /** Skip, dispute or schedule one due date; null clears whatever was set. */
    fun mark(o: LedgerBillOccurrence, state: LedgerBillMarkRequest.State?) {
        val g = groupId ?: return
        run(false) { it.mark(g, o.billId, o.date, LedgerBillMarkRequest(changeId = UUID.randomUUID().toString(), state = state)) }
    }

    fun removePayment(o: LedgerBillOccurrence, paymentId: String) {
        val g = groupId ?: return
        run(false) { it.unpay(g, o.billId, paymentId) }
    }

    fun deleteBill(billId: String) {
        val g = groupId ?: return
        run(false) { it.delete(g, billId) }
    }

    private fun run(keepFormOnFailure: Boolean, call: suspend (BillsBackend) -> Unit) {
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
