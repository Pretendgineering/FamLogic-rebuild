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
import org.famlogic.core.api.models.HealthCondition
import org.famlogic.core.health.ConditionState
import org.famlogic.core.health.ConditionsModel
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

/** Allergies and conditions a person keeps for themselves. Private: not on the emergency card, a Care Card or a profile. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConditionsTab(model: ConditionsModel) {
    val s by model.state.collectAsState()
    val c = Fam.colors
    Column(verticalArrangement = Arrangement.spacedBy(Fam.space(3))) {
        FamCard(title = "Allergies and conditions") {
            FamBanner(BannerKind.Info, "These notes are private to you. They do not appear on the emergency card, on a Care Card or on a profile, so nobody who looks there will see them. Change what those show in Safety and Profiles.")
            if (s.error.isNotEmpty() && s.form == null) FamBanner(BannerKind.Error, s.error)
            FamButton("Add an allergy or condition", model::startAdd)
            if (!s.loaded) FamSkeleton(lines = 3)
            else if (s.items.isEmpty()) FamText("No allergies or conditions yet.", style = FamTextStyle.Hint, color = c.muted)
            for (i in s.items) Condition(model, s, i)
        }
        if (s.form != null) ConditionForm(model, s)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Condition(model: ConditionsModel, s: ConditionState, i: HealthCondition) {
    val c = Fam.colors
    FamText(i.name, weight = FontWeight.Bold)
    FamText((if (i.kind == HealthCondition.Kind.allergy) "Allergy" else "Condition") + if (i.endedOn.isNotEmpty()) ", no longer applies" else "", style = FamTextStyle.Hint, color = c.muted)
    if (i.detail.isNotEmpty()) FamText(i.detail)
    if (i.since.isNotEmpty()) FamText("Since ${i.since}", style = FamTextStyle.Hint, color = c.muted)
    if (i.endedOn.isNotEmpty()) FamText("Ended ${i.endedOn}", style = FamTextStyle.Hint, color = c.muted)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
        FamButton("Change", { model.startEdit(i) }, kind = ButtonKind.Secondary, modifier = Modifier.semantics { contentDescription = "Change ${i.name}" })
        FamButton("Delete", { model.delete(i) }, kind = ButtonKind.Secondary, busy = s.busy == "d${i.id}", modifier = Modifier.semantics { contentDescription = "Delete ${i.name}" })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConditionForm(model: ConditionsModel, s: ConditionState) {
    val f = s.form ?: return
    FamCard(title = if (s.editing != null) "Change ${s.editing!!.name}" else "Add an allergy or condition") {
        if (s.error.isNotEmpty()) FamBanner(BannerKind.Error, s.error)
        if (s.editing == null) {
            FamText("What it is", weight = FontWeight.SemiBold)
            FamChoiceRow {
                FamChoice("An allergy", f.allergy, { model.edit(f.copy(allergy = true)) })
                FamChoice("A condition", !f.allergy, { model.edit(f.copy(allergy = false)) })
            }
        }
        FamField("Name", f.name, { model.edit(f.copy(name = it.take(80))) })
        FamField("Details, if you like", f.detail, { model.edit(f.copy(detail = it.take(500))) })
        FamDateTimeField("Since, if you know", f.since, { model.edit(f.copy(since = it)) }, dateOnly = true)
        FamDateTimeField("Ended, if it no longer applies", f.endedOn, { model.edit(f.copy(endedOn = it)) }, dateOnly = true)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
            FamButton("Save", model::save, busy = s.busy == "save", enabled = s.busy != "save" && f.name.isNotBlank())
            FamButton("Cancel", model::close, kind = ButtonKind.Secondary)
        }
    }
}
