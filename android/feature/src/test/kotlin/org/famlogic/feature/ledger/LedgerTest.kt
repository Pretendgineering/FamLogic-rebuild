package org.famlogic.feature.ledger

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.api.models.LedgerAccount
import org.famlogic.core.api.models.LedgerAccountRequest
import org.famlogic.core.api.models.LedgerCategory
import org.famlogic.core.api.models.LedgerCurrency
import org.famlogic.core.api.models.LedgerCurrencyTotal
import org.famlogic.core.api.models.LedgerTransaction
import org.famlogic.core.api.models.LedgerTransactionRequest
import org.famlogic.core.ledger.LedgerAccounts
import org.famlogic.core.ledger.LedgerBackend
import org.famlogic.core.ledger.LedgerModel
import org.famlogic.core.ledger.NoLedgerBackend
import org.famlogic.core.ui.FamTheme
import org.famlogic.core.ui.SchemePref
import org.famlogic.core.ui.UiMode
import org.famlogic.core.ui.UiPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

object NoPanels {
    val budgets = org.famlogic.core.ledger.BudgetsModel({ org.famlogic.core.ledger.NoBudgetsBackend }, CoroutineScope(Dispatchers.Unconfined), { 2 })
    val goals = org.famlogic.core.ledger.GoalsModel({ org.famlogic.core.ledger.NoGoalsBackend }, CoroutineScope(Dispatchers.Unconfined), { 2 })
}

/** The Cedar household's ledger: made-up people and amounts only. */
class FakeLedger : LedgerBackend by NoLedgerBackend {
    val log = mutableListOf<String>()
    var fail: String? = null
    val accounts = mutableListOf(
        LedgerAccount(id = "a1", name = "Cedar checking", kind = LedgerAccount.Kind.checking, currency = "USD", opening = 100000, archived = false, balance = 95679, cleared = 100000, count = 2),
        LedgerAccount(id = "a2", name = "Trip cash", kind = LedgerAccount.Kind.cash, currency = "EUR", opening = 20000, archived = false, balance = 20000, cleared = 20000, count = 0),
    )
    val txns = mutableListOf(
        LedgerTransaction(id = "t1", accountId = "a1", currency = "USD", date = "2026-12-20", amount = -4321, status = LedgerTransaction.Status.pending, payee = "Corner market", categoryId = "c1"),
        LedgerTransaction(id = "t2", accountId = "a1", currency = "USD", date = "2026-12-19", amount = 0, status = LedgerTransaction.Status.cleared, payee = "Cedar allowance"),
    )
    override suspend fun accounts(groupId: String) = LedgerAccounts(
        accounts.toList(),
        listOf(LedgerCurrencyTotal(currency = "USD", balance = 95679, cleared = 100000), LedgerCurrencyTotal(currency = "EUR", balance = 20000, cleared = 20000)),
        listOf(LedgerCurrency(code = "USD", digits = 2), LedgerCurrency(code = "EUR", digits = 2), LedgerCurrency(code = "JPY", digits = 0)),
    )
    override suspend fun categories(groupId: String) = listOf(LedgerCategory(id = "c1", name = "Groceries", flow = LedgerCategory.Flow.expense, archived = false))
    override suspend fun transactions(groupId: String, accountId: String) = txns.filter { it.accountId == accountId }
    override suspend fun createAccount(groupId: String, request: LedgerAccountRequest) {
        fail?.let { throw org.famlogic.core.session.ShellProblem(it) }
        log += "account ${request.name} ${request.kind.value} ${request.currency} ${request.opening} ${request.changeId.isNotEmpty()}"
    }
    override suspend fun createCategory(groupId: String, request: org.famlogic.core.api.models.LedgerCategoryRequest) { log += "category ${request.name} ${request.flow.value}" }
    override suspend fun addTransaction(groupId: String, request: LedgerTransactionRequest) {
        fail?.let { throw org.famlogic.core.session.ShellProblem(it) }
        log += "txn ${request.accountId} ${request.amount} ${request.payee} ${request.date} ${request.categoryId} ${request.status?.value}"
    }
    override suspend fun deleteTransaction(groupId: String, transactionId: String) { log += "delete $transactionId"; txns.removeAll { it.id == transactionId } }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h2400dp-xxhdpi")
class LedgerTest {
    @get:Rule val rule = createComposeRule()
    private val out = File(System.getenv("FAMLOGIC_SHOTS") ?: "build/screenshots")
    private fun shot(name: String) { out.mkdirs(); rule.onRoot().captureRoboImage(File(out, "ledger-$name.png").path) }
    private fun model(b: LedgerBackend) = LedgerModel({ b }, CoroutineScope(Dispatchers.Unconfined), today = { LocalDate.of(2026, 12, 24) }).also { it.open("g1") }

    @Test fun accountsShowTheirOwnCurrencyAndNeverAddAcrossCurrencies() {
        val m = model(FakeLedger())
        rule.setContent { FamTheme(UiPrefs()) { LedgerCard(m, NoPanels.budgets, NoPanels.goals) } }
        rule.onNodeWithText("Cedar checking").assertExists()
        // Each shows on its account's row and once in the balances, each in its own currency.
        assertEquals(2, rule.onAllNodesWithText("956.79 USD", substring = true).fetchSemanticsNodes().size)
        assertEquals(2, rule.onAllNodesWithText("200.00 EUR", substring = true).fetchSemanticsNodes().size)
        rule.onNodeWithText("956.79 USD (1,000.00 USD cleared)").assertExists()
        rule.onNodeWithText("Each currency is shown on its own; they are never added together.").assertExists()
        shot("accounts-phone")
    }

