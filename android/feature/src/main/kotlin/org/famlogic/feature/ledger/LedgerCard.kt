package org.famlogic.feature.ledger

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import org.famlogic.core.api.models.LedgerAccountRequest
import org.famlogic.core.ledger.BudgetSuite
import org.famlogic.core.ledger.LedgerForm
import org.famlogic.core.ledger.LedgerModel
import org.famlogic.core.ledger.LedgerState
import org.famlogic.core.ledger.LedgerWords
import org.famlogic.core.ui.BannerKind
import org.famlogic.core.ui.ButtonKind
import org.famlogic.core.ui.Fam
import org.famlogic.core.ui.FamBanner
import org.famlogic.core.ui.FamButton
import org.famlogic.core.ui.FamCard
import org.famlogic.core.ui.FamChoice
import org.famlogic.core.ui.FamChoiceRow
import org.famlogic.core.ui.FamDateTimeField
import org.famlogic.core.ui.FamField
import org.famlogic.core.ui.FamCheckLine
import org.famlogic.core.ui.FamSkeleton
import org.famlogic.core.ui.NavItem
import org.famlogic.core.ui.FamTabs
import org.famlogic.core.ui.FamText
import org.famlogic.core.ui.FamTextStyle

/** Budget on Android: accounts, budgets, goals, bills, subscriptions, forecast, one tab each, all in the person's own ledger. Never a total across currencies. */
@Composable
fun LedgerCard(suite: BudgetSuite) {
    var tab by rememberSaveable { mutableStateOf("accounts") }
    var family by rememberSaveable { mutableStateOf(false) }
    val tabs = listOf("accounts" to "Accounts", "budgets" to "Budgets", "goals" to "Goals", "bills" to "Bills", "subscriptions" to "Subscriptions", "forecast" to "Forecast")
    FamCard(title = "Budget") {
        FamTabs(tabs.map { NavItem(it.first, it.second, emptyList()) }, tab, { tab = it })
        if (tab == "bills" || tab == "subscriptions" || tab == "forecast") {
            FamChoiceRow {
                FamChoice("Mine", !family, { family = false })
                FamChoice("The family's", family, { family = true })
            }
        }
        when (tab) {
            "budgets" -> BudgetsPanel(suite.budgets, suite.ledger)
            "goals" -> GoalsPanel(suite.goals, suite.ledger)
            "bills" -> BillsPanel(if (family) suite.familyBills else suite.bills, suite.ledger, family)
            "subscriptions" -> SubscriptionsPanel(if (family) suite.familySubscriptions else suite.subscriptions, suite.ledger, family)
            "forecast" -> ForecastPanel(if (family) suite.familyForecast else suite.forecast, suite.ledger, family)
            else -> AccountsPanel(suite.ledger)
        }
    }
}

