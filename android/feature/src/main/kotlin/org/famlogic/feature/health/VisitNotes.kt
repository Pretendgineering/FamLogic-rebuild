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
import org.famlogic.core.api.models.HealthAppointment
import org.famlogic.core.health.VisitNotesModel
import org.famlogic.core.health.VisitState
import org.famlogic.core.ui.BannerKind
import org.famlogic.core.ui.ButtonKind
import org.famlogic.core.ui.Fam
import org.famlogic.core.ui.FamBanner
import org.famlogic.core.ui.FamButton
import org.famlogic.core.ui.FamCard
import org.famlogic.core.ui.FamDateTimeField
import org.famlogic.core.ui.FamField
import org.famlogic.core.ui.FamSkeleton
import org.famlogic.core.ui.FamText
import org.famlogic.core.ui.FamTextStyle

/** Notes to get ready for a visit: what it is, the day, the questions to ask. Private to the person and to any carer they let read them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VisitNotes(model: VisitNotesModel) {
    val s by model.state.collectAsState()
    val c = Fam.colors
    Column(verticalArrangement = Arrangement.spacedBy(Fam.space(3))) {
        FamCard(title = "Visit notes") {
            FamBanner(BannerKind.Info, "These notes are private to you, and to any carer you have let read them. They are not put on the calendar.")
            if (s.error.isNotEmpty() && s.form == null) FamBanner(BannerKind.Error, s.error)
            FamButton("Add a visit note", model::startAdd)
            if (!s.loaded) FamSkeleton(lines = 3)
            else if (s.items.isEmpty()) FamText("No visit notes yet.", style = FamTextStyle.Hint, color = c.muted)
            for (a in s.items) Visit(model, s, a)
        }
        if (s.form != null) VisitForm(model, s)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Visit(model: VisitNotesModel, s: VisitState, a: HealthAppointment) {
    val c = Fam.colors
    FamText(a.title, weight = FontWeight.Bold)
    FamText((if (a.day.isEmpty()) "No day yet" else a.day) + (if (a.done) ", done" else "") + (if (!a.followUp.isNullOrEmpty() && !a.done) ", reminder ${a.followUp}" else ""), style = FamTextStyle.Hint, color = c.muted)
    for (q in a.questions) FamText("- $q")
    if (a.notes.isNotEmpty()) FamText(a.notes)
    if (a.by != null) FamText("Added by a carer", style = FamTextStyle.Hint, color = c.muted)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
        // A carer's note can be taken back, not changed.
        if (a.by == null) {
            FamButton("Change", { model.startEdit(a) }, kind = ButtonKind.Secondary, modifier = Modifier.semantics { contentDescription = "Change ${a.title}" })
            FamButton(
                if (a.done) "Reopen" else "Mark done", { model.toggleDone(a) }, kind = ButtonKind.Secondary, busy = s.busy == "t${a.id}",
                modifier = Modifier.semantics { contentDescription = if (a.done) "Reopen ${a.title}" else "Mark ${a.title} done" },
            )
        }
        FamButton("Delete", { model.delete(a) }, kind = ButtonKind.Secondary, busy = s.busy == "d${a.id}", modifier = Modifier.semantics { contentDescription = "Delete ${a.title}" })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VisitForm(model: VisitNotesModel, s: VisitState) {
    val f = s.form ?: return
    FamCard(title = if (s.editing != null) "Change ${s.editing!!.title}" else "Add a visit note") {
        if (s.error.isNotEmpty()) FamBanner(BannerKind.Error, s.error)
        FamField("What the visit is", f.title, { model.edit(f.copy(title = it.take(100))) })
        FamDateTimeField("The day, if you know it", f.day, { model.edit(f.copy(day = it)) }, dateOnly = true)
        FamText("Questions to ask", weight = FontWeight.SemiBold)
        f.questions.forEachIndexed { i, q ->
            FamField("Question ${i + 1}", q, { v -> model.edit(f.copy(questions = f.questions.mapIndexed { k, old -> if (k == i) v.take(300) else old })) })
            FamButton("Remove", { model.removeQuestion(i) }, kind = ButtonKind.Secondary, modifier = Modifier.semantics { contentDescription = "Remove question ${i + 1}" })
        }
        FamButton("Add a question", model::addQuestion, kind = ButtonKind.Secondary)
        FamDateTimeField("Remind me on", f.followUp, { model.edit(f.copy(followUp = it)) }, dateOnly = true)
        FamText("The reminder says only that you set one. It never shows anything from this note.", style = FamTextStyle.Hint, color = Fam.colors.muted)
        FamField("Notes, such as what to bring", f.notes, { model.edit(f.copy(notes = it.take(2000))) })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
            FamButton("Save", model::save, busy = s.busy == "save", enabled = s.busy != "save" && f.title.isNotBlank())
            FamButton("Cancel", model::close, kind = ButtonKind.Secondary)
        }
    }
}
