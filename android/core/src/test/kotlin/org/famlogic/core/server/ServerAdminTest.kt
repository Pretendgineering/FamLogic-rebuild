package org.famlogic.core.server

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.api.models.AuditChain
import org.famlogic.core.api.models.AuditEntry
import org.famlogic.core.api.models.AuditLog
import org.famlogic.core.api.models.ServerStatus
import org.famlogic.core.session.GroupFeature
import org.famlogic.core.session.ShellProblem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.OffsetDateTime

internal fun aStatus(problems: List<String> = emptyList()) = ServerStatus(
    "1.0.0-alpha.13", OffsetDateTime.parse("2026-12-29T10:00:00Z"), 93600, 61, 100_000_000_000, 40_000_000_000, 52_000_000, true, 7, 3, 4_000_000, true, true, false, 0, 0, 0, 2, problems,
    OffsetDateTime.parse("2026-12-30T03:00:00Z"), OffsetDateTime.parse("2026-12-30T03:05:00Z"), null, null,
)

internal class FakeServer : ServerAdminBackend {
    var password = "right password"
    val log = mutableListOf<String>()
    var audit = AuditLog(listOf(
        AuditEntry("a1", OffsetDateTime.parse("2026-12-30T09:00:00Z"), "elevation.started", false, actor = "mira"),
        AuditEntry("a2", OffsetDateTime.parse("2026-12-30T09:05:00Z"), "delete.retireRecipe", false, actor = "mira", detail = "Soup"),
    ), AuditChain(2, true))
    override suspend fun unlock(password: String, groupId: String) { if (password != this.password) throw ShellProblem("That password is not right."); log += "unlock $groupId" }
    override suspend fun status() = aStatus()
    override suspend fun checkNewestBackup() = aStatus().also { log += "check" }
    override suspend fun releaseOutbound() = aStatus().also { log += "release" }
    override suspend fun audit() = audit
    override suspend fun lock() { log += "lock" }
}

class ServerAdminTest {
    @Test fun theAuditWordsMatchTheWeb() {
        assertEquals("Turned on Server Admin Mode", ServerWords.label("elevation.started"))
        assertEquals("Removed: recipe", ServerWords.label("delete.retireRecipe"))
        assertEquals("something.new", ServerWords.label("something.new"))
        assertTrue(ServerWords.isDeletion("delete.retireRecipe") && ServerWords.isDeletion("key.webhook.deleted") && ServerWords.isDeletion("member.removed"))
        assertFalse(ServerWords.isDeletion("elevation.started"))
        assertEquals("1.4 GB", ServerWords.bytes(1_503_238_554)); assertEquals("320 MB", ServerWords.bytes(335_544_320)); assertEquals("4 KB", ServerWords.bytes(4096))
        assertEquals("1 d 2 h", ServerWords.uptime(93600)); assertEquals("5 min", ServerWords.uptime(300))
    }

    @Test fun nothingOpensWithoutThePasswordAndLeavingForgetsEverything() {
        val b = FakeServer()
        val m = ServerAdminModel({ b }, CoroutineScope(Dispatchers.Unconfined))
        m.open()
        m.unlock("g1")
        assertTrue("an empty password is not sent", b.log.isEmpty())
        m.password("wrong"); m.unlock("g1")
        assertEquals("That password is not right.", m.state.value.error)
        assertFalse(m.state.value.unlocked)
        m.password("right password"); m.unlock("g1")
        assertTrue(m.state.value.unlocked)
        assertEquals("", m.state.value.password)
        assertEquals(2, m.state.value.audit?.propertyEntries?.size)
        m.show(AuditShow.Deletions)
        assertEquals(listOf("a2"), m.state.value.shown.map { it.id })
        m.show(AuditShow.Other)
        assertEquals(listOf("a1"), m.state.value.shown.map { it.id })
        m.close()
        assertEquals(ServerAdminState(), m.state.value)
        assertEquals("lock", b.log.last())
    }

    @Test fun onlyAServerAdminSeesThisServer() {
        assertFalse(GroupFeature.Server in GroupFeature.visible(true, emptySet()))
        assertTrue(GroupFeature.Server in GroupFeature.visible(false, emptySet(), serverAdmin = true))
        assertEquals("This server", GroupFeature.Server.label)
    }
}
