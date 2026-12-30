package org.famlogic.core.routines

import org.famlogic.core.session.ShellProblem
import org.famlogic.core.sync.Command
import org.famlogic.core.sync.SendResult

/** Where a routine step marked done waits when there is no connection, and which ones still wait ("runId:position"). */
interface RoutineQueue {
    val offline: Boolean
    fun add(groupId: String, runId: String, position: Int): String
    fun waiting(groupId: String): Set<String>
}

const val ROUTINE_STEP = "routine.step"

/** The key a waiting step is known by. */
fun stepKey(runId: String, position: Int) = "$runId:$position"

/**
 * Sends one routine step that waited on the device. Completing a step the server already has as done changes nothing, so a
 * retry is safe. A lost connection keeps it; a refusal (access taken away, the routine ended) returns the server's plain reason.
 */
suspend fun sendRoutineStep(b: RoutinesBackend, c: Command): SendResult {
    val run = c.recordId ?: return SendResult.Refused("This change could not be read on this device.")
    val position = (c.payload["position"] as? Number)?.toInt() ?: return SendResult.Refused("This change could not be read on this device.")
    return try {
        b.step(c.groupId, run, position, true)
        SendResult.Ok
    } catch (p: ShellProblem) {
        when {
            p.offline || p.signedOut -> SendResult.Retry
            else -> SendResult.Refused(p.message ?: "The server did not accept this change.")
        }
    }
}
