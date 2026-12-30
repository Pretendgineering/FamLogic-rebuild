package org.famlogic.core.wake

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import org.famlogic.core.api.models.WakeDay
import org.famlogic.core.api.models.WakeSchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SunriseTest {
    private val zone = "Europe/London"
    private fun schedule(nearly: Int = 6 * 60 + 30, wake: Int = 7 * 60) = WakeSchedule(
        id = "w1", subjectId = "m1", label = "Mira", icon = "star", color = "#3366aa", homeZone = zone,
        days = (0..6).associate { it.toString() to WakeDay(nearly = nearly, wake = wake, bedtime = 19 * 60 + 30) }, canEdit = false,
    )
    private fun at(h: Int, m: Int, s: Int = 0): Instant = LocalDateTime.of(2027, 1, 11, h, m, s).atZone(ZoneId.of(zone)).toInstant()

    @Test fun leavesTheScreenAloneOutsideTheRamp() {
        assertNull(Sunrise.level(schedule(), at(6, 29)))
        assertNull(Sunrise.level(schedule(), at(7, 0)))
        assertNull(Sunrise.level(schedule(), at(12, 0)))
    }

    @Test fun startsDimEndsBrightAndOnlyRises() {
        val s = schedule()
        val first = Sunrise.level(s, at(6, 30))!!
        assertEquals(Sunrise.START, first, 0.001f)
        var last = first
        for (m in 31..59) {
            val v = Sunrise.level(s, at(6, m))!!
            assertTrue("$m $v $last", v >= last)
            last = v
        }
        assertTrue(Sunrise.level(s, at(6, 59, 59))!! > 0.99f)
    }

    @Test fun halfwayIsAboutHalf() {
        assertEquals(0.515f, Sunrise.level(schedule(), at(6, 45))!!, 0.01f)
    }

    @Test fun noRampWhenTheTimesAreOutOfOrderOrMissing() {
        assertNull(Sunrise.level(schedule(nearly = 7 * 60, wake = 7 * 60), at(7, 0)))
        assertNull(Sunrise.level(schedule().copy(days = emptyMap()), at(6, 45)))
    }

    @Test fun followsTheSchedulesOwnZone() {
        // 06:45 in London is 01:45 in New York, so a schedule in New York is nowhere near its ramp.
        val ny = schedule().copy(homeZone = "America/New_York")
        assertNull(Sunrise.level(ny, at(6, 45)))
    }
}
