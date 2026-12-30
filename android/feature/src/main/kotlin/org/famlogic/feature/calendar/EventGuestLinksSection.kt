package org.famlogic.feature.calendar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import org.famlogic.core.calendar.EventGuestLinksModel
import org.famlogic.core.calendar.GuestWords
import org.famlogic.core.ui.BannerKind
import org.famlogic.core.ui.ButtonKind
import org.famlogic.core.ui.Fam
import org.famlogic.core.ui.FamBanner
import org.famlogic.core.ui.FamButton
import org.famlogic.core.ui.FamChoice
import org.famlogic.core.ui.FamField
import org.famlogic.core.ui.FamText
import org.famlogic.core.ui.FamTextStyle
import org.famlogic.feature.people.rememberCopy

/**
 * Guests without an account: a private link for each guest, for a party or a visit. The organiser chooses what the page
 * shows and sees what each guest said. Same words and options as the web's "Guests without an account".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EventGuestLinksSection(model: EventGuestLinksModel) {
    val s by model.state.collectAsState()
    if (!model.visible) return
    val copy = rememberCopy()
    FamText("Guests without an account", weight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
    FamText(GuestWords.INTRO, style = FamTextStyle.Hint, color = Fam.colors.muted)
    if (s.error.isNotEmpty()) FamBanner(BannerKind.Error, s.error)
    s.fresh?.let { f ->
        FamBanner(BannerKind.Success, "${f.label}: send them this link now. It is not shown again.")
        FamText(f.url)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
            FamButton("Copy link", { copy(f.url) }, kind = ButtonKind.Secondary)
            FamButton("Done", model::dismissFresh, kind = ButtonKind.Secondary)
        }
    }
    FamField("Who is it for (only you see this)", s.label, model::label)
    FamText("The link works for", style = FamTextStyle.Hint, color = Fam.colors.muted)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
        for ((d, label) in GuestWords.DAYS) FamChoice(label, s.days == d, { model.days(d) })
    }
    FamChoice("Show the place", s.showPlace, { model.showPlace(!s.showPlace) })
    FamChoice("Show the notes", s.showNotes, { model.showNotes(!s.showNotes) })
    FamText("Extra people they may bring", style = FamTextStyle.Hint, color = Fam.colors.muted)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
        for (n in listOf(0, 1, 2, 3, 4, 5, 10)) FamChoice(n.toString(), s.extraMax == n, { model.extraMax(n) })
    }
    FamField("A question to ask, such as dietary needs (optional)", s.ask, model::ask)
    FamButton("Make a link", model::make, enabled = !s.busy && s.label.isNotBlank())
    for (l in s.links) {
        FamText(l.label, weight = FontWeight.Medium)
        FamText(GuestWords.summary(l), style = FamTextStyle.Hint, color = Fam.colors.muted)
        if (l.answer.isNotEmpty()) FamText(l.answer, style = FamTextStyle.Hint, color = Fam.colors.muted)
        if (l.answer.isNotEmpty() && s.noting != l.id) {
            FamButton(if (l.id in s.noted) "Note another" else "Note a food need", { model.startNote(l) }, kind = ButtonKind.Secondary, enabled = !s.busy, modifier = Modifier.semantics { contentDescription = "Note a food need for ${l.label}" })
        }
        if (s.noting == l.id) {
            FamText(GuestWords.foodNote(l.label), style = FamTextStyle.Hint, color = Fam.colors.muted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
                for ((k, label) in GuestWords.FOOD_KINDS) FamChoice(label, s.foodKind == k, { model.foodKind(k) })
            }
            FamField("What to avoid", s.foodLabel, model::foodLabel)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
                for ((lv, label) in GuestWords.FOOD_LEVELS) FamChoice(label, s.foodLevel == lv, { model.foodLevel(lv) })
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
                FamButton("Save the note", { model.saveNote(l) }, enabled = !s.busy && s.foodLabel.isNotBlank())
                FamButton("Cancel", model::cancelNote, kind = ButtonKind.Secondary)
            }
        }
        FamButton("Stop", { model.stop(l) }, kind = ButtonKind.Secondary, enabled = !s.busy, modifier = Modifier.semantics { contentDescription = "Stop the link for ${l.label}" })
    }
}
