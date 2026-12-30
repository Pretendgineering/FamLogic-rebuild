package org.famlogic.feature.server

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import org.famlogic.core.server.AuditShow
import org.famlogic.core.server.ServerAdminModel
import org.famlogic.core.server.ServerWords
import org.famlogic.core.ui.BannerKind
import org.famlogic.core.ui.ButtonKind
import org.famlogic.core.ui.Fam
import org.famlogic.core.ui.FamBanner
import org.famlogic.core.ui.FamButton
import org.famlogic.core.ui.FamCard
import org.famlogic.core.ui.FamChoice
import org.famlogic.core.ui.FamField
import org.famlogic.core.ui.FamText
import org.famlogic.core.ui.FamTextStyle

/** This server, for a Server Admin: health and backups, and the audit log. Server Admin Mode asks for the password every time this opens. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ServerPanel(model: ServerAdminModel, groupId: String) {
    val s by model.state.collectAsState()
    val c = Fam.colors
    LaunchedEffect(Unit) { model.open() }
    DisposableEffect(Unit) { onDispose { model.close() } }
    Column(verticalArrangement = Arrangement.spacedBy(Fam.space(3))) {
        FamCard(title = "This server") {
            Column(verticalArrangement = Arrangement.spacedBy(Fam.space(3))) {
                val st = s.status
                if (!s.unlocked || st == null) {
                    FamText("Backups, health and the recovery state of this server. It needs Server Admin Mode, which asks for your password again.", style = FamTextStyle.Hint, color = c.muted)
                    FamText("A backup holds the database, the notes folder and every uploaded file and photo. It does not hold the encryption keys, which are in your recovery kit, or the settings you gave the server when you installed it.", style = FamTextStyle.Hint, color = c.muted)
                    FamField("Your password", s.password, model::password, password = true)
                    if (s.error.isNotEmpty()) FamBanner(BannerKind.Error, s.error)
                    FamButton("Open server administration", { model.unlock(groupId) }, busy = s.busy, enabled = s.password.isNotEmpty() && !s.busy)
                } else {
                    if (st.problems.isEmpty()) FamBanner(BannerKind.Info, "Nothing needs attention.") else for (p in st.problems) FamBanner(BannerKind.Error, p)
                    Row("Version", "${st.version}, database schema ${st.schemaVersion}")
                    Row("Running for", ServerWords.uptime(st.uptimeSeconds))
                    Row("Disk", "${ServerWords.bytes(st.diskFreeBytes)} free of ${ServerWords.bytes(st.diskTotalBytes)}; the database is ${ServerWords.bytes(st.databaseBytes)}")
                    Row("Backups", (if (st.backupsOn) "Daily, the newest ${st.backupsKept} are kept" else "Daily backup is off") + ". " +
                        (st.newestBackupAt?.let { "Newest ${ServerWords.ago(it)} (${ServerWords.bytes(st.newestBackupBytes)}); ${st.backupCount} on disk." } ?: "None yet."))
                    Row("Last check", st.lastCheckAt?.let { (if (st.lastCheckOk) "Opened and passed " else "Failed ") + ServerWords.ago(it) } ?: "No backup has been opened and checked yet")
                    Row("Recovery kit", if (st.kitSaved) "Saved" else "Not saved")
                    Row("Scheduled work", "${st.jobsFailed} failed, ${st.jobsOverdue} late")
                    Row("Missed notifications (7 days)", st.undelivered7d.toString())
                    if (s.error.isNotEmpty()) FamBanner(BannerKind.Error, s.error)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
                        FamButton("Check newest backup", model::checkBackup, kind = ButtonKind.Secondary, enabled = !s.busy)
                        if (st.outboundHeld) FamButton("Release reminders and notifications", model::releaseOutbound, enabled = !s.busy)
                        FamButton("Refresh", model::refresh, kind = ButtonKind.Secondary, enabled = !s.busy)
                    }
                    FamText("Backup destinations, outside hosts, map services and app updates are set on the web.", style = FamTextStyle.Hint, color = c.muted)
                }
            }
        }
        val log = s.audit
        if (s.unlocked && log != null) FamCard(title = "Audit log") {
            Column(verticalArrangement = Arrangement.spacedBy(Fam.space(3))) {
                FamText(ServerWords.STATEMENT, style = FamTextStyle.Hint, color = c.muted)
                if (log.chain.intact) FamText("The chain is whole (${log.chain.rows} entries).", style = FamTextStyle.Hint, color = c.muted)
                else FamBanner(BannerKind.Error, "The chain breaks at entry ${log.chain.brokenAt}. Something in the log was changed or removed.")
                if (log.propertyEntries.isEmpty()) FamText("Nothing has been recorded yet.", color = c.muted) else {
                    FamText("Show", weight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
                        for (v in AuditShow.entries) FamChoice(v.label, s.show == v, { model.show(v) })
                    }
                    if (s.shown.isEmpty()) FamText("Nothing here matches.", color = c.muted)
                    for (e in s.shown) {
                        FamText(ServerWords.label(e.action), weight = FontWeight.SemiBold)
                        FamText(
                            org.famlogic.core.tasks.TaskTime.show(e.at.toString()) + (e.actor?.takeIf { it.isNotEmpty() }?.let { ", by $it" } ?: "") + (e.subject?.takeIf { it.isNotEmpty() }?.let { ", about $it" } ?: "") + (if (e.late) ", written afterwards" else ""),
                            style = FamTextStyle.Hint, color = c.muted,
                        )
                        e.detail?.takeIf { it.isNotEmpty() }?.let { FamText(it, style = FamTextStyle.Hint, color = c.muted) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Row(label: String, value: String) {
    Column {
        FamText(label, style = FamTextStyle.Hint, color = Fam.colors.muted)
        FamText(value)
    }
}
