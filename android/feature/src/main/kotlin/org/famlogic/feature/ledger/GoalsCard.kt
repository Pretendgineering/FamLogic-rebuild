package org.famlogic.feature.ledger

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import org.famlogic.core.ledger.GoalForm
import org.famlogic.core.ledger.GoalWords
import org.famlogic.core.ledger.GoalsModel
import org.famlogic.core.ledger.LedgerModel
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

/** Savings goals on Android: what is put by toward each target, and the exact amount for each month left. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GoalsPanel(goals: GoalsModel, ledger: LedgerModel) {
    val s by goals.state.collectAsState()
    val l by ledger.state.collectAsState()
    val c = Fam.colors
    if (s.error.isNotEmpty()) FamBanner(BannerKind.Error, s.error)
    val f = s.form
    val ok = goals.canSave(f)
    when {
        !s.loaded -> FamSkeleton(lines = 3)
        f is GoalForm.Add -> {
            FamText("Add a goal", style = FamTextStyle.Card)
            FamField("Goal name", f.name, { goals.edit(f.copy(name = it.take(80))) })
            val currencies = l.accounts.map { it.currency }.distinct()
            if (currencies.size > 1) {
                FamText("Currency", weight = FontWeight.SemiBold)
                FamChoiceRow { for (cur in currencies) FamChoice(cur, f.currency == cur, { goals.edit(f.copy(currency = cur)) }) }
            }
            FamField("Target in ${f.currency}", f.target, { goals.edit(f.copy(target = it)) }, keyboardType = KeyboardType.Decimal)
            FamDateTimeField("Deadline, if any", f.deadline, { goals.edit(f.copy(deadline = it)) }, dateOnly = true)
            Buttons(goals, "Add the goal", ok, s.busy)
        }
        f is GoalForm.Put -> {
            FamText("Put money toward ${f.goal.name}", style = FamTextStyle.Card)
            FamField("Amount in ${f.goal.currency}", f.amount, { goals.edit(f.copy(amount = it)) }, keyboardType = KeyboardType.Decimal)
            FamDateTimeField("Date", f.date, { goals.edit(f.copy(date = it)) }, dateOnly = true)
            FamField("Note", f.note, { goals.edit(f.copy(note = it.take(200))) })
            Buttons(goals, "Put it by", ok, s.busy)
        }
        else -> {
            val currencies = l.accounts.map { it.currency }.distinct()
            if (currencies.isEmpty()) FamText("Add an account first; a goal is in the currency of your accounts.", color = c.muted)
            else FamButton("Add a goal", { goals.startAdd(currencies.first()) }, kind = ButtonKind.Secondary)
            if (s.goals.isEmpty()) FamText("No savings goals yet.", color = c.muted)
            for (g in s.goals) {
                val d = goals.digitsOf(g.currency)
                FamText(g.name + if (g.reached) ", reached" else "", style = FamTextStyle.Card)
                FamText(GoalWords.progress(g, d))
                if (g.deadline != null) FamText("By ${g.deadline}", color = c.muted)
                val plan = GoalWords.plan(g, d)
                if (plan.isNotEmpty()) FamText("Each month left: $plan", color = c.muted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
                    FamButton("Put money toward ${g.name}", { goals.startPut(g) }, kind = ButtonKind.Secondary, enabled = !s.busy)
                    FamButton("Delete ${g.name}", { goals.delete(g) }, kind = ButtonKind.Secondary, enabled = !s.busy)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Buttons(model: GoalsModel, save: String, ok: Boolean, busy: Boolean) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
        FamButton("Cancel", { model.cancel() }, kind = ButtonKind.Secondary)
        FamButton(save, { model.save() }, busy = busy, enabled = ok && !busy)
    }
}
