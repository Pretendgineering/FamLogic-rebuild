package org.famlogic.core.wake

import java.time.Instant
import java.time.ZoneId
import org.famlogic.core.api.models.WakeSchedule

/**
 * The gentle sunrise on a bedside tablet (spec 06AN, IDEA-223). Between "nearly time" and the wake time the
 * screen brightens from very dim to full, so the room lightens slowly instead of all at once. It works from the
 * held schedule, so it keeps going with no signal. It only reads the clock: it never shows anything about anyone.
 */
object Sunrise {
    /** The brightness the ramp starts from (a fraction of full). */
    const val START = 0.03f

    /**
     * The screen brightness for now, 0 to 1, or null when it is outside the ramp (leave the screen as it is).
     * Eases in and out, so it begins and ends softly.
     */
    fun level(s: WakeSchedule, at: Instant): Float? {
        val zone = runCatching { ZoneId.of(WakeClock.zoneOf(s)) }.getOrNull() ?: return null
        val local = at.atZone(zone)
        val d = WakeClock.dayFor(s, local) ?: return null
        if (d.wake <= d.nearly) return null
        val now = local.hour * 60 + local.minute + local.second / 60f
        if (now < d.nearly || now >= d.wake) return null
        val t = ((now - d.nearly) / (d.wake - d.nearly)).coerceIn(0f, 1f)
        val eased = t * t * (3 - 2 * t)
        return START + (1f - START) * eased
    }
}
