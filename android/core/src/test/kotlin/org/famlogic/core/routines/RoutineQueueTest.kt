package org.famlogic.core.routines

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.famlogic.core.api.models.RoutineRun
import org.famlogic.core.api.models.RoutineRunStep
import org.famlogic.core.session.ShellProblem
import org.famlogic.core.sync.MemoryCursors
import org.famlogic.core.sync.MemoryOutboxStorage
import org.famlogic.core.sync.Outbox
import org.famlogic.core.sync.SyncModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private fun step(pos: Int, text: String, done: Boolean) = RoutineRunStep(
    position = pos, text = text, durationKind = RoutineRunStep.DurationKind.suggested, durationSecs = 120, extraSecs = 0, carried = false, missedBefore = false,
    picture = null, doneAt = if (done) "2026-12-22T07:10:00Z" else null,
)

private fun run(done: Set<Int> = emptySet()) = RoutineRun(
    "run1", "rt1", "m-g1", RoutineRun.Source.scheduled, "Morning", "2026-12-22T07:00:00Z", false,
    listOf(step(0, "Brush teeth", 0 in done), step(1, "Get dressed", 1 in done)),
)

/** A server that can be unreachable; completing a step it already has as done changes nothing. */
private class FlakyRoutines(var online: Boolean = false, var refuse: ShellProblem? = null) : RoutinesBackend by NoRoutinesBackend {
    val done = mutableSetOf<Int>()
    var calls = 0
    override suspend fun book(groupId: String, membershipId: String): RoutineBook {
        if (!online) throw ShellProblem("Cannot reach the server. Check the connection and try again.", offline = true)
        return RoutineBook(listOf(run(done)), emptyList(), emptyList(), false)
    }
    override suspend fun members(groupId: String) = mapOf("m-g1" to "Mira Cedar")
    override suspend fun step(groupId: String, runId: String, position: Int, done: Boolean): RoutineRun {
        calls++
        if (!online) throw ShellProblem("Cannot reach the server. Check the connection and try again.", offline = true)
        refuse?.let { throw it }
        if (done) this.done += position else this.done -= position
        return run(this.done)
    }
}

class RoutineQueueTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    private class Rig(val model: RoutinesModel, val sync: SyncModel, val outbox: Outbox)

    /** The screen is opened while connected, then the phone loses the connection (when [deviceOnline] is false). */
    private fun rig(server: FlakyRoutines, deviceOnline: Boolean = true): Rig {
        val outbox = Outbox(MemoryOutboxStorage())
        lateinit var sync: SyncModel
        sync = SyncModel({ null }, outbox, MemoryCursors(), scope, sender = { c -> sendRoutineStep(server, c) })
        server.online = true
        val queue = object : RoutineQueue {
            override val offline get() = sync.state.value.offline
            override fun add(groupId: String, runId: String, position: Int) = sync.queue(ROUTINE_STEP, groupId, mapOf("position" to position), runId, null)
            override fun waiting(groupId: String) = sync.waiting(groupId).filter { it.kind == ROUTINE_STEP }.mapNotNull { c -> c.recordId?.let { r -> (c.payload["position"] as? Number)?.toInt()?.let { p -> stepKey(r, p) } } }.toSet()
        }
        val model = RoutinesModel({ server }, scope, queue = queue).also { it.open("g1", "m-g1") }
        server.online = false
        sync.setDeviceOnline(deviceOnline)
        return Rig(model, sync, outbox)
    }

    @Test fun `a step ticked with no connection waits, is shown as waiting, and is sent once when the connection returns`() = runBlocking {
        val server = FlakyRoutines()
        val r = rig(server, deviceOnline = false)
        r.model.tick(run(), 1, true)
        assertEquals(setOf("run1:1"), r.model.state.value.waiting)
        assertEquals("", r.model.state.value.error)
        assertEquals(0, server.calls)
        assertEquals(1, r.outbox.pendingCount())
        server.online = true
        assertEquals(1, r.outbox.flush { sendRoutineStep(server, it) }.sent)
        assertEquals(setOf(1), server.done)
        assertEquals(0, r.outbox.pendingCount())
        // Sending the same step again (a retry after a lost answer) changes nothing.
        sendRoutineStep(server, org.famlogic.core.sync.Command("r2", ROUTINE_STEP, "g1", "run1", null, mapOf("position" to 1.0), "2026-12-22T07:11:00Z"))
        assertEquals(setOf(1), server.done)
    }

    @Test fun `a connection lost while sending also keeps the step`() = runBlocking {
        val server = FlakyRoutines()
        val r = rig(server, deviceOnline = true)
        r.model.tick(run(), 0, true)
        assertEquals(setOf("run1:0"), r.model.state.value.waiting)
        assertEquals(1, server.calls)
        assertEquals(1, r.outbox.pendingCount())
    }

    @Test fun `taking a step back needs a connection and says so`() = runBlocking {
        val server = FlakyRoutines()
        val r = rig(server, deviceOnline = false)
        r.model.tick(run(setOf(0)), 0, false)
        assertEquals(emptySet<String>(), r.model.state.value.waiting)
        assertEquals(0, r.outbox.pendingCount())
    }

    @Test fun `a step the server refuses stays for review with its reason, never lost`() = runBlocking {
        val server = FlakyRoutines(online = true, refuse = ShellProblem("You can no longer do this routine."))
        val outbox = Outbox(MemoryOutboxStorage())
        outbox.enqueue(ROUTINE_STEP, "g1", mapOf("position" to 1), "run1", null)
        val res = outbox.flush { sendRoutineStep(server, it) }
        assertEquals(1, res.rejected)
        val row = outbox.list().single()
        assertEquals("rejected", row.command.state)
        assertTrue(row.command.reason!!.contains("You can no longer do this routine."))
    }
}
