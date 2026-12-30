package org.famlogic.feature.progress

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.famlogic.core.api.models.Tracker
import org.famlogic.core.progress.MilestoneRow
import org.famlogic.core.progress.ProgressModel
import org.famlogic.core.progress.ProgressWords
import org.famlogic.core.progress.TrackerDraft
import org.famlogic.core.progress.TrackerWho
import org.famlogic.core.ui.BannerKind
import org.famlogic.core.ui.ButtonKind
import org.famlogic.core.ui.Fam
import org.famlogic.core.ui.FamBanner
import org.famlogic.core.ui.FamButton
import org.famlogic.core.ui.FamCheckLine
import org.famlogic.core.ui.FamChoice
import org.famlogic.core.ui.FamChoiceRow
import org.famlogic.core.ui.FamDateTimeField
import org.famlogic.core.ui.FamField
import org.famlogic.core.ui.FamText
import org.famlogic.core.ui.FamTextStyle

/** The Progress Tracker, inside the Tools card as on the web: a number over time, with a target, milestones, and who can see it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProgressPanel(model: ProgressModel, me: String) {
    val s by model.state.collectAsState()
    val c = Fam.colors
    if (s.error.isNotEmpty()) FamBanner(BannerKind.Error, s.error)
    val d = s.draft
    val adding = s.adding
    when {
        d != null -> TrackerForm(model, d, s.names, s.follows, me, s.busy == "save")
        adding != null -> {
            FamText("Add to ${adding.name}", style = FamTextStyle.Card, modifier = Modifier.semantics { heading() })
            FamField(if (adding.kind == Tracker.Kind.count) "How much" else "Reading", s.value, model::type, keyboardType = KeyboardType.Decimal)
            FamField("A note, if you like", s.note, model::typeNote)
            FamChoiceRow {
                FamButton("Add", { model.add() }, enabled = s.value.isNotBlank() && s.busy != "entry", busy = s.busy == "entry")
                FamButton("Cancel", { model.cancel() }, kind = ButtonKind.Secondary)
            }
        }
        else -> {
            FamButton("New tracker", { model.startNew() }, kind = ButtonKind.Secondary)
            if (s.loaded && s.list.isEmpty()) FamText(ProgressWords.EMPTY, color = c.muted)
            for (t in s.list) TrackerRow(model, t, s.names, me, s.busy)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrackerRow(model: ProgressModel, t: Tracker, names: Map<String, String>, me: String, busy: String) {
    val c = Fam.colors
    val name = { id: String -> names[id] ?: "Someone" }
    FamText(t.name, weight = FontWeight.Bold)
    FamText(ProgressWords.whoSees(t, name, me), style = FamTextStyle.Hint, color = c.muted)
    FamText(ProgressWords.standing(t) + if (t.reached) ", goal reached" else "")
    if (t.fraction != null) {
        val pct = ProgressWords.percent(t)
        Box(
            Modifier.fillMaxWidth().height(10.dp).background(c.accentSoft, RoundedCornerShape(5.dp))
                .semantics { contentDescription = "${t.name} progress"; progressBarRangeInfo = ProgressBarRangeInfo(pct.coerceIn(0, 100).toFloat(), 0f..100f) },
        ) { Box(Modifier.fillMaxHeight().fillMaxWidth(pct.coerceIn(0, 100) / 100f).background(c.accent, RoundedCornerShape(5.dp))) }
    }
    val points = ProgressWords.series(t)
    if (points.size > 1) {
        val line = c.accent
        Canvas(Modifier.fillMaxWidth().height(48.dp).semantics { contentDescription = "${t.name} over time" }) {
            val lo = points.min(); val hi = points.max(); val span = if (hi - lo == 0.0) 1.0 else hi - lo
            val path = Path()
            points.forEachIndexed { i, v ->
                val x = size.width * i / (points.size - 1)
                val y = (size.height - 4f) - ((v - lo) / span * (size.height - 8f)).toFloat() + 2f
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, line, style = Stroke(width = 2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
        }
    }
    for (m in t.milestones.orEmpty()) FamText(ProgressWords.milestone(m.label, m.at, m.reached, t.unit), style = FamTextStyle.Hint, color = if (m.reached) c.text else c.muted)
    for ((who, total) in ProgressWords.breakdown(t, name)) FamText("$who: $total" + if (t.unit.isNotEmpty()) " ${t.unit}" else "", style = FamTextStyle.Hint, color = c.muted)
    ProgressWords.streak(t.streak).takeIf { it.isNotEmpty() }?.let { FamText(it, style = FamTextStyle.Hint, color = c.muted) }
    FamChoiceRow {
        if (t.canAdd) FamButton("Add to ${t.name}", { model.startAdding(t) })
        if (t.canEdit) {
            FamButton("Change ${t.name}", { model.startEdit(t) }, kind = ButtonKind.Secondary)
            FamButton("Archive ${t.name}", { model.archive(t) }, kind = ButtonKind.Secondary, busy = busy == "a" + t.id)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrackerForm(model: ProgressModel, d: TrackerDraft, names: Map<String, String>, follows: List<org.famlogic.core.progress.FollowChoice>, me: String, saving: Boolean) {
    val c = Fam.colors
    val e = d.existing
    FamText(if (e != null) "Change ${e.name}" else "New tracker", style = FamTextStyle.Card, modifier = Modifier.semantics { heading() })
    FamField("Name", d.name, { v -> model.edit { it.copy(name = v) } })
    FamField("Unit, such as minutes or books", d.unit, { v -> model.edit { it.copy(unit = v) } })
    FamText("What it is", weight = FontWeight.SemiBold)
    FamChoiceRow {
        FamChoice("A count that adds up", d.kind == Tracker.Kind.count, { model.edit { it.copy(kind = Tracker.Kind.count) } })
        FamChoice("A level, such as a score", d.kind == Tracker.Kind.level, { model.edit { it.copy(kind = Tracker.Kind.level) } })
    }
    if (d.kind == Tracker.Kind.level) {
        FamText("Which way is better", weight = FontWeight.SemiBold)
        FamChoiceRow {
            FamChoice("Higher", d.direction == Tracker.Direction.up, { model.edit { it.copy(direction = Tracker.Direction.up) } })
            FamChoice("Lower", d.direction == Tracker.Direction.down, { model.edit { it.copy(direction = Tracker.Direction.down) } })
        }
    }
    FamField("Target, if there is one", d.target, { v -> model.edit { it.copy(target = v) } }, keyboardType = KeyboardType.Decimal)
    FamDateTimeField("By when, if there is a date", d.deadline, { v -> model.edit { it.copy(deadline = v) } }, dateOnly = true)
    if (e == null) {
        FamText("Who can see it", weight = FontWeight.SemiBold)
        FamChoiceRow {
            FamChoice("Only me", d.who == TrackerWho.Me, { model.edit { it.copy(who = TrackerWho.Me) } })
            FamChoice("The people I choose", d.who == TrackerWho.Chosen, { model.edit { it.copy(who = TrackerWho.Chosen) } })
            FamChoice("The whole group", d.who == TrackerWho.Group, { model.edit { it.copy(who = TrackerWho.Group) } })
        }
    }
    if (d.showPeople) {
        FamText("The people it is shared with", weight = FontWeight.SemiBold)
        for ((id, who) in names.filterKeys { it != me }) {
            FamText(who)
            FamChoiceRow {
                FamChoice("Not shared", id !in d.picked, { model.edit { x -> x.copy(picked = x.picked - id) } })
                FamChoice("Can see it", d.picked[id] == false, { model.edit { x -> x.copy(picked = x.picked + (id to false)) } })
                FamChoice("Can see it and add to it", d.picked[id] == true, { model.edit { x -> x.copy(picked = x.picked + (id to true)) } })
            }
        }
        FamText(ProgressWords.SHARED_NOTE, style = FamTextStyle.Hint, color = c.muted)
    }
    if (d.isGroup) {
        FamText("Who can add to it", weight = FontWeight.SemiBold)
        FamChoiceRow {
            FamChoice("Only people who can change it", d.contribute == Tracker.Contribute.editors, { model.edit { it.copy(contribute = Tracker.Contribute.editors) } })
            FamChoice("Every member who can see it", d.contribute == Tracker.Contribute.members, { model.edit { it.copy(contribute = Tracker.Contribute.members) } })
        }
    }
    if (d.kind == Tracker.Kind.count && (follows.isNotEmpty() || d.follows.isNotEmpty())) {
        FamText("Adds itself when you finish", weight = FontWeight.SemiBold)
        FamChoiceRow {
            FamChoice("Nothing, I add to it myself", d.follows.isEmpty(), { model.edit { it.copy(follows = "") } })
            for (f in follows) FamChoice(f.label, d.follows == f.value, { model.edit { it.copy(follows = f.value) } })
            if (d.follows.isNotEmpty() && follows.none { it.value == d.follows }) FamChoice(if (d.follows.startsWith("chore:")) "The chore it follows now" else "The routine it follows now", true, {})
        }
        FamText(ProgressWords.FOLLOW_NOTE, style = FamTextStyle.Hint, color = c.muted)
    }
    if (d.kind == Tracker.Kind.count) {
        FamCheckLine(d.breakdown, { v -> model.edit { it.copy(breakdown = v) } }, label = "Show what each person has added")
        FamText(ProgressWords.BREAKDOWN_NOTE, style = FamTextStyle.Hint, color = c.muted)
    }
    FamText("Milestones along the way", weight = FontWeight.SemiBold)
    for ((i, m) in d.marks.withIndex()) {
        FamField("Name", m.label, { v -> model.edit { x -> x.copy(marks = x.marks.mapIndexed { j, r -> if (j == i) r.copy(label = v.take(60)) else r }) } })
        FamField("At", m.at, { v -> model.edit { x -> x.copy(marks = x.marks.mapIndexed { j, r -> if (j == i) r.copy(at = v) else r }) } }, keyboardType = KeyboardType.Decimal)
        FamButton("Remove milestone", { model.edit { x -> x.copy(marks = x.marks.filterIndexed { j, _ -> j != i }) } }, kind = ButtonKind.Secondary)
    }
    if (d.marks.size < 10) FamButton("Add a milestone", { model.edit { it.copy(marks = it.marks + MilestoneRow()) } }, kind = ButtonKind.Secondary)
    FamChoiceRow {
        FamButton("Save", { model.save() }, enabled = d.valid && !saving, busy = saving)
        FamButton("Cancel", { model.cancel() }, kind = ButtonKind.Secondary)
    }
}
