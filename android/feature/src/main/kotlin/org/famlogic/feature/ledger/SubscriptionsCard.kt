package org.famlogic.feature.ledger

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import org.famlogic.core.api.models.LedgerSubscription
import org.famlogic.core.ledger.LedgerModel
import org.famlogic.core.ledger.Money
import org.famlogic.core.ledger.SubscriptionWords
import org.famlogic.core.ledger.SubscriptionsModel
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

/** Subscriptions on Android: what each costs a year, when it renews, and what to cancel or look over. Totals are per currency, never added across. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SubscriptionsPanel(model: SubscriptionsModel, ledger: LedgerModel, family: Boolean) {
    val s by model.state.collectAsState()
    val l by ledger.state.collectAsState()
    val c = Fam.colors
    if (s.error.isNotEmpty()) FamBanner(BannerKind.Error, s.error)
    val f = s.form
    when {
        !s.loaded -> FamSkeleton(lines = 3)
        s.refused -> FamText("The family's subscriptions are not available to you. A Group Admin can change who sees them.", color = c.muted)
        f != null -> {
            FamText("Add a subscription", style = FamTextStyle.Card)
            FamField("Subscription name", f.name, { model.edit(f.copy(name = it.take(80))) })
            FamField("Provider", f.provider, { model.edit(f.copy(provider = it.take(80))) })
            Currencies(f.currency, l.accounts.map { it.currency }.ifEmpty { l.currencies.map { it.code } }.distinct()) { model.edit(f.copy(currency = it)) }
            FamText("How often", weight = FontWeight.SemiBold)
            FamChoiceRow { for ((cy, label) in SubscriptionWords.cycles) FamChoice(label, f.cycle == cy, { model.edit(f.copy(cycle = cy)) }) }
            FamField("Price in ${f.currency}", f.amount, { model.edit(f.copy(amount = it)) }, keyboardType = KeyboardType.Decimal)
            FamDateTimeField("Next renewal", f.renews, { model.edit(f.copy(renews = it)) }, dateOnly = true)
            FamDateTimeField("Trial ends, if any", f.trialEnds, { model.edit(f.copy(trialEnds = it)) }, dateOnly = true)
            FamDateTimeField("Cancel by, if any", f.cancelBy, { model.edit(f.copy(cancelBy = it)) }, dateOnly = true)
            Buttons("Add the subscription", model.canSave(f), s.busy, { model.cancel() }, { model.save() })
        }
        else -> {
            val currencies = l.accounts.map { it.currency }.ifEmpty { l.currencies.map { it.code } }.distinct()
            if (currencies.isNotEmpty()) FamButton(if (family) "Add a subscription for the family" else "Add a subscription", { model.startAdd(currencies.first()) }, kind = ButtonKind.Secondary)
            if (s.subscriptions.isEmpty()) FamText(if (family) "No family subscriptions yet." else "No subscriptions yet. Add one to keep an eye on what renews.", color = c.muted)
            if (s.totals.isNotEmpty()) {
                FamText("What they cost", weight = FontWeight.SemiBold)
                for (t in s.totals) {
                    val d = model.digitsOf(t.currency)
                    FamText("${t.count} in ${t.currency}: " + Money.format(t.annual, t.currency, d) + " a year, about " + Money.format(t.monthly, t.currency, d) + " a month")
                }
            }
            for (sub in s.subscriptions) Subscription(model, sub, s.busy)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Subscription(model: SubscriptionsModel, sub: LedgerSubscription, busy: Boolean) {
    val c = Fam.colors
    val d = model.digitsOf(sub.currency)
    FamText(sub.name + ", " + SubscriptionWords.state(sub.state), weight = FontWeight.SemiBold)
    FamText(SubscriptionWords.line(sub, d), color = c.muted)
    FamText(Money.format(sub.annual, sub.currency, d) + " a year", color = c.muted)
    if (sub.flags.isNotEmpty()) FamText(sub.flags.joinToString(", ") { SubscriptionWords.flag(it) }, color = c.danger)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
        FamButton("I looked over ${sub.name}", { model.change(sub, reviewed = true) }, kind = ButtonKind.Secondary, enabled = !busy)
        for ((st, label) in SubscriptionWords.states) {
            if (st.value != sub.state.value) FamButton("$label ${sub.name}", { model.change(sub, state = st) }, kind = ButtonKind.Secondary, enabled = !busy)
        }
        FamButton("Delete ${sub.name}", { model.delete(sub) }, kind = ButtonKind.Secondary, enabled = !busy)
    }
}
