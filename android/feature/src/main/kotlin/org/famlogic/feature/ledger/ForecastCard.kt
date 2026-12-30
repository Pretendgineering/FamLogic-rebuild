package org.famlogic.feature.ledger

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import org.famlogic.core.ledger.ForecastModel
import org.famlogic.core.ledger.ForecastWords
import org.famlogic.core.ledger.LedgerModel
import org.famlogic.core.ledger.Money
import org.famlogic.core.ui.BannerKind
import org.famlogic.core.ui.ButtonKind
import org.famlogic.core.ui.Fam
import org.famlogic.core.ui.FamBanner
import org.famlogic.core.ui.FamButton
import org.famlogic.core.ui.FamChoice
import org.famlogic.core.ui.FamChoiceRow
import org.famlogic.core.ui.FamDateTimeField
import org.famlogic.core.ui.FamField
import org.famlogic.core.ui.FamSkeleton
import org.famlogic.core.ui.FamText
import org.famlogic.core.ui.FamTextStyle

private fun day(key: String): String = runCatching {
    val d = LocalDate.parse(key)
    d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()) + " " + d.dayOfMonth + " " + d.month.getDisplayName(TextStyle.SHORT, Locale.getDefault())
}.getOrDefault(key)

private fun range(a: String, b: String) = day(a) + " to " + day(b)

