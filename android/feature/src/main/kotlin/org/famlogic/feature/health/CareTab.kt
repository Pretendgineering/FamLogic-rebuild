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
import org.famlogic.core.api.models.HealthCareGrant
import org.famlogic.core.health.CareModel
import org.famlogic.core.health.CareState
import org.famlogic.core.health.CareWords
import org.famlogic.core.health.HealthWords
import org.famlogic.core.ui.BannerKind
import org.famlogic.core.ui.ButtonKind
import org.famlogic.core.ui.Fam
import org.famlogic.core.ui.FamBanner
import org.famlogic.core.ui.FamButton
import org.famlogic.core.ui.FamCard
import org.famlogic.core.ui.FamCheckLine
import org.famlogic.core.ui.FamChoice
import org.famlogic.core.ui.FamChoiceRow
import org.famlogic.core.ui.FamDateTimeField
import org.famlogic.core.ui.FamField
import org.famlogic.core.ui.FamSkeleton
import org.famlogic.core.ui.FamText
import org.famlogic.core.ui.FamTextStyle

private fun sections(g: HealthCareGrant) = CareWords.sectionWords(g.sections.map { it.value })

/** Who can read a person's health records. A person keeps theirs to themselves; a carer is a named person who reads chosen sections until it is ended. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CareTab(model: CareModel) {
    val s by model.state.collectAsState()
    val c = Fam.colors
    Column(verticalArrangement = Arrangement.spacedBy(Fam.space(3))) {
        FamCard(title = "Who can read my records") {
            if (s.error.isNotEmpty() && s.form == null && s.reading == null) FamBanner(BannerKind.Error, s.error)
            for (line in CareWords.whoReads(s.mine, s::nameOf)) FamText(line)
            if (!s.loaded) FamSkeleton(lines = 2)
            for (g in s.mine) {
                FamText(s.nameOf(g.carer), weight = FontWeight.Bold)
                FamText("reads ${sections(g)}${CareWords.endWords(g)}", style = FamTextStyle.Hint, color = c.muted)
                if (g.canEnd) FamButton("End access", { model.end(g) }, kind = ButtonKind.Secondary, busy = s.busy == "e${g.id}", modifier = Modifier.semantics { contentDescription = "End access for ${s.nameOf(g.carer)}" })
                else FamText("A Group Admin named this person and can end it. You cannot end it yourself.", style = FamTextStyle.Hint, color = c.muted)
            }
            FamButton("Name a carer", model::startName)
        }
        if (s.others.isNotEmpty()) FamCard(title = "Carers I look after for others") {
            for (g in s.others) {
                FamText(s.nameOf(g.subject), weight = FontWeight.Bold)
                FamText("${s.nameOf(g.carer)} reads ${sections(g)}${CareWords.endWords(g)}", style = FamTextStyle.Hint, color = c.muted)
                if (g.canEnd) FamButton("End access", { model.end(g) }, kind = ButtonKind.Secondary, busy = s.busy == "e${g.id}", modifier = Modifier.semantics { contentDescription = "End access for ${s.nameOf(g.carer)}" })
            }
        }
        FamCard(title = "People I care for") {
            if (s.loaded && s.iCare.isEmpty()) FamText("No one has named you as a carer.", style = FamTextStyle.Hint, color = c.muted)
            for (g in s.iCare) {
                FamText(s.nameOf(g.subject), weight = FontWeight.Bold)
                FamText("you read ${sections(g)}${CareWords.endWords(g)}", style = FamTextStyle.Hint, color = c.muted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
                    FamButton("Read records", { model.read(g) }, busy = s.busy == "r${g.subject}", modifier = Modifier.semantics { contentDescription = "Read ${s.nameOf(g.subject)}'s records" })
                    FamButton("Stop caring", { model.end(g) }, kind = ButtonKind.Secondary, busy = s.busy == "e${g.id}", modifier = Modifier.semantics { contentDescription = "Stop caring for ${s.nameOf(g.subject)}" })
                }
            }
        }
        if (s.form != null) NameCarer(model, s)
        if (s.reading != null) CarerView(model, s)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NameCarer(model: CareModel, s: CareState) {
    val f = s.form ?: return
    val c = Fam.colors
    FamCard(title = "Name a carer") {
        if (s.error.isNotEmpty()) FamBanner(BannerKind.Error, s.error)
        FamText("A carer reads what you choose and never changes what was written. You can also let them record doses or add visit notes and illness episodes. You can end it at any time. A Group Admin can end it only for someone who cannot end it themselves.", style = FamTextStyle.Hint, color = c.muted)
        FamText("Whose records", weight = FontWeight.SemiBold)
        FamChoiceRow {
            FamChoice("Mine", f.forWho == s.me, { model.chooseSubject(s.me) })
            for (p in s.people.filter { it.id != s.me }) FamChoice(p.name, f.forWho == p.id, { model.chooseSubject(p.id) })
        }
        FamText("Carer", weight = FontWeight.SemiBold)
        FamChoiceRow { for (p in s.people.filter { it.id != f.forWho }) FamChoice(p.name, f.carer == p.id, { model.edit(f.copy(carer = p.id)) }) }
        FamText("What they can read", weight = FontWeight.SemiBold)
        for (sec in CareWords.allSections) FamCheckLine(sec in f.sections, { model.toggleSection(sec) }, "Read ${CareWords.label(sec)}", CareWords.label(sec).replaceFirstChar { it.uppercase() })
        FamButton("Choose everything", model::everything, kind = ButtonKind.Secondary)
        if ("medicines" in f.sections) FamCheckLine(f.logDoses, { model.edit(f.copy(logDoses = it)) }, "Let them record doses", "Let them record that a dose was given")
        FamText("Visit notes and illness episodes", weight = FontWeight.SemiBold)
        FamCheckLine(f.readEpisodes, model::setReadEpisodes, "Let them read visit notes and illness episodes")
        if (f.readEpisodes) FamCheckLine(f.addEpisodes, { model.edit(f.copy(addEpisodes = it)) }, "Let them add visit notes and illness episodes too")
        FamText("These are kept apart from the sections above. They are not put on the calendar.", style = FamTextStyle.Hint, color = c.muted)
        FamDateTimeField("Until, if it should end by itself", f.endsOn, { model.edit(f.copy(endsOn = it)) }, dateOnly = true)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
            FamButton("Save", model::name, busy = s.busy == "name", enabled = s.busy != "name" && f.carer.isNotEmpty() && f.sections.isNotEmpty())
            FamButton("Cancel", model::close, kind = ButtonKind.Secondary)
        }
    }
}

/** What a carer sees of a person's records: read only, with the doses and notes they were allowed to add. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CarerView(model: CareModel, s: CareState) {
    val r = s.reading ?: return
    val d = r.data
    val c = Fam.colors
    FamCard(title = "${r.who}'s records") {
        if (s.error.isNotEmpty()) FamBanner(BannerKind.Error, s.error)
        FamText("Read only. You see ${CareWords.sectionWords(d.sections.map { it.value })}. Each time you read these is written to the audit log.", style = FamTextStyle.Hint, color = c.muted)
        if (d.propertyEntries.isNotEmpty()) {
            FamText("Measurements, water and sleep", weight = FontWeight.SemiBold)
            for (e in d.propertyEntries) {
                FamText(HealthWords.headline(e), weight = FontWeight.Bold)
                FamText(HealthWords.whenText(e.at), style = FamTextStyle.Hint, color = c.muted)
            }
        }
        if (d.medicines.isNotEmpty()) {
            FamText("Medicines", weight = FontWeight.SemiBold)
            if (s.warning.isNotEmpty()) FamBanner(BannerKind.Info, "${s.warning} The dose is kept.")
            for (m in d.medicines) {
                FamText(m.name + if (m.dose.isNotEmpty()) ", ${m.dose}" else "", weight = FontWeight.Bold)
                if (m.note.isNotEmpty()) FamText(m.note)
                for (dose in (d.doses ?: emptyList()).filter { it.medicineId == m.id }.take(3)) {
                    FamText((if (dose.outcome.value == "taken") "Taken " else "Skipped ") + HealthWords.whenText(dose.at) + (dose.by?.let { ", recorded by ${s.nameOf(it)}" } ?: ""), style = FamTextStyle.Hint, color = c.muted)
                }
                if (d.canLog == true) FamButton("Record a dose", { model.startGive(m) }, kind = ButtonKind.Secondary, modifier = Modifier.semantics { contentDescription = "Record a dose of ${m.name}" })
            }
        }
        if (d.conditions.isNotEmpty()) {
            FamText("Allergies and conditions", weight = FontWeight.SemiBold)
            for (i in d.conditions) {
                FamText(i.name, weight = FontWeight.Bold)
                FamText(if (i.kind.value == "allergy") "Allergy" else "Condition", style = FamTextStyle.Hint, color = c.muted)
                if (i.detail.isNotEmpty()) FamText(i.detail)
            }
        }
        if (d.readEpisodes == true) {
            FamText("Visit notes", weight = FontWeight.SemiBold)
            if (d.canAddEpisodes == true) FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
                FamButton("Add a visit note", { model.startNote("visit") }, kind = ButtonKind.Secondary)
                FamButton("Add an illness episode", { model.startNote("episode") }, kind = ButtonKind.Secondary)
            }
            val visits = d.appointments ?: emptyList()
            if (visits.isEmpty()) FamText("No visit notes yet.", style = FamTextStyle.Hint, color = c.muted)
            for (a in visits) {
                FamText(a.title, weight = FontWeight.Bold)
                if (a.day.isNotEmpty()) FamText(a.day, style = FamTextStyle.Hint, color = c.muted)
                for (q in a.questions) FamText(q)
                if (a.notes.isNotEmpty()) FamText(a.notes)
                if (a.by != null) FamText("Added by ${s.nameOf(a.by!!)}", style = FamTextStyle.Hint, color = c.muted)
                if (a.by == s.me) FamButton("Take back", { model.takeBackVisit(a.id) }, kind = ButtonKind.Secondary, busy = s.busy == "back", modifier = Modifier.semantics { contentDescription = "Take back the visit note ${a.title}" })
            }
            FamText("Illness episodes", weight = FontWeight.SemiBold)
            val episodes = d.illnesses ?: emptyList()
            if (episodes.isEmpty()) FamText("No illness episodes yet.", style = FamTextStyle.Hint, color = c.muted)
            for (i in episodes) {
                FamText(i.title, weight = FontWeight.Bold)
                FamText("From ${i.started}" + if (i.ended.isNotEmpty()) " to ${i.ended}" else "", style = FamTextStyle.Hint, color = c.muted)
                for (l in i.log) FamText("${l.day}: ${l.text}")
                if (i.by != null) FamText("Added by ${s.nameOf(i.by!!)}", style = FamTextStyle.Hint, color = c.muted)
                if (i.by == s.me) FamButton("Take back", { model.takeBackIllness(i.id) }, kind = ButtonKind.Secondary, busy = s.busy == "back", modifier = Modifier.semantics { contentDescription = "Take back the illness episode ${i.title}" })
            }
        }
        if (d.propertyEntries.isEmpty() && d.medicines.isEmpty() && d.conditions.isEmpty() && d.readEpisodes != true) FamText("Nothing has been added to these sections yet.", style = FamTextStyle.Hint, color = c.muted)
        FamButton("Close", model::closeReading, kind = ButtonKind.Secondary)
    }
    if (s.giving != null) {
        FamCard(title = "Record a dose of ${s.giving!!.name}") {
            FamChoiceRow {
                FamChoice("It was given", !s.doseSkipped, { model.editDose(false, s.doseNote) })
                FamChoice("It was skipped", s.doseSkipped, { model.editDose(true, s.doseNote) })
            }
            FamField("Note, if any", s.doseNote, { model.editDose(s.doseSkipped, it) })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
                FamButton("Record it", model::giveDose, busy = s.busy == "dose", enabled = s.busy != "dose")
                FamButton("Cancel", model::cancelGive, kind = ButtonKind.Secondary)
            }
        }
    }
    if (s.noteKind.isNotEmpty()) {
        FamCard(title = if (s.noteKind == "visit") "Add a visit note" else "Add an illness episode") {
            FamField(if (s.noteKind == "visit") "What the visit is" else "What it is", s.noteTitle, { model.editNote(title = it) })
            FamDateTimeField(if (s.noteKind == "visit") "The day, if you know it" else "The day it began", s.noteDay, { model.editNote(day = it) }, dateOnly = true)
            FamField(if (s.noteKind == "visit") "Notes" else "A note", s.noteText, { model.editNote(text = it) })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
                FamButton("Save", model::addNote, busy = s.busy == "note", enabled = s.busy != "note" && s.noteTitle.isNotBlank() && (s.noteKind == "visit" || s.noteDay.isNotBlank()))
                FamButton("Cancel", model::cancelNote, kind = ButtonKind.Secondary)
            }
        }
    }
}
