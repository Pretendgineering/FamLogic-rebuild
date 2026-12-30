package org.famlogic.core.health

import java.time.Instant
import java.time.ZoneOffset
import org.famlogic.core.api.models.HealthEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TrendsTest {
    private val now = Instant.parse("2026-12-24T12:00:00Z")
    private val utc = ZoneOffset.UTC

    private fun e(id: String, kind: HealthEntry.Kind, value: String = "", unit: String = "", metric: String? = null, at: String, startedAt: String? = null, nap: Boolean? = null) =
        HealthEntry(id = id, revision = 1, kind = kind, `value` = value, unit = unit, at = at, source = HealthEntry.Source.manual, metric = metric, startedAt = startedAt, nap = nap)

    @Test fun aLineNeedsTwoReadingsInOneUnitAndLeavesOtherUnitsOut() {
        val entries = listOf(
            e("1", HealthEntry.Kind.measure, "72.5", "kg", "weight", "2026-12-01T08:00:00Z"),
            e("2", HealthEntry.Kind.measure, "160", "lb", "weight", "2026-12-05T08:00:00Z"),
            e("3", HealthEntry.Kind.measure, "71,9", "lb", "weight", "2026-12-10T08:00:00Z"),
            e("4", HealthEntry.Kind.measure, "62", "kg", "height", "2026-12-10T08:00:00Z"),
        )
        assertEquals(listOf("weight"), Trends.measureOptions(entries).map { it.id })
        val c = Trends.measureChart(entries, "weight", utc)!!
        assertEquals("lb", c.unit)
        assertEquals(listOf("160", "71,9"), c.series[0].points.map { it.shown })
        assertEquals(71.9, c.series[0].points[1].v, 0.0)
    }

    @Test fun bloodPressureIsTwoLinesAndAWordIsNeverAFigure() {
        val entries = listOf(
            e("1", HealthEntry.Kind.measure, "120/80", "mmHg", "blood_pressure", "2026-12-01T08:00:00Z"),
            e("2", HealthEntry.Kind.measure, "125 / 85", "mmHg", "blood_pressure", "2026-12-02T08:00:00Z"),
            e("3", HealthEntry.Kind.measure, "high", "mmHg", "blood_pressure", "2026-12-03T08:00:00Z"),
        )
        val c = Trends.measureChart(entries, "blood_pressure", utc)!!
        assertEquals(listOf("Top number", "Bottom number"), c.series.map { it.name })
        assertEquals(listOf("120", "125"), c.series[0].points.map { it.shown })
        assertEquals(listOf("80", "85"), c.series[1].points.map { it.shown })
        assertNull(Trends.measureChart(entries.take(1), "blood_pressure", utc))
    }

    @Test fun waterAddsTheDayInTheNewestUnitAndSleepSkipsNaps() {
        val entries = listOf(
            e("w1", HealthEntry.Kind.water, "500", "ml", at = "2026-12-22T08:00:00Z"),
            e("w2", HealthEntry.Kind.water, "250", "ml", at = "2026-12-22T15:00:00Z"),
            e("w3", HealthEntry.Kind.water, "2", "cups", at = "2026-12-22T16:00:00Z"),
            e("w4", HealthEntry.Kind.water, "600", "ml", at = "2026-12-23T09:00:00Z"),
            e("s1", HealthEntry.Kind.sleep, at = "2026-12-23T06:30:00Z", startedAt = "2026-12-22T22:00:00Z", nap = false),
            e("s2", HealthEntry.Kind.sleep, at = "2026-12-23T14:30:00Z", startedAt = "2026-12-23T14:00:00Z", nap = true),
            e("s3", HealthEntry.Kind.sleep, at = "2026-12-24T06:00:00Z", startedAt = "2026-12-23T22:30:00Z", nap = false),
        )
        val water = Trends.waterChart(entries, now, utc)!!
        assertEquals("ml", water.unit)
        assertEquals(listOf("750", "600"), water.series[0].points.map { it.shown })
        val sleep = Trends.sleepChart(entries, now, utc)!!
        assertEquals(listOf("8 h 30 min", "7 h 30 min"), sleep.series[0].points.map { it.shown })
        assertEquals(listOf("water", "sleep"), Trends.options(entries, now, utc).map { it.id })
        assertNotNull(Trends.chart(entries, "water", now, utc))
    }

    @Test fun nothingToDrawWithTooFewPoints() {
        assertNull(Trends.waterChart(listOf(e("w1", HealthEntry.Kind.water, "500", "ml", at = "2026-12-22T08:00:00Z")), now, utc))
        assertEquals(emptyList<TrendOption>(), Trends.options(emptyList(), now, utc))
    }
}
