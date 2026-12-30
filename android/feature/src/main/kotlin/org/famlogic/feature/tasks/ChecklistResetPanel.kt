package org.famlogic.feature.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import org.famlogic.core.tasks.ChecklistResetModel
import org.famlogic.core.tasks.ResetFreq
import org.famlogic.core.tasks.ResetRules
import org.famlogic.core.tasks.TaskTime
import org.famlogic.core.ui.BannerKind
import org.famlogic.core.ui.ButtonKind
import org.famlogic.core.ui.Fam
import org.famlogic.core.ui.FamBanner
import org.famlogic.core.ui.FamButton
import org.famlogic.core.ui.FamCheckLine
import org.famlogic.core.ui.FamChoice
import org.famlogic.core.ui.FamField
import org.famlogic.core.ui.FamSkeleton
import org.famlogic.core.ui.FamText
import org.famlogic.core.ui.FamTextStyle

/** A checklist that starts a fresh round by itself: when, which kinds of day, and the finished rounds. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChecklistResetPanel(model: ChecklistResetModel) {
    val s by model.state.collectAsState()
    val task = s.task ?: return
    val c = Fam.colors
    Column(verticalArrangement = Arrangement.spacedBy(Fam.space(3))) {
        FamText("Starts again: ${task.title}", style = FamTextStyle.Title, modifier = Modifier.semantics { heading() })
        if (s.error.isNotEmpty()) FamBanner(BannerKind.Error, s.error)
        if (s.note.isNotEmpty()) FamBanner(BannerKind.Info, s.note)
        if (!s.loaded) { FamSkeleton(lines = 3); return@Column }
        val cur = s.current
        if (cur != null) {
            FamText(
                "Starts again ${ResetRules.describe(ResetRules.planFrom(cur.rule, cur.start))}. This is round ${cur.round}, begun ${TaskTime.show(cur.roundStarted.toString())}." +
                    ((cur.carried ?: 0).takeIf { it > 0 }?.let { n -> " $n ${if (n == 1) "step was" else "steps were"} left from last time." } ?: ""),
                style = FamTextStyle.Hint, color = c.muted,
            )
        } else FamText(ResetRules.ABOUT, style = FamTextStyle.Hint, color = c.muted)
        FamText("How often", weight = FontWeight.SemiBold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
            for (f in ResetFreq.entries) FamChoice(f.label, s.plan.freq == f, { model.freq(f) })
        }
        if (s.plan.freq == ResetFreq.Weekly) {
            FamText("On", weight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
                for ((id, label) in ResetRules.weekdays) FamChoice(label, s.plan.day == id, { model.day(id) })
            }
        }
        if (s.plan.freq == ResetFreq.Monthly) FamField("On day of the month (1 to 28)", s.plan.monthDay.toString(), model::monthDay, keyboardType = KeyboardType.Number)
        FamField("At (24-hour time, for example 07:00)", s.plan.time, model::time)
        FamCheckLine(s.carry, model::carry, "Say how many steps were left over", "Say how many steps were left over from the last round")
        if (s.kinds.isNotEmpty()) {
            FamText("Only on these kinds of day (none ticked means every day)", weight = FontWeight.SemiBold)
            for ((id, name) in s.kinds) FamCheckLine(id in s.only, { model.onlyOn(id) }, "Only on $name", name)
            FamText("Not on these kinds of day", weight = FontWeight.SemiBold)
            for ((id, name) in s.kinds) FamCheckLine(id in s.except, { model.exceptOn(id) }, "Not on $name", name)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
            FamButton("Save", model::save, busy = s.busy, enabled = !s.busy)
            FamButton("Start a fresh round now", model::startNow, kind = ButtonKind.Secondary, enabled = !s.busy)
            if (cur != null) FamButton("Stop starting again", model::stop, kind = ButtonKind.Secondary, enabled = !s.busy)
        }
        FamText("Finished rounds", style = FamTextStyle.Card, modifier = Modifier.semantics { heading() })
        if (s.rounds.isEmpty()) FamText("None yet.", color = c.muted)
        for (r in s.rounds) FamText(ResetRules.round(r) { TaskTime.show(it) })
        FamButton("Close", model::close, kind = ButtonKind.Secondary)
    }
}
