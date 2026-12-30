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
