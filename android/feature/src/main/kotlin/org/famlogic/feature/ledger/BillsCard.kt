package org.famlogic.feature.ledger

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import org.famlogic.core.api.models.LedgerBillMarkRequest
import org.famlogic.core.api.models.LedgerBillOccurrence
import org.famlogic.core.ledger.BillForm
import org.famlogic.core.ledger.BillWords
import org.famlogic.core.ledger.BillsModel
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

/** Bills on Android: what is due, what was paid toward it, and how to record a payment. [family] only changes the words; the server decides who may see the family's. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BillsPanel(model: BillsModel, ledger: LedgerModel, family: Boolean) {
    val s by model.state.collectAsState()
    val l by ledger.state.collectAsState()
    val c = Fam.colors
    if (s.error.isNotEmpty()) FamBanner(BannerKind.Error, s.error)
    val f = s.form
    val ok = model.canSave(f)
    when {
        !s.loaded -> FamSkeleton(lines = 3)
        s.refused -> FamText("The family's bills are not available to you. A Group Admin can change who sees them.", color = c.muted)
        f is BillForm.Add -> {
            FamText(if (f.editId.isEmpty()) "Add a bill" else "Change a bill", style = FamTextStyle.Card)
            FamField("Bill name", f.name, { model.edit(f.copy(name = it.take(80))) })
            FamField("Who it is paid to", f.payee, { model.edit(f.copy(payee = it.take(80))) })
            Currencies(f.currency, l.accounts.map { it.currency }.ifEmpty { l.currencies.map { it.code } }.distinct()) { model.edit(f.copy(currency = it)) }
            FamCheckLine(f.variable, { model.edit(f.copy(variable = it)) }, "The amount changes", "The amount changes each time")
            if (!f.variable) FamField("Amount in ${f.currency}", f.amount, { model.edit(f.copy(amount = it)) }, keyboardType = KeyboardType.Decimal)
            FamDateTimeField("First due date", f.start, { model.edit(f.copy(start = it)) }, dateOnly = true)
            FamText("Repeats", weight = FontWeight.SemiBold)
            FamChoiceRow { for ((rule, label) in BillWords.repeats) FamChoice(label, f.rule == rule, { model.edit(f.copy(rule = rule)) }) }
            if (f.editId.isNotEmpty()) {
                FamDateTimeField("New amount and schedule start on", f.from, { model.edit(f.copy(from = it)) }, dateOnly = true)
                FamText("Earlier months keep what they had.", style = FamTextStyle.Hint, color = c.muted)
            }
            FamCheckLine(f.autopay, { model.edit(f.copy(autopay = it)) }, "Paid automatically", "Paid automatically")
            FamText("Paid automatically is only a note. It never marks anything paid.", style = FamTextStyle.Hint, color = c.muted)
            FamText("Make a chore ahead of each due date", weight = FontWeight.SemiBold)
            FamChoiceRow { for ((days, label) in BillWords.chorePlans) FamChoice(label, f.choreLead == days, { model.edit(f.copy(choreLead = days)) }) }
            if (f.choreLead > 0) {
                if (s.people.isNotEmpty()) {
                    FamText("Who the chore is for", weight = FontWeight.SemiBold)
                    for ((id, name) in s.people) FamCheckLine(id in f.choreWho, { on -> model.edit(f.copy(choreWho = if (on) f.choreWho + id else f.choreWho - id)) }, name, name)
                    FamText(BillWords.CHORE_FAMILY, style = FamTextStyle.Hint, color = c.muted)
                } else {
                    FamText(BillWords.CHORE_MINE, style = FamTextStyle.Hint, color = c.muted)
                }
            }
            Buttons(if (f.editId.isEmpty()) "Add the bill" else "Save the bill", ok, s.busy, { model.cancel() }, { model.save() })
        }
        f is BillForm.Pay -> {
            val o = f.occurrence
            FamText("Pay ${o.name}, ${o.date}", style = FamTextStyle.Card)
            FamField("Amount in ${o.currency}", f.amount, { model.edit(f.copy(amount = it)) }, keyboardType = KeyboardType.Decimal)
            FamDateTimeField("Paid on", f.date, { model.edit(f.copy(date = it)) }, dateOnly = true)
            FamField("Note", f.note, { model.edit(f.copy(note = it.take(200))) })
            val accounts = if (family) emptyList() else l.accounts.filter { !it.archived && it.currency == o.currency }
            if (accounts.isNotEmpty()) {
                FamText("Also record it as money out of", weight = FontWeight.SemiBold)
                FamChoiceRow {
                    FamChoice("No account", f.accountId.isEmpty(), { model.edit(f.copy(accountId = "")) })
                    for (a in accounts) FamChoice("In ${a.name}", f.accountId == a.id, { model.edit(f.copy(accountId = a.id)) })
                }
            }
            Buttons("Record the payment", ok, s.busy, { model.cancel() }, { model.save() })
        }
        else -> {
            val currencies = l.accounts.map { it.currency }.ifEmpty { l.currencies.map { it.code } }.distinct()
            if (currencies.isNotEmpty()) FamButton(if (family) "Add a bill for the family" else "Add a bill", { model.startAdd(currencies.first()) }, kind = ButtonKind.Secondary)
            if (s.occurrences.isEmpty()) FamText(if (family) "No family bills yet." else "No bills yet. Add one to see what is due and when.", color = c.muted)
            for (o in s.occurrences) Occurrence(model, o, s.busy)
            if (s.bills.isNotEmpty()) {
                FamText("All bills", weight = FontWeight.SemiBold)
                for (b in s.bills) {
                    val last = b.terms.lastOrNull()
                    FamChoice(b.name, selected = false, onSelect = {}, hint = BillWords.repeat(b) + ", " + (if (last?.variable == true) "amount changes" else Money.format(last?.amount ?: 0, b.currency, model.digitsOf(b.currency))))
                    FamButton("Change ${b.name}", { model.startEdit(b) }, kind = ButtonKind.Secondary, enabled = !s.busy)
                    FamButton("Delete ${b.name}", { model.deleteBill(b.id) }, kind = ButtonKind.Secondary, enabled = !s.busy)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Occurrence(model: BillsModel, o: LedgerBillOccurrence, busy: Boolean) {
    val c = Fam.colors
    val d = model.digitsOf(o.currency)
    FamText(o.name + ", " + (BillWords.status[o.status] ?: o.status.value), weight = FontWeight.SemiBold, color = if (o.overdue) c.danger else c.text)
    FamText(BillWords.line(o, d), color = c.muted)
    for (p in o.payments) {
        FamText("Paid " + Money.format(p.amount, o.currency, d) + " on ${p.date}" + (if (!p.note.isNullOrBlank()) ": ${p.note}" else ""), color = c.muted)
        FamButton("Remove the ${Money.format(p.amount, o.currency, d)} payment on ${p.date}", { model.removePayment(o, p.id) }, kind = ButtonKind.Secondary, enabled = !busy)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
        if (o.status != LedgerBillOccurrence.Status.paid) FamButton("Pay ${o.name}, ${o.date}", { model.startPay(o) }, enabled = !busy)
        if (o.mark == null) {
            FamButton("Skip ${o.name}, ${o.date}", { model.mark(o, LedgerBillMarkRequest.State.skipped) }, kind = ButtonKind.Secondary, enabled = !busy)
            FamButton("Dispute ${o.name}, ${o.date}", { model.mark(o, LedgerBillMarkRequest.State.disputed) }, kind = ButtonKind.Secondary, enabled = !busy)
        } else FamButton("Clear the mark on ${o.name}, ${o.date}", { model.mark(o, null) }, kind = ButtonKind.Secondary, enabled = !busy)
    }
}

@Composable
internal fun Currencies(selected: String, options: List<String>, onPick: (String) -> Unit) {
    if (options.size < 2) return
    FamText("Currency", weight = FontWeight.SemiBold)
    FamChoiceRow { for (cur in options) FamChoice(cur, selected == cur, { onPick(cur) }) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Buttons(save: String, ok: Boolean, busy: Boolean, onCancel: () -> Unit, onSave: () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
        FamButton("Cancel", onCancel, kind = ButtonKind.Secondary)
        FamButton(save, onSave, busy = busy, enabled = ok && !busy)
    }
}
