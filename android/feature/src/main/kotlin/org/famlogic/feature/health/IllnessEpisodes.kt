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
import org.famlogic.core.api.models.HealthIllness
import org.famlogic.core.health.IllnessModel
import org.famlogic.core.health.IllnessState
import org.famlogic.core.ui.BannerKind
import org.famlogic.core.ui.ButtonKind
import org.famlogic.core.ui.Fam
import org.famlogic.core.ui.FamBanner
import org.famlogic.core.ui.FamButton
import org.famlogic.core.ui.FamCard
import org.famlogic.core.ui.FamDateTimeField
import org.famlogic.core.ui.FamChoice
import org.famlogic.core.ui.FamField
import org.famlogic.core.ui.FamSkeleton
import org.famlogic.core.ui.FamText
import org.famlogic.core.ui.FamTextStyle

/** Illness episodes: what it was, when it began and ended, and short dated notes, in the person's own words. Private to them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IllnessEpisodes(model: IllnessModel) {
    val s by model.state.collectAsState()
    val c = Fam.colors
    Column(verticalArrangement = Arrangement.spacedBy(Fam.space(3))) {
        FamCard(title = "Illness") {
            FamBanner(BannerKind.Info, "Illness episodes are private to you, and to any carer you have let read them. Nothing is sent anywhere.")
            if (s.error.isNotEmpty() && s.form == null) FamBanner(BannerKind.Error, s.error)
            FamButton("Add an episode", model::startAdd)
            if (!s.loaded) FamSkeleton(lines = 3)
            else if (s.items.isEmpty()) FamText("No illness episodes yet.", style = FamTextStyle.Hint, color = c.muted)
            for (i in s.items) Episode(model, s, i)
        }
        if (s.form != null) EpisodeForm(model, s)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Episode(model: IllnessModel, s: IllnessState, i: HealthIllness) {
    val c = Fam.colors
    FamText(i.title, weight = FontWeight.Bold)
    FamText(i.started + if (i.ended.isEmpty()) ", still going" else " to ${i.ended}", style = FamTextStyle.Hint, color = c.muted)
    for (l in i.log) FamText("${l.day}: ${l.text}")
    for (l in i.linked.orEmpty()) FamText("${l.day}: ${l.text}", style = FamTextStyle.Hint, color = c.muted)
    if (i.by != null) FamText("Added by a carer", style = FamTextStyle.Hint, color = c.muted)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
        if (i.by == null) FamButton("Change", { model.startEdit(i) }, kind = ButtonKind.Secondary, modifier = Modifier.semantics { contentDescription = "Change ${i.title}" })
        FamButton("Delete", { model.delete(i) }, kind = ButtonKind.Secondary, busy = s.busy == "d${i.id}", modifier = Modifier.semantics { contentDescription = "Delete ${i.title}" })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EpisodeForm(model: IllnessModel, s: IllnessState) {
    val f = s.form ?: return
    FamCard(title = if (s.editing != null) "Change ${s.editing!!.title}" else "Add an episode") {
        if (s.error.isNotEmpty()) FamBanner(BannerKind.Error, s.error)
        FamField("What it was", f.title, { model.edit(f.copy(title = it.take(100))) })
        FamDateTimeField("The day it began", f.started, { model.edit(f.copy(started = it)) }, dateOnly = true)
        FamDateTimeField("The day it ended, if it has", f.ended, { model.edit(f.copy(ended = it)) }, dateOnly = true)
        FamText("Notes", weight = FontWeight.SemiBold)
        f.log.forEachIndexed { k, l ->
            FamDateTimeField("Note ${k + 1} day", l.day, { v -> model.changeNote(k, l.copy(day = v)) }, dateOnly = true)
            FamField("Note ${k + 1}", l.text, { v -> model.changeNote(k, l.copy(text = v.take(500))) })
            FamButton("Remove", { model.removeNote(k) }, kind = ButtonKind.Secondary, modifier = Modifier.semantics { contentDescription = "Remove note ${k + 1}" })
        }
        FamButton("Add a note", model::addNote, kind = ButtonKind.Secondary)
        if (s.options.isNotEmpty()) {
            FamText("Tie readings and doses to this episode", weight = FontWeight.SemiBold)
            for (o in s.options) FamChoice("${o.day}: ${o.text}", o.id in f.links, { model.toggleLink(o.id) })
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
            FamButton("Save", model::save, busy = s.busy == "save", enabled = s.busy != "save" && f.title.isNotBlank() && f.started.isNotBlank())
            FamButton("Cancel", model::close, kind = ButtonKind.Secondary)
        }
    }
}
