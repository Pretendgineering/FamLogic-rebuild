package org.famlogic.core.share

/**
 * Ways into FamLogic from outside it, each a shortcut to an action that already exists (IDEA-013 Quick Settings tiles).
 * A shortcut opens the same screen the person would reach inside the app, signed in as they are, with that action's own
 * safeguards. It never carries a person, a group or any words of its own, and it grants nothing.
 */
object EntryPoints {
    const val QUICK_ADD = "org.famlogic.launcher.action.QUICK_ADD"

    /** Whether an incoming action asks for Quick add. Anything else, including a look-alike, is not. */
    fun wantsQuickAdd(action: String?): Boolean = action == QUICK_ADD
}
