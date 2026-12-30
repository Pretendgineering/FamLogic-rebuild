package org.famlogic.core.calendar

import org.famlogic.core.api.infrastructure.Serializer
import org.famlogic.core.api.models.CreateCalendarEventRequest
import org.famlogic.core.api.models.EditCalendarEventRequest
import org.famlogic.core.session.ShellProblem
import org.famlogic.core.sync.Command
import org.famlogic.core.sync.SendResult

const val EVENT_CREATE = "event.create"
const val EVENT_EDIT = "event.edit"

/** Where an event saved with no connection waits, and the titles still waiting. */
interface CalendarQueue {
    val offline: Boolean
    fun add(kind: String, groupId: String, eventId: String?, json: String, title: String): String
    fun waitingTitles(groupId: String): List<String>
}

/** The request is kept exactly as it will be sent, change id included, so a retry after a lost answer lands once. */
object EventChangeJson {
    private val create = Serializer.moshi.adapter(CreateCalendarEventRequest::class.java)
    private val edit = Serializer.moshi.adapter(EditCalendarEventRequest::class.java)
    fun create(r: CreateCalendarEventRequest): String = create.toJson(r)
    fun edit(r: EditCalendarEventRequest): String = edit.toJson(r)
    fun readCreate(json: String): CreateCalendarEventRequest? = runCatching { create.fromJson(json) }.getOrNull()
    fun readEdit(json: String): EditCalendarEventRequest? = runCatching { edit.fromJson(json) }.getOrNull()
}

private const val UNREADABLE = "This change could not be read on this device."

/**
 * Sends one event save that waited on the device. A lost connection keeps it. A refusal, including "someone changed this event
 * first" for an edit, returns the server's plain reason and stays in the list of changes to review, never lost.
 */
suspend fun sendEventChange(b: CalendarBackend, c: Command): SendResult {
    val json = c.payload["json"] as? String ?: return SendResult.Refused(UNREADABLE)
    return try {
        if (c.kind == EVENT_CREATE) {
            b.create(c.groupId, EventChangeJson.readCreate(json) ?: return SendResult.Refused(UNREADABLE))
        } else {
            val id = c.recordId ?: return SendResult.Refused(UNREADABLE)
            b.edit(c.groupId, id, EventChangeJson.readEdit(json) ?: return SendResult.Refused(UNREADABLE))
        }
        SendResult.Ok
    } catch (p: ShellProblem) {
        if (p.offline || p.signedOut) SendResult.Retry else SendResult.Refused(p.message ?: "The server did not accept this change.")
    }
}
