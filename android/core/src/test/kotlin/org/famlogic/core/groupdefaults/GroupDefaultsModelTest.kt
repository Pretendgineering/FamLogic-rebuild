package org.famlogic.core.groupdefaults

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.session.ShellProblem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val CLOCK = GroupDefault("display.clock_style", "Clock style", listOf("12", "24", "phone"), "12", null, false)

private class FakeDefaults(var failWith: ShellProblem? = null) : GroupDefaultsBackend {
    var current = CLOCK
    val log = mutableListOf<String>()
    override suspend fun list(groupId: String) = listOf(current)
    override suspend fun set(groupId: String, key: String, value: String?, isBoolean: Boolean): GroupDefault {
        failWith?.let { throw it }
        log += "$groupId $key $value"; current = current.copy(value = value); return current
    }
}

class GroupDefaultsModelTest {
    private fun model(b: GroupDefaultsBackend) = GroupDefaultsModel({ b }, CoroutineScope(Dispatchers.Unconfined))

    @Test fun opensWithTheSettingsAGroupAdminCanSet() {
        val m = model(FakeDefaults()); m.open("g1")
        assertTrue(m.state.value.loaded)
        assertEquals(listOf("display.clock_style"), m.state.value.settings.map { it.key })
        assertNull(m.state.value.settings.single().value)
    }

    @Test fun pickingSetsAndClearsTheGroupDefaultAndSaysSo() {
        val b = FakeDefaults(); val m = model(b); m.open("g1")
        m.pick("display.clock_style", "24")
        assertEquals("24", m.state.value.settings.single().value)
        assertEquals("Clock style: 24-hour.", m.state.value.saved)
        m.pick("display.clock_style", null)
        assertNull(m.state.value.settings.single().value)
        assertEquals("Clock style: no group default.", m.state.value.saved)
        assertEquals(listOf("g1 display.clock_style 24", "g1 display.clock_style null"), b.log)
    }

    @Test fun aRefusedChangeIsShownAndTheServersValueComesBack() {
        val b = FakeDefaults(); val m = model(b); m.open("g1")
        b.failWith = ShellProblem("Could not save the group default.")
        m.pick("display.clock_style", "24")
        assertEquals("Could not save the group default.", m.state.value.error)
        assertNull(m.state.value.settings.single().value)
    }

    @Test fun wordsNameTheChoices() {
        assertEquals("No group default (12-hour)", GroupDefaultWords.none("display.clock_style", "12"))
        assertEquals("Each person's device", GroupDefaultWords.choice("display.clock_style", "phone"))
        assertEquals("On", GroupDefaultWords.choice("some.flag", "true"))
    }
}
