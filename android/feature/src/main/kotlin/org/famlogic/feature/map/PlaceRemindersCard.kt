package org.famlogic.feature.map

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.font.FontWeight
import org.famlogic.core.api.models.Place
import org.famlogic.core.map.PlaceReminderWords
import org.famlogic.core.map.PlaceRemindersModel
import org.famlogic.core.ui.BannerKind
import org.famlogic.core.ui.ButtonKind
import org.famlogic.core.ui.Fam
import org.famlogic.core.ui.FamBanner
import org.famlogic.core.ui.FamButton
import org.famlogic.core.ui.FamCard
import org.famlogic.core.ui.FamChoice
import org.famlogic.core.ui.FamField
import org.famlogic.core.ui.FamSkeleton
import org.famlogic.core.ui.FamText
import org.famlogic.core.ui.FamTextStyle

/**
 * My own "when I arrive" and "when I leave" notes, under Map as on the web. A leave note can ask what I bought: the
 * list I give goes to Pantry only when I press Add to Pantry.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlaceRemindersCard(model: PlaceRemindersModel, places: List<Place>) {
    val s by model.state.collectAsState()
    val c = Fam.colors
    FamCard(title = PlaceReminderWords.TITLE) {
        if (s.error.isNotEmpty()) FamBanner(BannerKind.Error, s.error)
        if (s.note.isNotEmpty()) FamBanner(BannerKind.Info, s.note)
        if (!s.loaded) { FamSkeleton(lines = 2); return@FamCard }
        if (s.reminders.isEmpty()) FamText(PlaceReminderWords.EMPTY, color = c.muted)
        for (r in s.reminders) {
            FamText(r.text, weight = FontWeight.Bold)
            FamText(PlaceReminderWords.line(r), style = FamTextStyle.Hint, color = c.muted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
                if (r.askPurchase == true) FamButton(PlaceReminderWords.ASK_TEXT, { model.answer(r) }, kind = ButtonKind.Secondary)
                FamButton("Remove ${r.text}", { model.remove(r) }, kind = ButtonKind.Secondary, enabled = !s.busy)
            }
            if (s.answering == r.id) {
                for ((i, l) in s.lines.withIndex()) {
                    FamField("Item", l.name, { v -> model.editLine(i) { it.copy(name = v.take(80)) } })
                    FamField("Amount", l.quantity, { v -> model.editLine(i) { it.copy(quantity = v.filter { ch -> ch.isDigit() || ch == '.' }.take(8)) } })
                    FamField("Unit", l.unit, { v -> model.editLine(i) { it.copy(unit = v.take(20)) } })
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
                    FamButton("Another item", model::addLine, kind = ButtonKind.Secondary)
                    FamButton("Add to Pantry", model::addToPantry, enabled = !s.busy)
                    FamButton("Not now", model::notNow, kind = ButtonKind.Secondary)
                }
                FamText(PlaceReminderWords.PANTRY_NOTE, style = FamTextStyle.Hint, color = c.muted)
            }
        }

        FamText("Add a reminder", style = FamTextStyle.Card)
        FamText("Place", weight = FontWeight.SemiBold)
        for (p in places) FamChoice(p.name, s.placeId == p.id, { model.edit { it.copy(placeId = p.id) } })
        FamText("When", weight = FontWeight.SemiBold)
        FamChoice("I arrive", !s.leave, { model.edit { it.copy(leave = false, ask = false) } })
        FamChoice("I leave", s.leave, { model.edit { it.copy(leave = true) } })
        if (s.leave) FamChoice("Ask what I bought", s.ask, { model.edit { it.copy(ask = !it.ask) } })
        FamField("Reminder", s.text, { v -> model.edit { it.copy(text = v.take(200)) } })
        FamChoice("Only once", s.once, { model.edit { it.copy(once = !it.once) } })
        FamButton("Save reminder", model::save, enabled = s.canSave && !s.busy)
    }
}
