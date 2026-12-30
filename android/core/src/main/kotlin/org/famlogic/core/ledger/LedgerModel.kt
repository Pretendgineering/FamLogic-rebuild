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
import org.famlogic.core.api.models.LedgerAccount
import org.famlogic.core.api.models.LedgerAccountRequest
import org.famlogic.core.api.models.LedgerCategory
import org.famlogic.core.api.models.LedgerCategoryRequest
import org.famlogic.core.api.models.LedgerCurrency
import org.famlogic.core.api.models.LedgerCurrencyTotal
import org.famlogic.core.api.models.LedgerTransaction
import org.famlogic.core.api.models.LedgerTransactionRequest
import org.famlogic.core.session.ApiProblem
import org.famlogic.core.session.ShellProblem

/** What Budget shows for accounts and transactions (the same words as web/src/ledger/Ledger.svelte). */
object LedgerWords {
    val kinds = listOf(
        LedgerAccountRequest.Kind.checking to "Checking",
        LedgerAccountRequest.Kind.savings to "Savings",
        LedgerAccountRequest.Kind.cash to "Cash",
        LedgerAccountRequest.Kind.credit to "Credit card",
        LedgerAccountRequest.Kind.loan to "Loan",
        LedgerAccountRequest.Kind.mortgage to "Mortgage",
        LedgerAccountRequest.Kind.other to "Other",
    )

    fun kind(k: LedgerAccount.Kind): String = kinds.first { it.first.value == k.value }.second

    /** "Cedar checking, Checking, 3 entries". */
    fun accountHint(a: LedgerAccount) = kind(a.kind) + ", " + (if (a.count == 1) "1 entry" else "${a.count} entries")

    /** "Corner market, 2026-12-20", or just the day when there is no payee. */
    fun transactionLine(t: LedgerTransaction) = (t.payee?.takeIf { it.isNotBlank() } ?: "No payee") + ", " + t.date

    fun statusWord(t: LedgerTransaction) = if (t.status == LedgerTransaction.Status.pending) "pending" else "cleared"
}

/** Accounts with their balances, per currency; nothing here ever adds one currency to another. */
data class LedgerAccounts(val accounts: List<LedgerAccount>, val totals: List<LedgerCurrencyTotal>, val currencies: List<LedgerCurrency>)

interface LedgerBackend {
    suspend fun accounts(groupId: String): LedgerAccounts
    suspend fun categories(groupId: String): List<LedgerCategory>
    suspend fun transactions(groupId: String, accountId: String): List<LedgerTransaction>
    suspend fun createAccount(groupId: String, request: LedgerAccountRequest)
    suspend fun createCategory(groupId: String, request: LedgerCategoryRequest)
    suspend fun addTransaction(groupId: String, request: LedgerTransactionRequest)
    suspend fun deleteTransaction(groupId: String, transactionId: String)
}

object NoLedgerBackend : LedgerBackend {
    override suspend fun accounts(groupId: String) = LedgerAccounts(emptyList(), emptyList(), emptyList())
    override suspend fun categories(groupId: String): List<LedgerCategory> = emptyList()
    override suspend fun transactions(groupId: String, accountId: String): List<LedgerTransaction> = emptyList()
    override suspend fun createAccount(groupId: String, request: LedgerAccountRequest) = error("no server")
    override suspend fun createCategory(groupId: String, request: LedgerCategoryRequest) = error("no server")
    override suspend fun addTransaction(groupId: String, request: LedgerTransactionRequest) = error("no server")
    override suspend fun deleteTransaction(groupId: String, transactionId: String) = error("no server")
}

class ApiLedgerBackend(baseUrl: String, client: Call.Factory = Hardened.client) : LedgerBackend {
    private val api = LedgerApi(baseUrl, client)
    override suspend fun accounts(groupId: String) = guarded { api.listLedgerAccounts(groupId).let { LedgerAccounts(it.accounts, it.totals, it.currencies) } }
    override suspend fun categories(groupId: String) = guarded { api.listLedgerCategories(groupId).categories }
    override suspend fun transactions(groupId: String, accountId: String) = guarded { api.listLedgerTransactions(groupId, accountId = accountId).transactions }
    override suspend fun createAccount(groupId: String, request: LedgerAccountRequest) { guarded { api.createLedgerAccount(groupId, request) } }
    override suspend fun createCategory(groupId: String, request: LedgerCategoryRequest) { guarded { api.createLedgerCategory(groupId, request) } }
    override suspend fun addTransaction(groupId: String, request: LedgerTransactionRequest) { guarded { api.addLedgerTransaction(groupId, request) } }
    override suspend fun deleteTransaction(groupId: String, transactionId: String) { guarded { api.deleteLedgerTransaction(groupId, transactionId) } }