/** The accounts part: my accounts with a balance in each one's own currency, and the entries in each. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountsPanel(model: LedgerModel) {
    val s by model.state.collectAsState()
    val c = Fam.colors
    run {
        if (s.error.isNotEmpty()) FamBanner(BannerKind.Error, s.error)
        val f = s.form
        val ok = model.canSave(f)
        when {
            !s.loaded -> FamSkeleton(lines = 3)
            f is LedgerForm.AddAccount -> AccountForm(model, f, ok, s.busy)
            f is LedgerForm.AddTransaction -> TransactionForm(model, s, f, ok, s.busy)
            s.open != null -> Entries(model, s)
            else -> {
                FamButton("Add an account", { model.startAccount() }, kind = ButtonKind.Secondary)
                if (s.accounts.isEmpty()) FamText("No accounts yet. Add one to start keeping track.", color = c.muted)
                for (a in s.accounts) {
                    FamChoice(a.name, selected = false, onSelect = { model.show(a.id) }, hint = LedgerWords.accountHint(a) + ", " + s.money(a.balance, a.currency))
                }
                if (s.totals.isNotEmpty()) {
                    FamText("Balances", weight = FontWeight.SemiBold)
                    for (t in s.totals) FamText(s.money(t.balance, t.currency) + (if (t.cleared != t.balance) " (" + s.money(t.cleared, t.currency) + " cleared)" else ""))
                    if (s.totals.size > 1) FamText("Each currency is shown on its own; they are never added together.", style = FamTextStyle.Hint, color = c.muted)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Entries(model: LedgerModel, s: LedgerState) {
    val a = s.open ?: return
    val c = Fam.colors
    FamText(a.name, style = FamTextStyle.Card)
    FamText("Balance " + s.money(a.balance, a.currency) + (if (a.cleared != a.balance) ", " + s.money(a.cleared, a.currency) + " cleared" else ""))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
        FamButton("Add a transaction", { model.startTransaction() }, enabled = !s.busy)
        FamButton("All accounts", { model.back() }, kind = ButtonKind.Secondary)
    }
    if (s.transactions.isEmpty()) FamText("No transactions yet", color = c.muted)
    for (t in s.transactions) {
        val cat = s.categories.firstOrNull { it.id == t.categoryId }?.name
        FamChoice(
            LedgerWords.transactionLine(t), selected = false, onSelect = {},
            hint = s.money(t.amount, t.currency) + ", " + LedgerWords.statusWord(t) + (if (cat != null) ", $cat" else ""),
        )
        if (t.transferId == null) FamButton("Delete " + (t.payee?.takeIf { it.isNotBlank() } ?: "this entry") + ", " + t.date, { model.delete(t.id) }, kind = ButtonKind.Secondary, enabled = !s.busy)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountForm(model: LedgerModel, f: LedgerForm.AddAccount, ok: Boolean, busy: Boolean) {
    FamText("Add an account", style = FamTextStyle.Card)
    FamField("Account name", f.name, { model.edit(f.copy(name = it.take(80))) })
    FamText("Kind", weight = FontWeight.SemiBold)
    FamChoiceRow { for ((k, label) in LedgerWords.kinds) FamChoice(label, f.kind == k, { model.edit(f.copy(kind = k)) }) }
    FamField("Currency, three letters", f.currency, { model.edit(f.copy(currency = it.take(3).uppercase())) })
    FamField("Opening balance", f.opening, { model.edit(f.copy(opening = it)) }, keyboardType = KeyboardType.Decimal)
    Buttons(model, "Add the account", ok, busy)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TransactionForm(model: LedgerModel, s: LedgerState, f: LedgerForm.AddTransaction, ok: Boolean, busy: Boolean) {
    val cur = s.accounts.firstOrNull { it.id == f.accountId }?.currency ?: "USD"
    FamText("Add a transaction", style = FamTextStyle.Card)
    FamChoiceRow {
        FamChoice("Money out", f.out, { model.edit(f.copy(out = true)) })
        FamChoice("Money in", !f.out, { model.edit(f.copy(out = false)) })
    }
    FamField("Amount in $cur", f.amount, { model.edit(f.copy(amount = it)) }, keyboardType = KeyboardType.Decimal)
    FamField("Payee", f.payee, { model.edit(f.copy(payee = it.take(120))) })
    FamDateTimeField("Date", f.date, { model.edit(f.copy(date = it)) }, dateOnly = true)
    if (s.categories.isNotEmpty()) {
        FamText("Category", weight = FontWeight.SemiBold)
        FamChoiceRow {
            FamChoice("None", f.categoryId.isEmpty(), { model.edit(f.copy(categoryId = "")) })
            for (cat in s.categories.filter { !it.archived }) FamChoice(cat.name, f.categoryId == cat.id, { model.edit(f.copy(categoryId = cat.id)) })
        }
    }
    FamField("Note", f.note, { model.edit(f.copy(note = it.take(500))) })
    FamCheckLine(f.pending, { model.edit(f.copy(pending = it)) }, "Pending", "Not cleared yet")
    Buttons(model, "Add the transaction", ok, busy)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Buttons(model: LedgerModel, save: String, ok: Boolean, busy: Boolean) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
        FamButton("Cancel", { model.cancel() }, kind = ButtonKind.Secondary)
        FamButton(save, { model.save() }, busy = busy, enabled = ok && !busy)
    }
}
