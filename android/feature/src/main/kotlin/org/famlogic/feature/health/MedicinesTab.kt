package org.famlogic.feature.health

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import org.famlogic.core.api.models.HealthDose
import org.famlogic.core.api.models.HealthMedicine
import org.famlogic.core.health.HealthWords
import org.famlogic.core.health.MedicineState
import org.famlogic.core.health.MedicineWords
import org.famlogic.core.health.MedicinesModel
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
import org.famlogic.core.ui.FamSkeleton
import org.famlogic.core.ui.FamText
import org.famlogic.core.ui.FamTextStyle

/** Medicines: what a person takes and when they took it. Only they see them; the app never suggests a dose or a gap. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MedicinesTab(model: MedicinesModel) {
    val s by model.state.collectAsState()
    val c = Fam.colors
    Column(verticalArrangement = Arrangement.spacedBy(Fam.space(3))) {
        FamCard(title = "Medicines") {
            FamText(MedicineWords.PRIVATE, style = FamTextStyle.Hint, color = c.muted)
            if (s.error.isNotEmpty() && s.form == null && s.logging == null) FamBanner(BannerKind.Error, s.error)
            if (s.notice.isNotEmpty()) FamBanner(BannerKind.Info, "${s.notice} The dose is on record.")
            FamButton("Add a medicine", model::startAdd)
            if (!s.loaded) FamSkeleton(lines = 3)
            else if (s.items.isEmpty()) FamText("No medicines yet.", style = FamTextStyle.Hint, color = c.muted)
            for (m in s.items) Medicine(model, s, m)
        }
        if (s.form != null) MedicineForm(model, s)
        if (s.logging != null) DoseForm(model, s)
        if (s.viewing != null) DoseHistory(model, s)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Medicine(model: MedicinesModel, s: MedicineState, m: HealthMedicine) {
    val c = Fam.colors
    FamText(m.name + if (m.dose.isNotEmpty()) ", ${m.dose}" else "", weight = FontWeight.Bold)
    FamText(MedicineWords.gapWords(m.minGapMinutes), style = FamTextStyle.Hint, color = c.muted)
    if (m.refillOn.isNotEmpty()) FamText("Refill on ${m.refillOn}", style = FamTextStyle.Hint, color = c.muted)
    if (m.stoppedOn.isNotEmpty()) FamText("Stopped on ${m.stoppedOn}", style = FamTextStyle.Hint, color = c.muted)
    if (m.note.isNotEmpty()) FamText(m.note)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
        FamButton("Log a dose", { model.startDose(m) }, modifier = Modifier.semantics { contentDescription = "Log a dose of ${m.name}" })
        FamButton("History", { model.showHistory(m) }, kind = ButtonKind.Secondary, modifier = Modifier.semantics { contentDescription = "History of ${m.name}" })
        FamButton("Change", { model.startEdit(m) }, kind = ButtonKind.Secondary, modifier = Modifier.semantics { contentDescription = "Change ${m.name}" })
        FamButton("Delete", { model.delete(m) }, kind = ButtonKind.Secondary, busy = s.busy == "d${m.id}", modifier = Modifier.semantics { contentDescription = "Delete ${m.name}" })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MedicineForm(model: MedicinesModel, s: MedicineState) {
    val f = s.form ?: return
    val c = Fam.colors
    FamCard(title = if (s.editing != null) "Change ${s.editing!!.name}" else "Add a medicine") {
        if (s.error.isNotEmpty()) FamBanner(BannerKind.Error, s.error)
        FamField("Name", f.name, { model.edit(f.copy(name = it.take(80))) })
        FamField("Dose, as you take it", f.dose, { model.edit(f.copy(dose = it.take(80))) })
        FamText("Time between doses, if you want a warning", weight = FontWeight.SemiBold)
        FamField("How long", f.gap, { model.edit(f.copy(gap = it)) })
        FamChoiceRow {
            FamChoice("Hours", f.gapHours, { model.edit(f.copy(gapHours = true)) })
            FamChoice("Minutes", !f.gapHours, { model.edit(f.copy(gapHours = false)) })
        }
        FamText(MedicineWords.GAP_NOTE, style = FamTextStyle.Hint, color = c.muted)
        FamDateTimeField("Refill on, if you know", f.refillOn, { model.edit(f.copy(refillOn = it)) }, dateOnly = true)
        FamDateTimeField("Stopped on, if you have", f.stoppedOn, { model.edit(f.copy(stoppedOn = it)) }, dateOnly = true)
        FamField("A note, if you like", f.note, { model.edit(f.copy(note = it.take(500))) })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
            FamButton("Save", model::save, busy = s.busy == "save", enabled = s.busy != "save" && f.name.isNotBlank())
            FamButton("Cancel", model::close, kind = ButtonKind.Secondary)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DoseForm(model: MedicinesModel, s: MedicineState) {
    val m = s.logging ?: return
    val d = s.dose
    val near = s.near(model.zone)
    FamCard(title = "Log a dose of ${m.name}") {
        if (s.error.isNotEmpty()) FamBanner(BannerKind.Error, s.error)
        FamChoiceRow {
            FamChoice("Taken", !d.skipped, { model.editDose(d.copy(skipped = false)) })
            FamChoice("Skipped", d.skipped, { model.editDose(d.copy(skipped = true)) })
        }
        FamDateTimeField("When", d.at, { model.editDose(d.copy(at = it)) })
        FamField("A note, if you like", d.note, { model.editDose(d.copy(note = it.take(300))) })
        if (near != null) {
            val set = MedicineWords.gapWords(m.minGapMinutes).removePrefix("At least ").removeSuffix(" between doses")
            FamBanner(BannerKind.Info, "Another dose is on record ${HealthWords.minutesWords(near.second)} away. That is closer than the $set you set. It only warns: you can still log it.")
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
            FamButton(if (near != null && s.confirming) "Log it anyway" else if (near != null) "Log it" else "Save", model::logDose, busy = s.busy == "dose", enabled = s.busy != "dose")
            FamButton("Cancel", model::closeDose, kind = ButtonKind.Secondary)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DoseHistory(model: MedicinesModel, s: MedicineState) {
    val m = s.viewing ?: return
    val c = Fam.colors
    FamCard(title = "History of ${m.name}") {
        if (s.error.isNotEmpty()) FamBanner(BannerKind.Error, s.error)
        if (s.viewed.isEmpty()) FamText("No doses on record.", style = FamTextStyle.Hint, color = c.muted)
        for (d in s.viewed) Dose(model, s, d)
        FamButton("Close", model::closeHistory, kind = ButtonKind.Secondary)
    }
}

@Composable
private fun Dose(model: MedicinesModel, s: MedicineState, d: HealthDose) {
    val c = Fam.colors
    FamText((if (d.outcome == HealthDose.Outcome.skipped) "Skipped, " else "Taken, ") + HealthWords.whenText(d.at), weight = FontWeight.SemiBold)
    if (!d.note.isNullOrEmpty()) FamText(d.note!!)
    if (d.by != null) FamText("Given by a carer", style = FamTextStyle.Hint, color = c.muted)
    FamButton("Take back", { model.takeBack(d) }, kind = ButtonKind.Secondary, busy = s.busy == "x${d.id}", modifier = Modifier.semantics { contentDescription = "Take back the dose from ${HealthWords.whenText(d.at)}" })
}
