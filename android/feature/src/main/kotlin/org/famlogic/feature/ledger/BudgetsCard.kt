package org.famlogic.feature.ledger

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import org.famlogic.core.api.models.LedgerBudgetRequest
import org.famlogic.core.api.models.LedgerCategory
import org.famlogic.core.ledger.BudgetForm
import org.famlogic.core.ledger.BudgetWords
import org.famlogic.core.ledger.BudgetsModel
import org.famlogic.core.ledger.LedgerModel
import org.famlogic.core.ledger.Money
import org.famlogic.core.ui.BannerKind
import org.famlogic.core.ui.ButtonKind
import org.famlogic.core.ui.Fam
import org.famlogic.core.ui.FamBanner
import org.famlogic.core.ui.FamButton
import org.famlogic.core.ui.FamCheckLine
import org.famlogic.core.ui.FamChoice
import org.famlogic.core.ui.FamChoiceRow
import org.famlogic.core.ui.FamDateTimeField
import org.famlogic.core.ui.FamField
import org.famlogic.core.ui.FamSkeleton
import org.famlogic.core.ui.FamText
import org.famlogic.core.ui.FamTextStyle

/** Budgets on Android: each plan laid against what really happened, in its own currency. Transfers and other currencies never count. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BudgetsPanel(budgets: BudgetsModel, ledger: LedgerModel) {
    val s by budgets.state.collectAsState()
    val l by ledger.state.collectAsState()
    val c = Fam.colors
    if (s.error.isNotEmpty()) FamBanner(BannerKind.Error, s.error)
    val f = s.form
    val name = { id: String -> l.categories.firstOrNull { it.id == id }?.name ?: "A removed category" }
    when {
        !s.loaded -> FamSkeleton(lines = 3)
        f != null -> BudgetForm(budgets, f, l.categories.filter { !it.archived }, l.accounts.map { it.currency }.distinct(), l.digits(f.currency), budgets.canSave(f), s.busy, ledger)
        else -> {
            val currencies = l.accounts.map { it.currency }.distinct()
            if (currencies.isEmpty()) FamText("Add an account first; a budget is in the currency of your accounts.", color = c.muted)
            else FamButton("Add a budget", { budgets.start(currencies.first()) }, kind = ButtonKind.Secondary)
            if (s.budgets.isEmpty()) FamText("No budgets yet.", color = c.muted)
            FamChoiceRow { for (b in s.budgets) FamChoice(b.name + if (b.archived) " (archived)" else "", s.selectedId == b.id, { budgets.select(b.id) }) }
            val b = s.selected
            val r = s.report
            if (b != null) {
                FamText(b.name, style = FamTextStyle.Card)
                FamText(BudgetWords.period(b) + ", in " + b.currency, color = c.muted)
                if (r == null) FamSkeleton(lines = 2) else {
                    val d = l.digits(r.currency)
                    FamText("${r.start} to ${r.end}", weight = FontWeight.SemiBold)
                    FamText("Planned " + Money.format(r.planned.expense, r.currency, d) + " out, " + Money.format(r.planned.income, r.currency, d) + " in")
                    FamText("Actual " + Money.format(r.actual.expense, r.currency, d) + " out, " + Money.format(r.actual.income, r.currency, d) + " in")
                    if (r.unassigned.expense != 0L || r.unassigned.income != 0L) {
                        FamText("Not in any category: " + Money.format(r.unassigned.expense, r.currency, d) + " out, " + Money.format(r.unassigned.income, r.currency, d) + " in", color = c.muted)
                    }
                    for (line in r.lines) {
                        val over = line.left < 0
                        FamChoice(
                            name(line.categoryId), selected = false, onSelect = {},
                            hint = "Plan " + Money.format(line.limit, r.currency, d) + (if (line.carry != 0L) " plus " + Money.format(line.carry, r.currency, d) + " carried" else "") +
                                ", " + (if (line.flow.value == "income") "received " else "spent ") + Money.format(line.actual, r.currency, d) +
                                ", " + (if (over) "over by " + Money.format(-line.left, r.currency, d) else Money.format(line.left, r.currency, d) + " left"),
                        )
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
                    FamButton(if (b.archived) "Bring back" else "Archive", { budgets.archive(!b.archived) }, kind = ButtonKind.Secondary, enabled = !s.busy)
                    FamButton("Delete this budget", { budgets.delete() }, kind = ButtonKind.Secondary, enabled = !s.busy)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BudgetForm(model: BudgetsModel, f: BudgetForm, categories: List<LedgerCategory>, currencies: List<String>, digits: Int, ok: Boolean, busy: Boolean, ledger: LedgerModel) {
    val c = Fam.colors
    FamText("Add a budget", style = FamTextStyle.Card)
    FamField("Budget name", f.name, { model.edit(f.copy(name = it.take(80))) })
    if (currencies.size > 1) {
        FamText("Currency", weight = FontWeight.SemiBold)
        FamChoiceRow { for (cur in currencies) FamChoice(cur, f.currency == cur, { model.edit(f.copy(currency = cur, limits = f.limits)) }) }
    }
    FamText("How long", weight = FontWeight.SemiBold)
    FamChoiceRow { for ((p, label) in BudgetWords.periods) FamChoice(label, f.period == p, { model.edit(f.copy(period = p)) }) }
    if (f.period == LedgerBudgetRequest.Period.custom) {
        FamDateTimeField("First day", f.start, { model.edit(f.copy(start = it)) }, dateOnly = true)
        FamDateTimeField("Last day", f.end, { model.edit(f.copy(end = it)) }, dateOnly = true)
    }
    FamCheckLine(f.rollover, { model.edit(f.copy(rollover = it)) }, "Unspent money carries over", "Unspent money carries into the next period")
    FamText("Categories to plan", weight = FontWeight.SemiBold)
    if (categories.isEmpty()) FamText("No categories yet. Add one below.", color = c.muted)
    for (cat in categories) {
        val on = cat.id in f.limits
        FamCheckLine(on, { want -> model.edit(f.copy(limits = if (want) f.limits + (cat.id to "") else f.limits - cat.id)) }, "Plan ${cat.name}", cat.name + if (cat.flow.value == "income") ", money in" else "")
        if (on) FamField("Limit for ${cat.name} in ${f.currency}", f.limits[cat.id].orEmpty(), { model.edit(f.copy(limits = f.limits + (cat.id to it))) }, keyboardType = KeyboardType.Decimal)
    }
    NewCategory(ledger)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
        FamButton("Cancel", { model.cancel() }, kind = ButtonKind.Secondary)
        FamButton("Add the budget", { model.save() }, busy = busy, enabled = ok && !busy)
    }
}

/** A quick way to make a category without leaving the budget being built. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NewCategory(ledger: LedgerModel) {
    var name by remember { mutableStateOf("") }
    var income by remember { mutableStateOf(false) }
    FamField("New category name", name, { name = it.take(60) })
    FamChoiceRow {
        FamChoice("Money out", !income, { income = false })
        FamChoice("Money in", income, { income = true })
    }
    FamButton("Add the category", { ledger.addCategory(name, income); name = "" }, kind = ButtonKind.Secondary, enabled = name.isNotBlank())
}
