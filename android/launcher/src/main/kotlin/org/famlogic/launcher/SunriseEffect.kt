package org.famlogic.launcher

import android.app.Activity
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import java.time.Instant
import kotlinx.coroutines.delay
import org.famlogic.core.api.models.WakeSchedule
import org.famlogic.core.wake.ApiWakeBackend
import org.famlogic.core.wake.Sunrise

/**
 * The gentle sunrise on a bedside tablet (spec 06AN, IDEA-223). While switched on, from "nearly time" to the wake
 * time of the schedule for the person signed in on this tablet, the screen brightens slowly and stays awake. It
 * only changes this window's own brightness, never the system setting, and gives it back the moment the ramp ends,
 * the switch goes off or the launcher leaves the screen. The schedule is kept, so it keeps going with no signal.
 */
@Composable
fun SunriseEffect(activity: Activity, on: Boolean, serverUrl: String?, groupId: String?, membershipId: String?) {
    var schedule by remember(groupId, membershipId) { mutableStateOf<WakeSchedule?>(null) }
    LaunchedEffect(on, serverUrl, groupId, membershipId) {
        if (!on || serverUrl.isNullOrEmpty() || groupId == null || membershipId == null) {
            schedule = null
            return@LaunchedEffect
        }
        while (true) {
            // Asked again every quarter of an hour; a failed ask keeps the schedule held from before.
            runCatching { ApiWakeBackend(serverUrl).list(groupId) }.onSuccess { list -> schedule = list.firstOrNull { it.subjectId == membershipId } }
            delay(15 * 60_000L)
        }
    }
    LaunchedEffect(on, schedule) {
        val s = schedule
        if (!on || s == null) {
            release(activity)
            return@LaunchedEffect
        }
        while (true) {
            val level = Sunrise.level(s, Instant.now())
            if (level == null) release(activity) else hold(activity, level)
            delay(20_000L)
        }
    }
    DisposableEffect(Unit) { onDispose { release(activity) } }
}

private fun hold(activity: Activity, level: Float) {
    val w = activity.window
    w.attributes = w.attributes.also { it.screenBrightness = level.coerceIn(0.01f, 1f) }
    w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
}

private fun release(activity: Activity) {
    val w = activity.window
    if (w.attributes.screenBrightness != WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) {
        w.attributes = w.attributes.also { it.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
    }
    w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
}
