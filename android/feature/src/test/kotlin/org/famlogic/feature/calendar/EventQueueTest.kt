package org.famlogic.feature.calendar

import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.famlogic.core.calendar.CalendarQueue
import org.famlogic.core.calendar.EVENT_CREATE
import org.famlogic.core.calendar.EVENT_EDIT
import org.famlogic.core.calendar.EventEditorModel
import org.famlogic.core.calendar.EventTarget
import org.famlogic.core.calendar.sendEventChange
import org.famlogic.core.session.ShellProblem
import org.famlogic.core.sync.MemoryOutboxStorage
import org.famlogic.core.sync.Outbox
import org.famlogic.feature.shell.FakeCalendar
import org.famlogic.feature.shell.calEvent
import org.famlogic.feature.shell.cedarCalendars
import org.famlogic.feature.shell.cedarOccurrences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Event saves made with no connection wait on the phone and are sent once (spec 04D). */
class EventQueueTest {
    private class Waiting(val outbox: Outbox, override var offline: Boolean) : CalendarQueue {
        override fun add(kind: String, groupId: String, eventId: String?, json: String, title: String) =
            outbox.enqueue(kind, groupId, mapOf("json" to json, "title" to title), eventId, null)
        override fun waitingTitles(groupId: String) = outbox.list().filter { it.command.state == "pending" }.map { it.command.payload["title"] as String }
    }

    private fun editor(b: FakeCalendar, q: Waiting, target: EventTarget) =
        EventEditorModel({ b }, CoroutineScope(Dispatchers.Unconfined), "g1", cedarCalendars, target.occurrence, target.day, ZoneId.of("UTC"), { LocalDate.of(2026, 12, 20).atTime(14, 0) }, queue = q)

    @Test fun `a new event saved with no connection waits and is created once when the connection returns`() = runBlocking {
        val b = FakeCalendar()
        val q = Waiting(Outbox(MemoryOutboxStorage()), offline = true)
        val e = editor(b, q, EventTarget(null, LocalDate.of(2026, 12, 24)))
        e.title("Carol singing"); e.calendar("cal-1")
        e.save()
        assertTrue(e.state.value.done); assertTrue(e.state.value.queued)
        assertEquals(0, b.created.size)
        assertEquals(listOf("Carol singing"), q.waitingTitles("g1"))
        val first = q.outbox.list().single().command
        assertEquals(EVENT_CREATE, first.kind)
        assertEquals(1, q.outbox.flush { sendEventChange(b, it) }.sent)
        assertEquals("Carol singing", b.created.single().title)
        // Sending the same saved request again keeps its own change id, so the server can answer with the first event.
        sendEventChange(b, first)
        assertEquals(b.created[0].changeId, b.created[1].changeId)
    }

    @Test fun `a save that loses the connection while sending is kept too`() = runBlocking {
        val b = FakeCalendar().apply { failWith = ShellProblem("Cannot reach the server. Check the connection and try again.", offline = true) }
        val q = Waiting(Outbox(MemoryOutboxStorage()), offline = false)
        val e = editor(b, q, EventTarget(null, LocalDate.of(2026, 12, 24)))
        e.title("Dentist"); e.calendar("cal-1")
        e.save()
        assertTrue(e.state.value.queued)
        assertEquals(listOf("Dentist"), q.waitingTitles("g1"))
        assertEquals("", e.state.value.error)
    }

    @Test fun `an edit made with no connection is kept, and one the server refuses stays for review with its reason`() = runBlocking {
        val b = FakeCalendar(event = calEvent(id = "e3", title = "Soccer practice", start = "2026-12-08T17:30:00", end = "2026-12-08T18:30:00"))
        val q = Waiting(Outbox(MemoryOutboxStorage()), offline = true)
        val e = editor(b, q, EventTarget(cedarOccurrences[2], LocalDate.of(2026, 12, 22)))
        e.title("Soccer practice, new field")
        e.save()
        assertEquals(EVENT_EDIT, q.outbox.list().single().command.kind)
        assertEquals(0, b.edits.size)
        b.failWith = ShellProblem("Someone changed this event first.", conflict = true)
        val res = q.outbox.flush { sendEventChange(b, it) }
        assertEquals(1, res.rejected)
        val row = q.outbox.list().single().command
        assertEquals("rejected", row.state)
        assertTrue(row.reason!!.contains("Someone changed this event first."))
    }
}