    @Test fun addingAnAccountReadsTheOpeningBalanceInItsCurrency() {
        val b = FakeLedger()
        val m = model(b)
        rule.setContent { FamTheme(UiPrefs()) { LedgerCard(m, NoPanels.budgets, NoPanels.goals) } }
        rule.onNodeWithText("Add an account").performClick()
        assertFalse(m.canSave(m.state.value.form))
        rule.onNodeWithContentDescription("Account name").performTextReplacement("Lake savings")
        rule.onNodeWithText("Savings").performClick()
        rule.onNodeWithContentDescription("Currency, three letters").performTextReplacement("jpy")
        rule.onNodeWithContentDescription("Opening balance").performTextReplacement("5000")
        rule.onNodeWithText("Add the account").performClick()
        assertEquals(listOf("account Lake savings savings JPY 5000 true"), b.log)
    }

    @Test fun anOpeningBalanceWithTooManyDecimalsIsRefused() {
        val b = FakeLedger()
        val m = model(b)
        m.startAccount()
        m.edit(org.famlogic.core.ledger.LedgerForm.AddAccount(name = "Wallet", currency = "JPY", opening = "5.5"))
        m.save()
        assertEquals("Enter the opening balance as a plain number, such as 250 or 250.00.", m.state.value.error)
        assertTrue(b.log.isEmpty())
    }

    @Test fun anAccountOpensWithItsEntriesAndAMoneyOutEntryIsSavedNegative() {
        val b = FakeLedger()
        val m = model(b)
        rule.setContent { FamTheme(UiPrefs()) { LedgerCard(m, NoPanels.budgets, NoPanels.goals) } }
        rule.onNodeWithText("Cedar checking").performClick()
        rule.onNodeWithText("Corner market, 2026-12-20").assertExists()
        rule.onNodeWithText("\u221243.21 USD, pending, Groceries", substring = true).assertExists()
        shot("entries-phone")
        rule.onNodeWithText("Add a transaction").performClick()
        rule.onNodeWithContentDescription("Amount in USD").performTextReplacement("12.5")
        rule.onNodeWithContentDescription("Payee").performTextReplacement("Bakery")
        rule.onNodeWithText("Groceries").performClick()
        shot("add-transaction-phone")
        rule.onNodeWithText("Add the transaction").performClick()
        assertEquals(listOf("txn a1 -1250 Bakery 2026-12-24 c1 cleared"), b.log)
    }

    @Test fun moneyInIsPositiveAndPendingIsKept() {
        val b = FakeLedger()
        val m = model(b)
        m.show("a1")
        m.startTransaction()
        m.edit((m.state.value.form as org.famlogic.core.ledger.LedgerForm.AddTransaction).copy(out = false, amount = "20", payee = "Gift", pending = true))
        m.save()
        assertEquals(listOf("txn a1 2000 Gift 2026-12-24 null pending"), b.log)
    }

    @Test fun aZeroOrWrongAmountSavesNothing() {
        val b = FakeLedger()
        val m = model(b)
        m.show("a1")
        m.startTransaction()
        for (bad in listOf("0", "abc", "1.234")) {
            m.edit((m.state.value.form as org.famlogic.core.ledger.LedgerForm.AddTransaction).copy(amount = bad))
            m.save()
            assertEquals("Enter an amount above zero, such as 12 or 12.50.", m.state.value.error)
        }
        assertTrue(b.log.isEmpty())
    }

    @Test fun aFailedSaveKeepsTheFormAndItsChangeIdSoARetryNeverAddsTwice() {
        val b = FakeLedger().also { it.fail = "Could not add the transaction." }
        val m = model(b)
        m.show("a1")
        m.startTransaction()
        val before = m.state.value.form as org.famlogic.core.ledger.LedgerForm.AddTransaction
        m.edit(before.copy(amount = "5"))
        m.save()
        assertEquals("Could not add the transaction.", m.state.value.error)
        val after = m.state.value.form as org.famlogic.core.ledger.LedgerForm.AddTransaction
        assertEquals(before.changeId, after.changeId)
        assertEquals("5", after.amount)
    }

    @Test fun anEntryCanBeDeleted() {
        val b = FakeLedger()
        val m = model(b)
        rule.setContent { FamTheme(UiPrefs()) { LedgerCard(m, NoPanels.budgets, NoPanels.goals) } }
        rule.onNodeWithText("Cedar checking").performClick()
        rule.onNodeWithText("Delete Corner market, 2026-12-20").performClick()
        assertEquals(listOf("delete t1"), b.log)
        rule.onNodeWithText("Corner market, 2026-12-20").assertDoesNotExist()
    }

    @Test fun emptyLedgerSaysSo() {
        val m = model(FakeLedger().also { it.accounts.clear() })
        rule.setContent { FamTheme(UiPrefs()) { LedgerCard(m, NoPanels.budgets, NoPanels.goals) } }
        rule.onNodeWithText("No accounts yet").assertExists()
    }

    @Test fun picturesInEasyDarkAndTablet() {
        val m = model(FakeLedger())
        m.show("a1")
        rule.setContent { FamTheme(UiPrefs(mode = UiMode.Easy, scheme = SchemePref.Dark)) { LedgerCard(m, NoPanels.budgets, NoPanels.goals) } }
        shot("entries-easy-dark")
    }
}
