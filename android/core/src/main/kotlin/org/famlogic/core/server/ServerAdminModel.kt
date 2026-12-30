package org.famlogic.core.server

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Call
import org.famlogic.core.api.apis.IdentityApi
import org.famlogic.core.api.apis.OperationsApi
import org.famlogic.core.api.apis.ServerApi
import org.famlogic.core.api.infrastructure.ClientException
import org.famlogic.core.api.models.AuditEntry
import org.famlogic.core.api.models.AuditLog
import org.famlogic.core.api.models.ElevateRequest
import org.famlogic.core.api.models.ServerStatus
import org.famlogic.core.session.ApiProblem
import org.famlogic.core.session.Hardened
import org.famlogic.core.session.ShellProblem

/** What a Server Admin sees of this server. Every call needs Server Admin Mode, which asks for the password again each time it is opened. */
interface ServerAdminBackend {
    suspend fun unlock(password: String, groupId: String)
    suspend fun status(): ServerStatus
    suspend fun checkNewestBackup(): ServerStatus
    suspend fun releaseOutbound(): ServerStatus
    suspend fun audit(): AuditLog
    /** Ends Server Admin Mode early. Best effort: it also ends by itself. */
    suspend fun lock()
}

object NoServerAdminBackend : ServerAdminBackend {
    override suspend fun unlock(password: String, groupId: String) = error("no server")
    override suspend fun status(): ServerStatus = error("no server")
    override suspend fun checkNewestBackup(): ServerStatus = error("no server")
    override suspend fun releaseOutbound(): ServerStatus = error("no server")
    override suspend fun audit(): AuditLog = error("no server")
    override suspend fun lock() {}
}

class ApiServerAdminBackend(baseUrl: String, client: Call.Factory = Hardened.client) : ServerAdminBackend {
    private val identity = IdentityApi(baseUrl, client)
    private val ops = OperationsApi(baseUrl, client)
    private val server = ServerApi(baseUrl, client)
    override suspend fun unlock(password: String, groupId: String) { guarded { identity.elevateSession(ElevateRequest(password, groupId)) } }
    override suspend fun status() = guarded { ops.serverStatus() }
    override suspend fun checkNewestBackup() = guarded { ops.checkNewestBackup() }
    override suspend fun releaseOutbound() = guarded { ops.releaseOutbound() }
    override suspend fun audit() = guarded { server.serverAuditLog() }
    override suspend fun lock() { runCatching { identity.endElevation() } }

    private suspend fun <T> guarded(block: suspend () -> T): T = try {
        block()
    } catch (e: java.io.IOException) {
        throw ShellProblem("Cannot reach the server. Check the connection and try again.", offline = true)
    } catch (e: ClientException) {
        throw if (e.statusCode == 401) ShellProblem("You were signed out. Sign in again.", signedOut = true) else ShellProblem(ApiProblem.message(e), conflict = e.statusCode == 409)
    }
}

/** The same words as web/src/server/words.ts and format.ts. */
object ServerWords {
    private val labels = mapOf(
        "elevation.started" to "Turned on Server Admin Mode", "elevation.ended" to "Turned off Server Admin Mode", "elevation.expired" to "Server Admin Mode ran out",
        "elevation.refused" to "Server Admin Mode was refused", "private.opened" to "Opened a private record", "server.read" to "Looked at a server screen",
        "server.change" to "Changed a server setting", "member.admin.set" to "Changed who is a Group Admin", "member.removed" to "Removed a member",
        "member.preset.set" to "Changed a member's role", "member.overrides.reset" to "Reset a member's own permission changes", "preset.created" to "Made a new role",
        "preset.changed" to "Changed a role", "signin.totp.begun" to "Began setting up an authenticator app", "signin.totp.on" to "Turned on an authenticator app",
        "signin.totp.off" to "Turned off an authenticator app", "signin.pairing-code.created" to "Made a pairing code", "signin.pairing-code.revoked" to "Cancelled a pairing code",
        "signin.others-signed-out" to "Signed out every other device", "invitation.revoked" to "Cancelled an invitation", "key.app-password.created" to "Made an app password",
        "key.app-password.revoked" to "Cancelled an app password", "key.agent.created" to "Made a key for a tool", "key.agent.suspended" to "Paused a tool's key",
        "key.agent.resumed" to "Resumed a tool's key", "key.agent.revoked" to "Cancelled a tool's key", "key.webhook.created" to "Added a webhook", "key.webhook.deleted" to "Removed a webhook",
        "key.webhook.resumed" to "Resumed a webhook", "chat.supervision.on" to "Turned on Chat Supervision", "chat.supervision.off" to "Turned off Chat Supervision",
        "chat.supervised.read" to "Read a supervised conversation", "chat.report.made" to "Reported a chat message", "chat.reports.listed" to "Opened the list of chat reports",
        "chat.report.opened" to "Opened a chat report", "chat.report.resolved" to "Resolved a chat report", "emergency.card.opened" to "Opened someone's emergency card",
        "emergency.cards.listed" to "Looked at shared emergency cards", "export.made" to "Made an export", "camera.view.granted" to "Let someone view a camera",
        "camera.view.revoked" to "Took back a camera view", "camera.display.granted" to "Let a screen show a camera", "camera.display.revoked" to "Took a camera off a screen",
        "launcher.access.granted" to "Gave a device access", "launcher.access.revoked" to "Took back a device's access", "location.history.deleted" to "Deleted location history",
        "vault.editor.set" to "Changed who edits the vault", "vault.review.resolved" to "Settled a vault review", "retention.purged" to "Cleared out old records",
        "member.suspension.set" to "Suspended or reinstated a member", "member.left" to "A member left the group", "group.archived" to "Archived the group",
        "group.deletion.requested" to "Asked to delete the group", "group.deletion.approved" to "Approved deleting the group", "group.deletion.cancelled" to "Cancelled deleting the group",
        "task.restored" to "Restored a task", "task.version.restored" to "Put back an earlier version of a task", "event.restored" to "Restored a calendar event",
        "operator.restored" to "A backup was put back from the command line", "operator.backup.made" to "A backup was made from the command line",
        "operator.backup.copied" to "A backup was copied out from the command line", "operator.kit.exported" to "A recovery kit was written from the command line",
        "operator.kit.imported" to "Keys were put back from a recovery kit", "operator.outbound.released" to "Outgoing messages were released from the command line",
    )

