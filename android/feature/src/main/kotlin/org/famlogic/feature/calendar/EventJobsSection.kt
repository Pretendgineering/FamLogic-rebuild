package org.famlogic.feature.calendar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import org.famlogic.core.calendar.EventJobsModel
import org.famlogic.core.calendar.JobWords
import org.famlogic.core.ui.BannerKind
import org.famlogic.core.ui.ButtonKind
import org.famlogic.core.ui.Fam
import org.famlogic.core.ui.FamBanner
import org.famlogic.core.ui.FamButton
import org.famlogic.core.ui.FamChoice
import org.famlogic.core.ui.FamField
import org.famlogic.core.ui.FamText
import org.famlogic.core.ui.FamTextStyle

/**
 * Jobs on an event: short things to do for it, each held by one invited person or open to be taken. The people who can
 * edit the event add and hand out jobs; an invitee takes an open one, gives back their own and ticks it off. Same
 * words and rules as the web's Jobs section; nobody is notified.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EventJobsSection(model: EventJobsModel) {
    val s by model.state.collectAsState()
    if (!model.shown) return
    FamText("Jobs", weight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
    if (s.error.isNotEmpty()) FamBanner(BannerKind.Error, s.error)
    if (model.needsDate) {
        FamText(JobWords.OPEN_A_DATE, color = Fam.colors.muted)
    } else {
        val list = model.list
        if (list.isEmpty()) FamText(JobWords.NONE, color = Fam.colors.muted)
        for (job in list) {
            val can = model.actions(job)
            FamText(job.title, weight = FontWeight.Medium)
            FamText(model.holder(job) + if (job.done) ", done" else "", style = FamTextStyle.Hint, color = Fam.colors.muted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
                if (can.take) FamButton("Take it", { model.take(job) }, kind = ButtonKind.Secondary, enabled = !s.busy, modifier = Modifier.semantics { contentDescription = "Take it, ${job.title}" })
                if (can.tick) FamButton(if (job.done) "Not done" else "Done", { model.toggleDone(job) }, kind = ButtonKind.Secondary, enabled = !s.busy, modifier = Modifier.semantics { contentDescription = "${if (job.done) "Not done" else "Done"}, ${job.title}" })
                if (can.giveBack) FamButton("Give back", { model.giveBack(job) }, kind = ButtonKind.Secondary, enabled = !s.busy, modifier = Modifier.semantics { contentDescription = "Give back, ${job.title}" })
                if (can.edit) FamButton("Remove", { model.remove(job) }, kind = ButtonKind.Secondary, enabled = !s.busy, modifier = Modifier.semantics { contentDescription = "Remove, ${job.title}" })
            }
        }
        if (model.canEdit) {
            var title by rememberSaveable { mutableStateOf("") }
            var holder by rememberSaveable { mutableStateOf("") }
            FamField("New job", title, { title = it.take(100) })
            FamText("Who has it", style = FamTextStyle.Hint, color = Fam.colors.muted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
                FamChoice(JobWords.OPEN_FOR_ANYONE, holder.isEmpty(), { holder = "" })
                for (id in s.invited) FamChoice(model.nameOf(id), holder == id, { holder = id })
            }
            FamButton("Add job", { model.add(title, holder.ifEmpty { null }); title = ""; holder = "" }, enabled = !s.busy && title.isNotBlank())
        }
        FamText(JobWords.NOTE, style = FamTextStyle.Hint, color = Fam.colors.muted)
    }
}
