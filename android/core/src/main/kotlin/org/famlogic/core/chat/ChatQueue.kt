package org.famlogic.core.chat

import org.famlogic.core.session.ShellProblem
import org.famlogic.core.sync.Command
import org.famlogic.core.sync.SendResult

const val CHAT_SEND = "chat.send"

/** Where a typed message waits when there is no connection, and the texts still waiting in one conversation. */
interface ChatQueue {
    val offline: Boolean
    fun add(groupId: String, conversationId: String, text: String, changeId: String): String
    fun waiting(groupId: String, conversationId: String): List<String>
}

/**
 * Sends one message that waited on the device, with the change id made when it was typed, so a repeat after a lost answer posts
 * nothing more. A lost connection keeps it, and so does "still being made" (the server's 409). Any other refusal returns the server's
 * plain reason and stays in the changes to review.
 */
suspend fun sendChatMessage(b: ChatBackend, c: Command): SendResult {
    val conversation = c.recordId
    val text = c.payload["text"] as? String
    val changeId = c.payload["changeId"] as? String
    if (conversation == null || text == null || changeId == null) return SendResult.Refused("This message could not be read on this device.")
    return try {
        b.send(c.groupId, conversation, text, changeId)
        SendResult.Ok
    } catch (p: ShellProblem) {
        if (p.offline || p.signedOut || p.conflict) SendResult.Retry else SendResult.Refused(p.message ?: "The server did not accept this message.")
    }
}
