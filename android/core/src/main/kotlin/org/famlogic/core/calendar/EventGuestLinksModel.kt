package org.famlogic.core.calendar

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.famlogic.core.api.models.CreateDietaryTagRequest
import org.famlogic.core.api.models.CreateGuestLinkRequest
import org.famlogic.core.api.models.GuestLink
import org.famlogic.core.session.ShellProblem

/** Same words as web/src/calendar/EventGuests.svelte. */
object GuestWords {
    val FOOD_KINDS = listOf(
        CreateDietaryTagRequest.Kind.allergy to "Allergy", CreateDietaryTagRequest.Kind.intolerance to "Intolerance", CreateDietaryTagRequest.Kind.religious to "Religious",
        CreateDietaryTagRequest.Kind.ethical to "Ethical", CreateDietaryTagRequest.Kind.dislike to "Dislike", CreateDietaryTagRequest.Kind.custom to "Other",
    )
    val FOOD_LEVELS = listOf(
        CreateDietaryTagRequest.Level.required to "Must avoid", CreateDietaryTagRequest.Level.strong to "Strongly prefer to avoid", CreateDietaryTagRequest.Level.ordinary to "Prefer to avoid",
    )
    fun foodNote(guest: String) = "A food note for $guest, only until this event ends. Meal planning uses it; it is not shown on any screen."
    const val COULD_NOT_SAVE_FOOD = "Could not save the food note."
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
    /** The guest link whose answer is being turned into a food note, and what the note says so far. */
    val noting: String? = null,
    val foodKind: CreateDietaryTagRequest.Kind = CreateDietaryTagRequest.Kind.allergy,
    val foodLabel: String = "",
    val foodLevel: CreateDietaryTagRequest.Level = CreateDietaryTagRequest.Level.required,
    val noted: Set<String> = emptySet(),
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
    fun startNote(link: GuestLink) = _state.update { it.copy(noting = link.id, foodLabel = "", error = "") }
    fun cancelNote() = _state.update { it.copy(noting = null) }
    fun foodKind(k: CreateDietaryTagRequest.Kind) = _state.update { it.copy(foodKind = k) }
    fun foodLabel(t: String) = _state.update { it.copy(foodLabel = t.take(80)) }
    fun foodLevel(l: CreateDietaryTagRequest.Level) = _state.update { it.copy(foodLevel = l) }

    /** Saves the food need from a guest's answer, tied to this event so it ends with it. */
    fun saveNote(link: GuestLink) {
        val s = _state.value
        val what = s.foodLabel.trim()
        if (what.isEmpty() || s.busy) return
        _state.update { it.copy(busy = true, error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                b.noteGuestFood(groupId, eventId, link.label, s.foodKind, what, s.foodLevel)
                _state.update { it.copy(busy = false, noting = null, foodLabel = "", noted = it.noted + link.id) }
            } catch (e: ShellProblem) {
                if (e.signedOut) onSignedOut()
                _state.update { it.copy(busy = false, error = e.message ?: GuestWords.COULD_NOT_SAVE_FOOD) }
            }
        }
    }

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
