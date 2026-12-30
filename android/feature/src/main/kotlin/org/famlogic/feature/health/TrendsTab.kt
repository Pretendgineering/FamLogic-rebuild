package org.famlogic.feature.health

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.famlogic.core.api.models.HealthGoal
import org.famlogic.core.health.HealthModel
import org.famlogic.core.health.HealthWords
import org.famlogic.core.health.TrendChart
import org.famlogic.core.health.Trends
import org.famlogic.core.ui.BannerKind
import org.famlogic.core.ui.ButtonKind
import org.famlogic.core.ui.Fam
import org.famlogic.core.ui.FamBanner
import org.famlogic.core.ui.FamButton
import org.famlogic.core.ui.FamField
import org.famlogic.core.ui.FamCard
import org.famlogic.core.ui.FamChoice
import org.famlogic.core.ui.FamChoiceRow
import org.famlogic.core.ui.FamSkeleton
import org.famlogic.core.ui.FamText
import org.famlogic.core.ui.FamTextStyle

/** Trends over time from a person's own entries: a line for each measurement, bars for water by day and sleep by night. Only they see them. */
@Composable
fun TrendsTab(model: HealthModel) {
    val s by model.state.collectAsState()
    val c = Fam.colors
    var pick by rememberSaveable { mutableStateOf("") }
    val options = remember(s.entries) { Trends.options(s.entries) }
    val current = if (options.any { it.id == pick }) pick else options.firstOrNull()?.id.orEmpty()
    val chart = remember(s.entries, current) { if (current.isEmpty()) null else Trends.chart(s.entries, current) }
    FamCard(title = "Trends") {
        FamText("Only you can see these. They are drawn from exactly what you typed: nothing is converted, and a chart uses the unit of your newest entry.", style = FamTextStyle.Hint, color = c.muted)
        if (!s.loaded) FamSkeleton(lines = 3)
        else if (chart == null) FamText("Add a few measurements, water or sleep entries and a trend appears here.", style = FamTextStyle.Hint, color = c.muted)
        else {
            FamText("Show", weight = FontWeight.SemiBold)
            FamChoiceRow { for (o in options) FamChoice(o.label, current == o.id, { pick = o.id }) }
            TrendPicture(chart)
            if (current == "water") FamText("A day's total adds what you typed that day. Entries in another unit are left out. The last 14 days.", style = FamTextStyle.Hint, color = c.muted)
            if (current == "sleep") FamText("By the day the sleep ended. Naps are left out. The last 14 days.", style = FamTextStyle.Hint, color = c.muted)
            if (current == "water" || current == "sleep") GoalBlock(model, s.goals, chart, current == "sleep", s.goalError)
        }
    }
}

/** One chart with the same figures written out beneath it, so nothing depends on seeing the drawing. */
@Composable
internal fun TrendPicture(chart: TrendChart) {
    val c = Fam.colors
    val line = c.line
    val first = c.accent
    val second = c.secondary
    val muted = c.muted
    FamText(chart.title + if (chart.unit.isNotEmpty()) ", in ${chart.unit}" else "", weight = FontWeight.SemiBold)
    val all = chart.series.flatMap { it.points }
    Canvas(
        Modifier.fillMaxWidth().height(160.dp).semantics { contentDescription = "${chart.title}. ${chart.series[0].points.size} points. The same figures are listed below." },
    ) {
        val pad = 12.dp.toPx()
        val w = size.width - 2 * pad
        val h = size.height - 2 * pad
        val t0 = all.minOf { it.t }
        val t1 = all.maxOf { it.t }
        val lo = if (chart.bars) 0.0 else all.minOf { it.v }
        val hi = all.maxOf { it.v }
        val margin = if (chart.bars) 0.0 else if (hi == lo) 1.0 else (hi - lo) * 0.12
        val yMin = lo - margin
        val yMax = hi + if (chart.bars) hi * 0.08 else margin
        fun x(t: Long) = pad + if (t1 == t0) w / 2f else ((t - t0).toFloat() / (t1 - t0).toFloat()) * w
        fun y(v: Double) = pad + (1f - ((v - yMin) / (if (yMax == yMin) 1.0 else yMax - yMin)).toFloat()) * h
        drawLine(line, Offset(pad, y(hi)), Offset(pad + w, y(hi)), strokeWidth = 1.dp.toPx())
        drawLine(line, Offset(pad, y(lo)), Offset(pad + w, y(lo)), strokeWidth = 1.dp.toPx())
        if (chart.bars) {
            val slot = w / maxOf(chart.days, 2)
            for (p in chart.series[0].points) {
                val top = y(p.v)
                drawRoundRect(first, Offset(x(p.t) - slot * 0.3f, top), Size(slot * 0.6f, maxOf(y(0.0) - top, 1f)), CornerRadius(3.dp.toPx()))
            }
        } else {
            chart.series.forEachIndexed { i, s ->
                val color = if (i == 0) first else second
                val path = Path()
                s.points.forEachIndexed { k, p -> if (k == 0) path.moveTo(x(p.t), y(p.v)) else path.lineTo(x(p.t), y(p.v)) }
                drawPath(path, color, style = Stroke(width = 2.dp.toPx()))
                for (p in s.points) drawCircle(color, 4.dp.toPx(), Offset(x(p.t), y(p.v)))
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(Fam.space(1))) {
        for (s in chart.series) {
            if (chart.series.size > 1) FamText(s.name, weight = FontWeight.SemiBold, style = FamTextStyle.Hint, color = muted)
            for (p in s.points.asReversed()) FamText(Trends.say(chart, s, p), style = FamTextStyle.Hint)
        }
    }
}

/** A private goal for water or sleep, with how many of the last 14 days reached it. Same words as web/src/health/Trends.svelte. */
@Composable
private fun GoalBlock(model: HealthModel, goals: List<HealthGoal>, chart: TrendChart, sleep: Boolean, error: String) {
    val kind = if (sleep) HealthGoal.Kind.sleep else HealthGoal.Kind.water
    val goal = goals.firstOrNull { it.kind == kind }
    var target by remember(goal?.target, kind) { mutableStateOf(goal?.target.orEmpty()) }
    var unit by remember(goal?.unit, kind) { mutableStateOf(goal?.unit ?: chart.unit) }
    if (goal != null) FamText(Trends.goalLine(chart, goal))
    FamField(if (sleep) "Goal in hours a night" else "Goal a day", target, { v -> target = v.filter { it.isDigit() || it == '.' }.take(8) })
    if (!sleep) {
        FamText("Unit", weight = FontWeight.SemiBold)
        FamChoiceRow { for (u in HealthWords.waterUnits) FamChoice(u, unit == u, { unit = u }) }
    }
    FamChoiceRow {
        FamButton("Save goal", { model.saveGoal(kind, target, if (sleep) "" else unit) }, kind = ButtonKind.Secondary, enabled = target.isNotBlank())
        if (goal != null) FamButton("Clear goal", { model.clearGoal(kind) }, kind = ButtonKind.Secondary)
    }
    if (error.isNotEmpty()) FamBanner(BannerKind.Error, error)
}