/** Forecast on Android: what falls due against what is held, one currency at a time. It guesses no income and moves no money. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ForecastPanel(model: ForecastModel, ledger: LedgerModel, family: Boolean) {
    val s by model.state.collectAsState()
    val l by ledger.state.collectAsState()
    val c = Fam.colors
    if (s.error.isNotEmpty()) FamBanner(BannerKind.Error, s.error)
    val f = s.form
    val fc = s.forecast
    when {
        !s.loaded -> FamSkeleton(lines = 3)
        s.refused -> FamText("The family's forecast is not available to you. A Group Admin can change who sees it.", color = c.muted)
        f != null -> {
            FamText(if (f.id == null) "Add pay you expect" else "Change this pay", style = FamTextStyle.Card)
            FamField("Name", f.name, { model.edit(f.copy(name = it.take(80))) })
            if (f.id == null) Currencies(f.currency, l.accounts.map { it.currency }.ifEmpty { l.currencies.map { it.code } }.distinct()) { model.edit(f.copy(currency = it)) }
            FamField("Amount in ${f.currency}", f.amount, { model.edit(f.copy(amount = it)) }, keyboardType = KeyboardType.Decimal)
            FamDateTimeField("Next pay day", f.start, { model.edit(f.copy(start = it)) }, dateOnly = true)
            FamText("Repeats", weight = FontWeight.SemiBold)
            FamChoiceRow { for ((rule, label) in ForecastWords.rules) FamChoice(label, f.rule == rule, { model.edit(f.copy(rule = rule)) }) }
            val into = l.accounts.filter { it.currency == f.currency && !it.archived }
            if (into.isNotEmpty()) {
                FamText("Paid into", weight = FontWeight.SemiBold)
                FamChoiceRow {
                    FamChoice("No account in particular", f.accountId.isEmpty(), { model.edit(f.copy(accountId = "")) })
                    for (a in into) FamChoice(a.name, f.accountId == a.id, { model.edit(f.copy(accountId = a.id)) })
                }
            }
            FamText("This is only a note of what you expect. FamLogic reads no bank and never guesses income.", color = c.muted)
            Buttons("Save", model.canSave(f), s.busy, { model.cancel() }, { model.savePay() })
        }
        else -> {
            FamText(if (family) "What the family's bills and subscriptions ask for. Income is not guessed, and nothing here moves money." else "What is coming due against what you hold. Income is not guessed, and nothing here moves money.", color = c.muted)
            FamText("Look ahead", weight = FontWeight.SemiBold)
            FamChoiceRow { for ((d, label) in ForecastWords.aheads) FamChoice(label, s.days == d, { model.look(days = d) }) }
            FamText("Group by", weight = FontWeight.SemiBold)
            FamChoiceRow { for ((p, label) in ForecastWords.periods) FamChoice(label, s.period == p, { model.look(period = p) }) }
            if (!family) {
                FamText("Your pay", weight = FontWeight.SemiBold)
                FamText("Money you expect, typed in by you. It stays private to you and counts only in your own forecast.", color = c.muted)
                for (p in s.pays) {
                    val d = model.digitsOf(p.currency)
                    FamText(p.name + ", " + Money.format(p.amount, p.currency, d), weight = FontWeight.SemiBold)
                    FamText(ForecastWords.rule(p.rule) + ", next on " + day(p.start), color = c.muted)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
                        FamButton("Change ${p.name}", { model.startPay(p.currency, p) }, kind = ButtonKind.Secondary, enabled = !s.busy)
                        FamButton("Remove ${p.name}", { model.removePay(p) }, kind = ButtonKind.Secondary, enabled = !s.busy)
                    }
                }
                val currencies = l.accounts.map { it.currency }.ifEmpty { l.currencies.map { it.code } }.distinct()
                if (currencies.isNotEmpty()) FamButton("Add pay you expect", { model.startPay(currencies.first()) }, kind = ButtonKind.Secondary)
            }
            if (fc == null || fc.items.isEmpty()) {
                FamText(if (family) "Nothing from the family is due in this time." else "Nothing is due in this time. Add bills or subscriptions to see what is coming.", color = c.muted)
            } else {
                for (cur in fc.currencies.filter { it.short }) {
                    val d = model.digitsOf(cur.currency)
                    val pay = if ((cur.income ?: 0L) > 0) " plus " + Money.format(cur.income ?: 0L, cur.currency, d) + " of expected pay" else ""
                    FamBanner(BannerKind.Warn, "What falls due in ${cur.currency} is " + Money.format(cur.obligations, cur.currency, d) + ", which is " + Money.format(-cur.left, cur.currency, d) +
                        " more than the " + Money.format(cur.available, cur.currency, d) + " on hand in your cash accounts" + pay + ".")
                }
                for (a in fc.accounts.filter { it.short }) FamBanner(BannerKind.Warn, "${a.name} would go below zero on ${day(a.lowestOn)} if its bills are paid on their days.")
                FamText("What falls due, " + range(fc.from, fc.to), weight = FontWeight.SemiBold)
                for (cur in fc.currencies) {
                    val d = model.digitsOf(cur.currency)
                    FamText(Money.format(cur.obligations, cur.currency, d) + " due")
                    if (cur.estimated > 0) FamText(Money.format(cur.estimated, cur.currency, d) + " of that is an estimate.", color = c.muted)
                    if ((cur.income ?: 0L) > 0) FamText(Money.format(cur.income ?: 0L, cur.currency, d) + " of pay you said to expect is counted.", color = c.muted)
                    if (cur.known) {
                        FamText(Money.format(cur.available, cur.currency, d) + " on hand in cash accounts, " +
                            (if (cur.left >= 0) Money.format(cur.left, cur.currency, d) + " left after" else Money.format(-cur.left, cur.currency, d) + " short after") + ".", color = c.muted)
                    } else if (!family) FamText("No cash account in ${cur.currency} to compare with.", color = c.muted)
                }
                if (fc.accounts.isNotEmpty()) {
                    FamText("How accounts run", weight = FontWeight.SemiBold)
                    for (a in fc.accounts) {
                        val d = model.digitsOf(a.currency)
                        FamText(a.name + ", " + (if (a.short) "Goes below zero" else "Stays above zero"), weight = FontWeight.SemiBold, color = if (a.short) c.danger else c.text)
                        FamText(Money.format(a.balance, a.currency, d) + " today, lowest " + Money.format(a.lowest, a.currency, d) + " on " + day(a.lowestOn) + ", " + Money.format(a.ending, a.currency, d) + " at the end.", color = c.muted)
                    }
                }
                FamText("By pay period", weight = FontWeight.SemiBold)
                for (p in fc.periods) {
                    val d = model.digitsOf(p.currency)
                    FamText(range(p.start, p.end) + ", " + Money.format(p.obligations, p.currency, d))
                    FamText("${p.count} ${if (p.count == 1) "payment" else "payments"} in ${p.currency}", color = c.muted)
                }
                FamText("Coming up", weight = FontWeight.SemiBold)
                for (it in fc.items) {
                    val d = model.digitsOf(it.currency)
                    FamText(it.name + ", " + Money.format(it.amount, it.currency, d) + (if (it.estimated) " (estimate)" else ""), weight = FontWeight.SemiBold)
                    FamText((if (it.overdue) "Past due, counted as today" else day(it.date)) + ", " + (if (it.kind.value == "subscription") "renews" else "bill"), color = c.muted)
                }
            }
        }
    }
}
