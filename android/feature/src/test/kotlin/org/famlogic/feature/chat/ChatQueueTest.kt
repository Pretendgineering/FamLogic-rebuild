package org.famlogic.feature.chat

import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.famlogic.core.chat.CHAT_SEND
import org.famlogic.core.chat.ChatModel
import org.famlogic.core.chat.ChatQueue
import org.famlogic.core.chat.sendChatMessage
import org.famlogic.core.session.ShellProblem
import org.famlogic.core.sync.MemoryOutboxStorage
import org.famlogic.core.sync.Outbox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Typed messages made with no connection wait on the phone and are posted once (spec 04D). */
class ChatQueueTest {
    private class Waiting(val outbox: Outbox, override var offline: Boolean) : ChatQueue {
        override fun add(groupId: String, conversationId: String, text: String, changeId: String) =
            outbox.enqueue(CHAT_SEND, groupId, mapOf("text" to text, "changeId" to changeId), conversationId, null)
        override fun waiting(groupId: String, conversationId: String) =
            outbox.list().filter { it.command.state == "pending" && it.command.recordId == conversationId }.map { it.command.payload["text"] as String }
    }

    private fun open(b: FakeChat, q: Waiting): ChatModel {
        val m = ChatModel({ b }, CoroutineScope(Dispatchers.Unconfined), clock = { Instant.parse("2026-12-23T10:10:00Z") }, zone = java.time.ZoneOffset.UTC, queue = q)
        m.open("g1", "m1", true, false)
        m.openConversation("c1")
        return m
    }

    @Test fun `a message typed with no connection waits, is shown as waiting, and posts once with its own change id`() = runBlocking {
        val b = FakeChat()
        val q = Waiting(Outbox(MemoryOutboxStorage()), offline = true)
        val m = open(b, q)
        m.editText("Running late"); m.send()
        assertEquals(listOf("Running late"), m.state.value.waiting)
        assertEquals("", m.state.value.text)
        assertEquals("", m.state.value.error)
        assertTrue(b.log.none { it.startsWith("send") })
        val kept = q.outbox.list().single().command
        assertEquals(1, q.outbox.flush { sendChatMessage(b, it) }.sent)
        assertEquals(listOf("send c1 Running late"), b.log.filter { it.startsWith("send") })
        // A repeat after a lost answer carries the same id, so the server posts nothing more.
        sendChatMessage(b, kept)
        assertEquals(2, b.ids.size)
        assertEquals(b.ids[0], b.ids[1])
        assertTrue(b.ids[0].isNotEmpty())
    }

    @Test fun `a connection lost while sending also keeps the message, and the box is cleared`() = runBlocking {
        val b = FakeChat().apply { sendFails = ShellProblem("Cannot reach the server. Check the connection and try again.", offline = true) }
        val q = Waiting(Outbox(MemoryOutboxStorage()), offline = false)
        val m = open(b, q)
        m.editText("On my way"); m.send()
        assertEquals(listOf("On my way"), m.state.value.waiting)
        assertEquals("", m.state.value.text)
        assertEquals("", m.state.value.error)
    }

    @Test fun `still being made is tried again, and a refusal stays for review with its reason`() = runBlocking {
        val b = FakeChat()
        val outbox = Outbox(MemoryOutboxStorage())
        outbox.enqueue(CHAT_SEND, "g1", mapOf("text" to "Hi", "changeId" to "x1"), "c1", null)
        b.sendFails = ShellProblem("Still being sent.", conflict = true)
        assertEquals(0, outbox.flush { sendChatMessage(b, it) }.rejected)
        assertEquals("pending", outbox.list().single().command.state)
        b.sendFails = ShellProblem("You can no longer write in this conversation.")
        assertEquals(1, outbox.flush { sendChatMessage(b, it) }.rejected)
        val row = outbox.list().single().command
        assertEquals("rejected", row.state)
        assertTrue(row.reason!!.contains("no longer write"))
    }

    @Test fun `pictures and voice still need a connection`() = runBlocking {
        val b = FakeChat()
        val q = Waiting(Outbox(MemoryOutboxStorage()), offline = true)
        val m = open(b, q)
        m.addFiles(listOf(org.famlogic.core.chat.PickedFile("a.png", "image/png", byteArrayOf(1))))
        m.editText("Look"); m.send()
        assertEquals(emptyList<String>(), m.state.value.waiting)
        assertEquals(0, q.outbox.pendingCount())
    }
}
