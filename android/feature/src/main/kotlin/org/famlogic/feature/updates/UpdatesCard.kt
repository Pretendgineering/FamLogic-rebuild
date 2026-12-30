package org.famlogic.feature.updates

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.launch
import org.famlogic.core.appupdate.UpdateActions
import org.famlogic.core.appupdate.UpdateSettings
import org.famlogic.core.appupdate.UpdateState
import org.famlogic.core.appupdate.UpdateWords
import org.famlogic.core.ui.BannerKind
import org.famlogic.core.ui.ButtonKind
import org.famlogic.core.ui.Fam
import org.famlogic.core.ui.FamBanner
import org.famlogic.core.ui.FamButton
import org.famlogic.core.ui.FamCard
import org.famlogic.core.ui.FamSwitch
import org.famlogic.core.ui.FamText
import org.famlogic.core.ui.FamTextStyle

/** What this app can do about updating itself. The app supplies it; null where the device cannot, as in tests. */
class AppUpdates(
    val actions: UpdateActions,
    val settings: UpdateSettings,
    /** Called when the automatic switch changes, so the app can schedule or cancel its idle job. */
    val onAutomatic: (Boolean) -> Unit = {},
)

val LocalAppUpdates = staticCompositionLocalOf<AppUpdates?> { null }

object UpdatesWords {
    const val TITLE = "App updates"
    const val INTRO = "This app can update itself from your own server, with no other service involved. A downloaded file is checked against what the server said and against this app's own signing key before Android is asked to install it."
    const val CHECKING = "Checking your server."
    const val CHECKING_FILE = "Checking the downloaded file."
    const val INSTALLING = "Handing the update to Android."
    const val ANDROID_ASKING = "Android is asking you to confirm. Answer it and the update finishes."
    const val AUTOMATIC = "Install updates automatically"
    const val AUTOMATIC_HELP = "Off unless you turn it on. Only when the phone is idle and charging. Android decides whether it can do this without asking you."
    fun upToDate(v: String) = "This app is up to date (version $v)."
    fun available(v: String) = "Version $v is on your server."
    fun progress(bytes: Long, size: Long): String {
        if (size <= 0) return "Downloading."
        val pct = (bytes * 100 / size).coerceIn(0, 100)
        return "Downloading, $pct percent."
    }
    fun done(v: String) = "Updated to version $v."
}

@Composable
fun UpdatesCard(updates: AppUpdates, onClose: () -> Unit) {
    val state by updates.actions.state.collectAsState()
    val scope = rememberCoroutineScope { org.famlogic.core.session.Hardened.quiet }
    var automatic by remember { mutableStateOf(updates.settings.automatic) }
    LaunchedEffect(Unit) { updates.actions.check() }
    val c = Fam.colors
    FamCard(title = UpdatesWords.TITLE) {
        FamText(UpdatesWords.INTRO, style = FamTextStyle.Hint, color = c.muted)
        when (val s = state) {
            UpdateState.Idle -> {}
            UpdateState.Checking -> FamText(UpdatesWords.CHECKING)
            is UpdateState.UpToDate -> FamText(UpdatesWords.upToDate(s.versionName))
            is UpdateState.Available -> {
                FamText(UpdatesWords.available(s.offer.versionName), style = FamTextStyle.Card, modifier = Modifier.semantics { heading() })
                s.notes?.let { FamText(it) }
                if (s.managedBy == null) {
                    FamButton("Update", { scope.launch { updates.actions.update() } })
                } else {
                    FamText(UpdateWords.managedBy(s.managedBy!!))
                    FamButton("Update here instead", {
                        updates.settings.updateHere = true
                        scope.launch { updates.actions.check() }
                    }, kind = ButtonKind.Secondary)
                }
            }
            is UpdateState.ServerOlder -> FamBanner(BannerKind.Info, UpdateWords.serverOlder(s.serverVersionName, s.installedVersionName))
            is UpdateState.NothingToOffer -> FamText(s.message)
            is UpdateState.Downloading -> {
                FamText(UpdatesWords.progress(s.bytes, s.offer.size))
                ProgressBar(if (s.offer.size > 0) (s.bytes.toFloat() / s.offer.size).coerceIn(0f, 1f) else 0f, UpdatesWords.progress(s.bytes, s.offer.size))
            }
            UpdateState.CheckingFile -> FamText(UpdatesWords.CHECKING_FILE)
            is UpdateState.Installing -> FamText(UpdatesWords.INSTALLING)
            is UpdateState.AndroidAsking -> FamText(UpdatesWords.ANDROID_ASKING)
            is UpdateState.Done -> FamBanner(BannerKind.Info, UpdatesWords.done(s.versionName))
            is UpdateState.Failed -> {
                FamBanner(BannerKind.Error, s.message)
                // A file that did not match is never retried here: nothing was changed and the cause is on the server.
                if (s.offline) FamButton("Try again", { scope.launch { updates.actions.check() } }, kind = ButtonKind.Secondary)
            }
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
            androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Fam.space(3))) {
                FamSwitch(automatic, {
                    automatic = it
                    updates.settings.automatic = it
                    updates.onAutomatic(it)
                }, UpdatesWords.AUTOMATIC)
                FamText(UpdatesWords.AUTOMATIC, modifier = Modifier.weight(1f))
            }
            FamText(UpdatesWords.AUTOMATIC_HELP, style = FamTextStyle.Hint, color = c.muted)
        }
        FamButton("Close", onClose, kind = ButtonKind.Secondary)
    }
}

/** A still bar: how much of the file has come, with the same words for a screen reader. */
@Composable
private fun ProgressBar(fraction: Float, description: String) {
    val c = Fam.colors
    val shape = RoundedCornerShape(6.dp)
    Box(Modifier.fillMaxWidth().height(10.dp).background(c.line, shape).semantics { contentDescription = description }) {
        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(c.accent, shape))
    }
}
