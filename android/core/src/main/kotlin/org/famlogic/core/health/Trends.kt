package org.famlogic.core.health

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.famlogic.core.api.models.HealthEntry
import org.famlogic.core.api.models.HealthGoal

/** One point on a chart: a place on the time line, a height, the figure as typed, and when in words. */
data class TrendPoint(val t: Long, val v: Double, val shown: String, val whenText: String)
data class TrendSeries(val name: String, val points: List<TrendPoint>)

/** What the Trends tab draws. [bars] is for a day's water or a night's sleep, otherwise a line for each series. */
data class TrendChart(val title: String, val unit: String, val bars: Boolean, val series: List<TrendSeries>, val days: Int = 0)

data class TrendOption(val id: String, val label: String)

/**
 * Everything on the Trends tab is worked out from the entries as typed. A figure is read as a number only to place it;
 * the words beside it are the person's own and nothing is converted between units. The same rules as the web screen.
 */
object Trends {
    private val number = Regex("""^\s*-?\d+([.,]\d+)?\s*$""")
    private val pressure = Regex("""^\s*(\d+(?:[.,]\d+)?)\s*/\s*(\d+(?:[.,]\d+)?)\s*$""")

    private fun num(s: String): Double? = if (number.matches(s)) s.trim().replace(',', '.').toDouble() else null
    private fun instant(s: String?): Instant? = s?.let { runCatching { Instant.parse(it) }.getOrNull() }
    private fun dayWords(day: LocalDate) = day.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault()))
    private fun clean(v: Double): String = java.math.BigDecimal(v).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

    private fun ofMetric(entries: List<HealthEntry>, metric: String) =
        entries.filter { it.kind == HealthEntry.Kind.measure && it.metric == metric && instant(it.at) != null }.sortedBy { instant(it.at) }

    /** The unit of the newest entry: the one the chart is drawn in. Entries in another unit are left out. */
    private fun newestUnit(list: List<HealthEntry>) = list.lastOrNull()?.unit.orEmpty()

    /** Measurements that can be drawn as a line: at least two readings in one unit. */
    fun measureOptions(entries: List<HealthEntry>): List<TrendOption> =
        entries.filter { it.kind == HealthEntry.Kind.measure && !it.metric.isNullOrEmpty() }.map { it.metric!! }.distinct()
            .filter { m ->
                val list = ofMetric(entries, m)
                val unit = newestUnit(list)
                list.count { it.unit == unit && (if (m == "blood_pressure") "/" in it.value else num(it.value) != null) } >= 2
            }
            .map { TrendOption(it, HealthWords.metricLabel(it)) }

    fun measureChart(entries: List<HealthEntry>, metric: String, zone: ZoneId = ZoneId.systemDefault()): TrendChart? {
        val list = ofMetric(entries, metric)
        val unit = newestUnit(list)
        val mine = list.filter { it.unit == unit }
        if (metric == "blood_pressure") {
            val top = mutableListOf<TrendPoint>()
            val bottom = mutableListOf<TrendPoint>()
            for (e in mine) {
                val m = pressure.matchEntire(e.value) ?: continue
                val at = instant(e.at)!!
                val w = dayWords(at.atZone(zone).toLocalDate())
                top += TrendPoint(at.toEpochMilli(), m.groupValues[1].replace(',', '.').toDouble(), m.groupValues[1], w)
                bottom += TrendPoint(at.toEpochMilli(), m.groupValues[2].replace(',', '.').toDouble(), m.groupValues[2], w)
            }
            if (top.size < 2) return null
            return TrendChart("Blood pressure", unit, false, listOf(TrendSeries("Top number", top), TrendSeries("Bottom number", bottom)))
        }
        val pts = mine.mapNotNull { e ->
            val v = num(e.value) ?: return@mapNotNull null
            val at = instant(e.at)!!
            TrendPoint(at.toEpochMilli(), v, e.value.trim(), dayWords(at.atZone(zone).toLocalDate()))
        }
        if (pts.size < 2) return null
        val label = HealthWords.metricLabel(metric)
        return TrendChart(label, unit, false, listOf(TrendSeries(label, pts)))
    }

    private fun lastDays(days: Int, today: LocalDate) = List(days) { today.minusDays((days - 1 - it).toLong()) }
    private fun millis(day: LocalDate, zone: ZoneId) = day.atStartOfDay(zone).toInstant().toEpochMilli()

    /** Water by day, adding what was typed in the unit of the newest entry. */
    fun waterChart(entries: List<HealthEntry>, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault(), days: Int = 14): TrendChart? {
        val list = entries.filter { it.kind == HealthEntry.Kind.water && instant(it.at) != null }.sortedBy { instant(it.at) }
        val unit = newestUnit(list)
        val sums = mutableMapOf<LocalDate, Double>()
        for (e in list) {
            val v = num(e.value) ?: continue
            if (e.unit != unit) continue
            val d = instant(e.at)!!.atZone(zone).toLocalDate()
            sums[d] = (sums[d] ?: 0.0) + v
        }
        val pts = lastDays(days, now.atZone(zone).toLocalDate()).filter { it in sums }.map { TrendPoint(millis(it, zone), sums[it]!!, clean(sums[it]!!), dayWords(it)) }
        if (pts.size < 2) return null
        return TrendChart("Water a day", unit, true, listOf(TrendSeries("Water", pts)), days)
    }

    /** Night sleep by the day it ended; naps are left out. */
    fun sleepChart(entries: List<HealthEntry>, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault(), days: Int = 14): TrendChart? {
        val sums = mutableMapOf<LocalDate, Long>()
        for (e in entries) {
            if (e.kind != HealthEntry.Kind.sleep || e.nap == true) continue
            val ended = instant(e.at) ?: continue
            val began = instant(e.startedAt) ?: continue
            val mins = (ended.toEpochMilli() - began.toEpochMilli()) / 60000
            if (mins <= 0) continue
            val d = ended.atZone(zone).toLocalDate()
            sums[d] = (sums[d] ?: 0L) + mins
        }
        val pts = lastDays(days, now.atZone(zone).toLocalDate()).filter { it in sums }.map { TrendPoint(millis(it, zone), sums[it]!! / 60.0, HealthWords.minutesWords(sums[it]!!), dayWords(it)) }
        if (pts.size < 2) return null
        return TrendChart("Sleep a night", "hours", true, listOf(TrendSeries("Sleep", pts)), days)
    }

    /** The choices for the "Show" picker, in the same order as the web screen. */
    fun options(entries: List<HealthEntry>, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): List<TrendOption> =
        measureOptions(entries) +
            (if (waterChart(entries, now, zone) != null) listOf(TrendOption("water", "Water a day")) else emptyList()) +
            (if (sleepChart(entries, now, zone) != null) listOf(TrendOption("sleep", "Sleep a night")) else emptyList())

    fun chart(entries: List<HealthEntry>, id: String, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): TrendChart? = when (id) {
        "water" -> waterChart(entries, now, zone)
        "sleep" -> sleepChart(entries, now, zone)
        else -> measureChart(entries, id, zone)
    }

    /** How a point is said aloud and in the table: series name when there are several, the figure as typed, the unit, and when. */
    fun say(c: TrendChart, s: TrendSeries, p: TrendPoint): String =
        (if (c.series.size > 1) "${s.name}, " else "") + p.shown + (if (c.unit.isNotEmpty() && c.unit != "hours" && !p.shown.contains(c.unit)) " ${c.unit}" else "") + ", ${p.whenText}"

    /** How many of the days in a bar chart reached the goal. A goal in another unit than the chart is not compared. */
    fun goalDays(chart: TrendChart, goal: HealthGoal): Pair<Int, Int>? {
        val target = num(goal.target) ?: return null
        if (!chart.bars || chart.days <= 0 || goal.unit != chart.unit) return null
        return chart.series[0].points.count { it.v >= target } to chart.days
    }

    /** "Your goal: 2000 ml a day. Reached on 5 of the last 14 days." The same words as the web screen. */
    fun goalLine(chart: TrendChart, goal: HealthGoal): String {
        val what = if (goal.kind == HealthGoal.Kind.sleep) "a night" else "a day"
        val d = goalDays(chart, goal)
        return "Your goal: ${goal.target} ${goal.unit} $what." + (if (d != null) " Reached on ${d.first} of the last ${d.second} days." else "")
    }
}