    private suspend fun <T> guarded(block: suspend () -> T): T = try {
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
}

sealed interface LedgerForm {
    /** A new account. [opening] is what a person typed, read in the account's currency when saved. */
    data class AddAccount(
        val name: String = "",
        val kind: LedgerAccountRequest.Kind = LedgerAccountRequest.Kind.checking,
        val currency: String = "USD",
        val opening: String = "",
        val changeId: String = UUID.randomUUID().toString(),
    ) : LedgerForm

    /** A new transaction in [accountId]; money going out is the default. */
    data class AddTransaction(
        val accountId: String,
        val out: Boolean = true,
        val amount: String = "",
        val payee: String = "",
        val date: String,
        val categoryId: String = "",
        val pending: Boolean = false,
        val note: String = "",
        val changeId: String = UUID.randomUUID().toString(),
    ) : LedgerForm
}

data class LedgerState(
    val loaded: Boolean = false,
    val accounts: List<LedgerAccount> = emptyList(),
    val totals: List<LedgerCurrencyTotal> = emptyList(),
    val currencies: List<LedgerCurrency> = emptyList(),
    val categories: List<LedgerCategory> = emptyList(),
    /** The account whose transactions are showing. */
    val openId: String? = null,
    val transactions: List<LedgerTransaction> = emptyList(),
    val form: LedgerForm? = null,
    val busy: Boolean = false,
    val error: String = "",
) {
    val open: LedgerAccount? get() = accounts.firstOrNull { it.id == openId }
    fun digits(currency: String): Int = currencies.firstOrNull { it.code == currency }?.digits ?: 2
    fun money(minor: Long, currency: String): String = Money.format(minor, currency, digits(currency))
}

/** Budget, first part: my accounts and what went in and out of them. Amounts are whole minor units; a retry of a save never adds twice. */
class LedgerModel(
    private val backend: () -> LedgerBackend?,
    private val scope: CoroutineScope,
    private val onSignedOut: () -> Unit = {},
    private val today: () -> LocalDate = { LocalDate.now() },
) {
    private val _state = MutableStateFlow(LedgerState())
    val state: StateFlow<LedgerState> = _state
    private var groupId: String? = null

    fun open(groupId: String) {
        if (this.groupId != groupId) _state.value = LedgerState()
        this.groupId = groupId
        scope.launch { load() }
    }

    fun clear() { groupId = null; _state.value = LedgerState() }

    private fun problem(e: ShellProblem, fallback: String) {
        if (e.signedOut) onSignedOut()
        _state.update { it.copy(error = e.message ?: fallback) }
    }

    private suspend fun load() {
        val b = backend() ?: return
        val g = groupId ?: return
        try {
            val a = b.accounts(g)
            val cats = runCatching { b.categories(g) }.getOrDefault(_state.value.categories)
            _state.update { it.copy(loaded = true, accounts = a.accounts, totals = a.totals, currencies = a.currencies, categories = cats, error = "") }
            val id = _state.value.openId
            if (id != null) loadTransactions(id)
        } catch (e: ShellProblem) {
            _state.update { it.copy(loaded = true) }
            problem(e, "Could not load Budget.")
        }
    }

    private suspend fun loadTransactions(accountId: String) {
        val b = backend() ?: return
        val g = groupId ?: return
        try {
            val t = b.transactions(g, accountId)
            _state.update { if (it.openId == accountId) it.copy(transactions = t) else it }
        } catch (e: ShellProblem) {
            problem(e, "Could not load the transactions.")
        }
    }

    fun show(accountId: String) {
        _state.update { it.copy(openId = accountId, transactions = emptyList(), form = null, error = "") }
        scope.launch { loadTransactions(accountId) }
    }

    fun back() = _state.update { it.copy(openId = null, transactions = emptyList(), form = null, error = "") }
    fun cancel() = _state.update { it.copy(form = null, error = "") }
    /** Re-read accounts and categories, for the parts of Budget that change them. */
    fun refresh() { scope.launch { load() } }
    fun edit(f: LedgerForm) = _state.update { it.copy(form = f) }
    fun startAccount() = _state.update { it.copy(form = LedgerForm.AddAccount()) }

    fun startTransaction() {
        val id = _state.value.openId ?: return
        _state.update { it.copy(form = LedgerForm.AddTransaction(id, date = today().toString())) }
    }

    fun canSave(f: LedgerForm?): Boolean = when (f) {
        is LedgerForm.AddAccount -> f.name.isNotBlank() && f.currency.trim().length == 3
        is LedgerForm.AddTransaction -> f.amount.isNotBlank() && f.date.isNotBlank()
        null -> false
    }

    fun save() {
        val g = groupId ?: return
        val f = _state.value.form ?: return
        if (!canSave(f)) return
        val st = _state.value
        val request: Any = when (f) {
            is LedgerForm.AddAccount -> {
                val cur = f.currency.trim().uppercase()
                val opening = if (f.opening.isBlank()) 0L else Money.parse(f.opening, st.digits(cur))
                if (opening == null) { _state.update { it.copy(error = "Enter the opening balance as a plain number, such as 250 or 250.00.") }; return }
                LedgerAccountRequest(name = f.name.trim(), kind = f.kind, currency = cur, changeId = f.changeId, opening = opening)
            }
            is LedgerForm.AddTransaction -> {
                val cur = st.accounts.firstOrNull { it.id == f.accountId }?.currency ?: "USD"
                val n = Money.parse(f.amount, st.digits(cur))
                if (n == null || n <= 0) { _state.update { it.copy(error = "Enter an amount above zero, such as 12 or 12.50.") }; return }
                LedgerTransactionRequest(
                    date = f.date, amount = if (f.out) -n else n, changeId = f.changeId, accountId = f.accountId,
                    payee = f.payee.trim().ifEmpty { null }, note = f.note.trim().ifEmpty { null }, categoryId = f.categoryId.ifEmpty { null },
                    status = if (f.pending) LedgerTransactionRequest.Status.pending else LedgerTransactionRequest.Status.cleared,
                )
            }
        }
        _state.update { it.copy(busy = true, error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            var failed = false
            try {
                when (request) {
                    is LedgerAccountRequest -> b.createAccount(g, request)
                    is LedgerTransactionRequest -> b.addTransaction(g, request)
                }
            } catch (e: ShellProblem) { failed = true; problem(e, "That did not work.") }
            _state.update { it.copy(busy = false, form = if (failed) it.form else null) }
            val keep = _state.value.error.takeIf { failed }
            load()
            if (keep != null) _state.update { it.copy(error = keep) }
        }
    }

    /** A new category from a name and whether it is for money in or out; the list reloads so it shows at once. */
    fun addCategory(name: String, income: Boolean) {
        val g = groupId ?: return
        if (name.isBlank()) return
        _state.update { it.copy(busy = true, error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            var failed = false
            try {
                b.createCategory(g, LedgerCategoryRequest(name = name.trim(), flow = if (income) LedgerCategoryRequest.Flow.income else LedgerCategoryRequest.Flow.expense, changeId = UUID.randomUUID().toString()))
            } catch (e: ShellProblem) { failed = true; problem(e, "That did not work.") }
            _state.update { it.copy(busy = false) }
            val keep = _state.value.error.takeIf { failed }
            load()
            if (keep != null) _state.update { it.copy(error = keep) }
        }
    }

    fun delete(transactionId: String) {
        val g = groupId ?: return
        _state.update { it.copy(busy = true, error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            var failed = false
            try { b.deleteTransaction(g, transactionId) } catch (e: ShellProblem) { failed = true; problem(e, "That did not work.") }
            _state.update { it.copy(busy = false) }
            val keep = _state.value.error.takeIf { failed }
            load()
            if (keep != null) _state.update { it.copy(error = keep) }
        }
    }
}
