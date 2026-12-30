package org.famlogic.app

import android.content.Context
import org.famlogic.core.session.DeviceSettings
import org.famlogic.core.ui.UiPrefs

/** Server address, remembered group and the chosen look, in the app's private preferences. */
class SharedPrefsSettings(context: Context) : DeviceSettings {
    private val p = context.getSharedPreferences("famlogic.settings", Context.MODE_PRIVATE)

    override var serverUrl: String?
        get() = p.getString("serverUrl", null)
        set(v) { p.edit().putString("serverUrl", v).apply() }

    override var activeGroupId: String?
        get() = p.getString("activeGroupId", null)
        set(v) { p.edit().putString("activeGroupId", v).apply() }
    override var calendarView: String?
        get() = p.getString("calendarView", null)
        set(v) { p.edit().putString("calendarView", v).apply() }

    override var calendarHints: Boolean
        get() = p.getBoolean("calendarHints", true)
        set(v) { p.edit().putBoolean("calendarHints", v).apply() }
    override var calendarRoutines: Boolean
        get() = p.getBoolean("calendarRoutines", false)
        set(v) { p.edit().putBoolean("calendarRoutines", v).apply() }

    override var heldCards: String?
        get() = p.getString("heldCards", null)
        set(v) { p.edit().putString("heldCards", v).apply() }

    override var startMode: String?
        get() = p.getString("startMode", null)
        set(v) { p.edit().putString("startMode", v).apply() }

    override fun load() = UiPrefs.from(p.getString("mode", null) ?: p.getString("startMode", null), p.getString("theme", null), p.getString("scheme", null),
        org.famlogic.core.ui.Reading.from(p.getString("readFont", null), p.getString("readSize", null), p.getString("readSpacing", null), p.getString("readWeight", null), p.getString("readAlign", null), p.getString("readWidth", null)),
        org.famlogic.core.ui.Vision.from(p.getString("vision", null)),
        org.famlogic.core.ui.Touch.from(p.getString("touchSize", null), p.getString("touchFocus", null), p.getString("touchRepeat", null), p.getString("touchMovement", null)))

    override fun save(prefs: UiPrefs) {
        p.edit().putString("mode", prefs.mode.id).putString("theme", prefs.theme).putString("scheme", prefs.scheme.id)
            .putString("readFont", prefs.reading.font.id).putString("readSize", prefs.reading.size.id).putString("readSpacing", prefs.reading.spacing.id)
            .putString("readWeight", prefs.reading.weight.id).putString("readAlign", prefs.reading.align.id).putString("readWidth", prefs.reading.width.id).putString("vision", prefs.vision.id)
            .putString("touchSize", prefs.touch.size.id).putString("touchFocus", if (prefs.touch.thickFocus) "on" else "off").putString("touchRepeat", if (prefs.touch.ignoreRepeat) "on" else "off").putString("touchMovement", if (prefs.touch.noMovement) "off" else "on").apply()
    }
}
