package org.famlogic.core.session

import org.famlogic.core.ui.PrefsStore
import org.famlogic.core.ui.UiPrefs

/** What this device remembers about how FamLogic is set up here. None of it is a credential. */
interface DeviceSettings : PrefsStore {
    var serverUrl: String?
    var activeGroupId: String?
    /** The calendar view last chosen on this device (month, week, day or agenda). */
    var calendarView: String?
        get() = null
        set(_) {}
    /** Whether the calendar shows heads-ups about clashes (on unless switched off), and the routines overlay on the day view (off unless switched on). */
    var calendarHints: Boolean
        get() = true
        set(_) {}
    var calendarRoutines: Boolean
        get() = false
        set(_) {}
    /**
     * The view a role preset starts with ("easy" for a younger child). It is kept apart from the person's own
     * choice, which always wins, so picture icons start on for a younger child and stay changeable.
     */
    var startMode: String?
        get() = null
        set(_) {}
    /** Whether this tablet brightens gently before the wake time (off unless switched on; see core.wake.Sunrise). */
    var sunrise: Boolean
        get() = false
        set(_) {}
    /** Driver card lines kept for reading with no signal (text; see SettingsHeldCards). */
    var heldCards: String?
        get() = null
        set(_) {}
}

class InMemoryDeviceSettings(
    override var serverUrl: String? = null,
    override var activeGroupId: String? = null,
    override var calendarView: String? = null,
    override var heldCards: String? = null,
    override var calendarHints: Boolean = true,
    override var calendarRoutines: Boolean = false,
    override var startMode: String? = null,
    private var prefs: UiPrefs = UiPrefs(),
) : DeviceSettings {
    private var chosen = false
    override fun load() = if (chosen) prefs else prefs.copy(mode = org.famlogic.core.ui.UiMode.from(startMode))
    override fun save(prefs: UiPrefs) { this.prefs = prefs; chosen = true }
}