    /** An ordinary delete is recorded as delete.<operationId>, for example delete.retireRecipe. It reads as Removed: recipe. */
    private fun deleted(action: String): String {
        if (!action.startsWith("delete.")) return ""
        val words = action.removePrefix("delete.").replace(Regex("^(delete|retire|remove|revoke|archive|cancel|withdraw|unpair|clear)"), "")
            .replace(Regex("([A-Z])"), " $1").trim().lowercase()
        return "Removed: ${words.ifEmpty { "a record" }}"
    }

    fun label(action: String) = labels[action] ?: deleted(action).ifEmpty { action }
    fun isDeletion(action: String) = action.startsWith("delete.") || action.endsWith(".deleted") || action == "member.removed"

    const val STATEMENT = "Each entry carries a fingerprint of the one before it, so an entry that is changed or removed shows up when the chain is checked. That shows tampering. It cannot stop someone who controls this server's own files from rewriting the whole chain. Entries say what was done, never what was inside."

    fun bytes(n: Long) = if (n < 1024 * 1024) "${maxOf(1L, Math.round(n / 1024.0))} KB" else if (n < 1024L * 1024 * 1024) "${Math.round(n / 1048576.0)} MB" else "%.1f GB".format(java.util.Locale.ROOT, n / 1073741824.0)
    fun uptime(seconds: Long): String { val d = seconds / 86400; val h = seconds % 86400 / 3600; val m = seconds % 3600 / 60; return if (d > 0) "$d d $h h" else if (h > 0) "$h h $m min" else "$m min" }
    fun ago(at: java.time.OffsetDateTime, now: java.time.Instant = java.time.Instant.now()): String {
        val s = maxOf(0L, now.epochSecond - at.toEpochSecond())
        return if (s < 90) "just now" else if (s < 5400) "${Math.round(s / 60.0)} minutes ago" else if (s < 129600) "${Math.round(s / 3600.0)} hours ago" else "${Math.round(s / 86400.0)} days ago"
    }
}

enum class AuditShow(val label: String) { All("Everything"), Deletions("Deletions only"), Other("Everything except deletions") }

data class ServerAdminState(
    val unlocked: Boolean = false,
    val password: String = "",
    val status: ServerStatus? = null,
    val audit: AuditLog? = null,
    val show: AuditShow = AuditShow.All,
    val busy: Boolean = false,
    val error: String = "",
) {
    val shown: List<AuditEntry> get() = audit?.propertyEntries.orEmpty().filter { e -> show == AuditShow.All || (show == AuditShow.Deletions) == ServerWords.isDeletion(e.action) }
}

class ServerAdminModel(
    private val backend: () -> ServerAdminBackend?,
    private val scope: CoroutineScope,
    private val onSignedOut: () -> Unit = {},
) {
    private val _state = MutableStateFlow(ServerAdminState())
    val state: StateFlow<ServerAdminState> = _state

    /** Asked for the password again every time this opens; nothing from an earlier opening stays. */
    fun open() { _state.value = ServerAdminState() }

    /** Leaving the screen ends Server Admin Mode early and forgets what was read. */
    fun close() {
        val was = _state.value.unlocked
        _state.value = ServerAdminState()
        if (was) scope.launch { backend()?.lock() }
    }

    fun clear() { _state.value = ServerAdminState() }

    fun password(v: String) = _state.update { it.copy(password = v.take(200), error = "") }
    fun show(v: AuditShow) = _state.update { it.copy(show = v) }

    private fun run(block: suspend (ServerAdminBackend) -> Unit) {
        _state.update { it.copy(busy = true, error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try { block(b) } catch (e: ShellProblem) {
                if (e.signedOut) onSignedOut()
                _state.update { it.copy(busy = false, error = e.message ?: "Something went wrong.") }
            }
        }
    }

    fun unlock(groupId: String) {
        val pw = _state.value.password
        if (pw.isEmpty()) return
        run { b ->
            b.unlock(pw, groupId)
            val status = b.status()
            val audit = runCatching { b.audit() }.getOrNull()
            _state.update { it.copy(unlocked = true, password = "", status = status, audit = audit, busy = false) }
        }
    }

    fun refresh() = run { b -> _state.update { it.copy(status = b.status(), audit = runCatching { b.audit() }.getOrNull() ?: it.audit, busy = false) } }
    fun checkBackup() = run { b -> _state.update { it.copy(status = b.checkNewestBackup(), busy = false) } }
    fun releaseOutbound() = run { b -> _state.update { it.copy(status = b.releaseOutbound(), busy = false) } }
}
