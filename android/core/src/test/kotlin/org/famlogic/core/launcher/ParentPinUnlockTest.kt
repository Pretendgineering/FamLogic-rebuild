package org.famlogic.core.launcher

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.famlogic.core.session.ShellProblem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A parent PIN typed on a child's device opens its settings for a short while, and a wrong one opens nothing. */
class ParentPinUnlockTest {
    private class Backend(val pin: String = "2580", var set: Boolean = true) : LauncherBackend {
        val tried = mutableListOf<String>()
        override suspend fun devices(groupId: String) = emptyList<DeviceInfo>()
        override suspend fun ask(groupId: String, deviceId: String, kind: String, app: String, label: String, minutes: Int) {}
        override suspend fun evaluate(groupId: String, deviceId: String, apps: List<String>, usage: Map<String, Int>): Snapshot = throw UnsupportedOperationException()
        override suspend fun parentPinSet(groupId: String) = set
        override suspend fun checkParentPin(groupId: String, pin: String) {
            tried += pin
            if (pin != this.pin) throw ShellProblem("that did not work")
        }
    }

    private fun model(b: Backend, ms: Long = 60_000) =
        LauncherModel({ b }, MemoryLauncherStore(), CoroutineScope(Dispatchers.Unconfined), unlockMillis = ms)

    @Test fun `a right PIN unlocks and a wrong one says so and opens nothing`() {
        val b = Backend(); val m = model(b)
        m.unlock("g1", "9999")
        assertFalse(m.state.value.unlocked)
        assertEquals("that did not work", m.state.value.unlockError)
        m.unlock("g1", " 2580 ")
        assertTrue(m.state.value.unlocked)
        assertEquals("", m.state.value.unlockError)
        assertEquals(listOf("9999", "2580"), b.tried)
    }

    @Test fun `a blank PIN is not sent`() {
        val b = Backend(); val m = model(b)
        m.unlock("g1", "  ")
        assertTrue(b.tried.isEmpty())
        assertEquals("Type the parent PIN.", m.state.value.unlockError)
    }

    @Test fun `the unlock closes again by itself and can be closed at once`() = runBlocking {
        val b = Backend(); val m = model(b, ms = 50)
        m.unlock("g1", "2580")
        assertTrue(m.state.value.unlocked)
        delay(300)
        assertFalse("it shut itself", m.state.value.unlocked)
        m.unlock("g1", "2580")
        m.lock()
        assertFalse(m.state.value.unlocked)
    }

    @Test fun `whether the group has a parent PIN is asked for`() {
        val m = model(Backend(set = false)); m.loadParentPin("g1")
        assertEquals(false, m.state.value.parentPinSet)
    }
}
