package org.famlogic.core.clock

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.session.ShellProblem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeClock(var stored: ClockStyle = ClockStyle.Twelve, var failWith: ShellProblem? = null) : ClockBackend {
    val log = mutableListOf<String>()
    override suspend fun style(groupId: String) = stored
    override suspend fun setStyle(groupId: String, style: ClockStyle) {
        failWith?.let { throw it }
        log += "$groupId ${style.id}"; stored = style
    }
}

class ClockModelTest {
    private fun model(b: ClockBackend) = ClockModel({ b }, CoroutineScope(Dispatchers.Unconfined))

    @Test fun anythingUnknownIsTheTwelveHourDefault() {
        assertEquals(ClockStyle.Twelve, ClockStyle.from(null))
        assertEquals(ClockStyle.Twelve, ClockStyle.from("13"))
        assertEquals(ClockStyle.TwentyFour, ClockStyle.from("24"))
        assertEquals(ClockStyle.Phone, ClockStyle.from("phone"))
    }

    @Test fun aTilesOwnChoiceWinsAndPhoneFollowsTheDevice() {
        assertTrue(ClockFormat.hour24(ClockStyle.Twelve, true, false))
        assertFalse(ClockFormat.hour24(ClockStyle.TwentyFour, false, true))
        assertTrue(ClockFormat.hour24(ClockStyle.TwentyFour, null, false))
        assertFalse(ClockFormat.hour24(ClockStyle.Twelve, null, true))
        assertTrue(ClockFormat.hour24(ClockStyle.Phone, null, true))
        assertFalse(ClockFormat.hour24(ClockStyle.Phone, null, false))
    }

    @Test fun opensWithTheSavedChoiceAndChoosingKeepsItOnTheServer() {
        val b = FakeClock(ClockStyle.Phone)
        val m = model(b)
        m.open("g1")
        assertEquals(ClockStyle.Phone, m.state.value.style)
        m.choose(ClockStyle.TwentyFour)
        assertEquals(ClockStyle.TwentyFour, m.state.value.style)
        assertEquals(listOf("g1 24"), b.log)
    }

    @Test fun aRefusedChoiceComesBackWithTheReason() {
        val b = FakeClock(failWith = ShellProblem("Could not save the clock choice."))
        val m = model(b)
        m.open("g1")
        m.choose(ClockStyle.TwentyFour)
        assertEquals(ClockStyle.Twelve, m.state.value.style)
        assertEquals("Could not save the clock choice.", m.state.value.error)
    }
}

class ClockFormatTest {
    private val nine = java.time.LocalTime.of(21, 5)
    @org.junit.After fun back() = ClockFormat.use(ClockStyle.Twelve, false)

    @Test fun twelveHourIsTheStandardAndEveryTimeFollowsTheChoice() {
        ClockFormat.use(ClockStyle.Twelve, true)
        assertEquals("9:05 PM", ClockFormat.formatter(locale = java.util.Locale.ENGLISH).format(nine))
        ClockFormat.use(ClockStyle.TwentyFour, false)
        assertEquals("21:05", ClockFormat.formatter().format(nine))
        assertEquals("Wed 23 Dec, 21:05", ClockFormat.formatter("EEE d MMM, ", java.util.Locale.ENGLISH).format(java.time.LocalDateTime.of(2026, 12, 23, 21, 5)))
        ClockFormat.use(ClockStyle.Phone, true)
        assertEquals("21:05", ClockFormat.formatter().format(nine))
        ClockFormat.use(ClockStyle.Phone, false)
        assertEquals("9:05 PM", ClockFormat.formatter(locale = java.util.Locale.ENGLISH).format(nine))
    }

    @Test fun chatTimesFollowTheChoiceToo() {
        val at = "2026-12-23T21:05:00Z"
        ClockFormat.use(ClockStyle.TwentyFour, false)
        assertEquals("21:05", org.famlogic.core.chat.ChatWords.timeOfDay(at, java.time.ZoneOffset.UTC))
        ClockFormat.use(ClockStyle.Twelve, false)
        assertEquals("9:05 PM", org.famlogic.core.chat.ChatWords.timeOfDay(at, java.time.ZoneOffset.UTC, java.util.Locale.ENGLISH))
    }
}
