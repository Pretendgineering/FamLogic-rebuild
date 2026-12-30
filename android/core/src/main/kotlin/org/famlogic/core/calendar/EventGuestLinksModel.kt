package org.famlogic.core.calendar

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.famlogic.core.api.models.CreateGuestLinkRequest
import org.famlogic.core.api.models.GuestLink
import org.famlogic.core.session.ShellProblem

/** Same words as web/src/calendar/EventGuests.svelte. */
object GuestWords {
    const val INTRO = "Make a private link for each guest. They see the title and time, and only what you tick below. They never see who else is coming, or anything else in FamLogic. Stop a link here at any time."
    val DAYS = listOf(7 to "7 days", 30 to "30 days", 90 to "90 days", 365 to "A year")
    const val COULD_NOT_LOAD = "Could not load the guest links."
    const val COULD_NOT_MAKE = "Could not make the link."
    const val COULD_NOT_STOP = "Could not stop the link."
    fun answer(response: String) = when (response) {
        "attending" -> "Coming"; "maybe" -> "Maybe"; "not_attending" -> "Not coming"; else -> "No answer yet"
    }
    /** The one line under a guest's name: their answer, any extra people, and whether the link has run out. */
    fun summary(l: GuestLink) = answer(l.response) + (if (l.extra > 0) ", plus ${l.extra}" else "") + (if (l.expired) ", expired" else "")
}

data class GuestLinksState(
    val links: List<GuestLink> = emptyList(),
    val fresh: NewGuestLink? = null,
    val label: String = "",
    val days: Int = 30,
    val showPlace: Boolean = false,
    val showNotes: Boolean = false,
    val extraMax: Int = 0,
    val ask: String = "",
    val loading: Boolean = true,
    val busy: Boolean = false,
    val error: String = "",
)

/**
 * Guests without an account: one private link each, for a party or a visit. The people who can edit the event choose what
 * the page shows and see what each guest answered. The server decides who may; a person who may not has no section.
 */
class EventGuestLinksModel(
    private val backend: () -> CalendarBackend?,
    private val scope: CoroutineScope,
    private val groupId: String,
    private val eventId: String,
    val canEdit: Boolean,
    private val onSignedOut: () -> Unit = {},
) {
    private val _state = MutableStateFlow(GuestLinksState())
    val state: StateFlow<GuestLinksState> = _state

    init {
        scope.launch {
            val b = backend()
            if (!canEdit || b == null) { _state.update { it.copy(loading = false) }; return@launch }
            try {
                _state.update { it.copy(links = b.guestLinks(groupId, eventId), loading = false) }
            } catch (e: ShellProblem) {
                if (e.signedOut) onSignedOut()
                _state.update { it.copy(loading = false, error = if (e.offline) GuestWords.COULD_NOT_LOAD else "") }
            }
        }
    }

    val visible: Boolean get() = canEdit && !_state.value.loading

    fun label(t: String) = _state.update { it.copy(label = t.take(80)) }
    fun days(d: Int) = _state.update { it.copy(days = d) }
    fun showPlace(on: Boolean) = _state.update { it.copy(showPlace = on) }
    fun showNotes(on: Boolean) = _state.update { it.copy(showNotes = on) }
    fun extraMax(n: Int) = _state.update { it.copy(extraMax = n.coerceIn(0, 10)) }
    fun ask(t: String) = _state.update { it.copy(ask = t.take(200)) }
    fun dismissFresh() = _state.update { it.copy(fresh = null) }

    fun make() {
        val s = _state.value
        val name = s.label.trim()
        if (name.isEmpty() || s.busy) return
        _state.update { it.copy(busy = true, error = "", fresh = null) }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                val fresh = b.makeGuestLink(groupId, eventId, CreateGuestLinkRequest(
                    label = name, days = s.days, showNotes = s.showNotes, showPlace = s.showPlace, extraMax = s.extraMax, ask = s.ask.trim().ifEmpty { null },
                ))
                val links = b.guestLinks(groupId, eventId)
                _state.update { it.copy(fresh = fresh, links = links, label = "", busy = false) }
            } catch (e: ShellProblem) {
                if (e.signedOut) onSignedOut()
                _state.update { it.copy(busy = false, error = e.message ?: GuestWords.COULD_NOT_MAKE) }
            }
        }
    }

    fun stop(link: GuestLink) {
        _state.update { it.copy(busy = true, error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                b.stopGuestLink(groupId, eventId, link.id)
                _state.update { it.copy(links = b.guestLinks(groupId, eventId), busy = false) }
            } catch (e: ShellProblem) {
                if (e.signedOut) onSignedOut()
                _state.update { it.copy(busy = false, error = e.message ?: GuestWords.COULD_NOT_STOP) }
            }
        }
    }
}
