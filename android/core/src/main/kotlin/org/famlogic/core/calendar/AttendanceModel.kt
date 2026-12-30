package org.famlogic.core.calendar

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.famlogic.core.api.models.CalendarAttendance
import org.famlogic.core.api.models.Member
import org.famlogic.core.api.models.SetCalendarAttendanceRequest
import org.famlogic.core.session.ShellProblem

/** Same words as web/src/calendar/attendance.ts. */
object AttendanceWords {
    const val NOTE = "Only you and others who can edit this event see these notes. Nobody is told, and nobody's answer changes."
    const val HOW = "Choose a button again to clear it. You can note this once the event has started."
    const val OPEN_A_DATE = "Open one date of this event to note who came."
    const val COULD_NOT_SAVE = "Could not save that."
    const val CAME = "Came"
    const val DID_NOT_COME = "Did not come"
}

data class AttendanceState(
    val invited: List<String> = emptyList(),
    val members: List<Member> = emptyList(),
    val marks: List<CalendarAttendance> = emptyList(),
    val loading: Boolean = true,
    val busy: Boolean = false,
    val error: String = "",
)

/**
 * Who came (06Q attendance, Proposed): after an event has started, the people who may edit it note which invitees came.
 * A private note for them: invitees never read it and nobody is told. For a repeating event it is kept per date.
 */
class AttendanceModel(
    private val backend: () -> CalendarBackend?,
    private val scope: CoroutineScope,
    private val groupId: String,
    private val eventId: String,
    val canEdit: Boolean,
    val recurring: Boolean,
    private val occurrence: String?,
    private val onSignedOut: () -> Unit = {},
) {
    private val _state = MutableStateFlow(AttendanceState())
    val state: StateFlow<AttendanceState> = _state

    /** The date being looked at, for a repeating event. */
    private val date: String get() = if (recurring) occurrence.orEmpty() else ""
    val needsDate: Boolean get() = recurring && date.isEmpty()

    init {
        scope.launch {
            val b = backend()
            if (!canEdit || b == null) { _state.update { it.copy(loading = false) }; return@launch }
            try {
                val members = b.members(groupId)
                val invited = b.invites(groupId, eventId).map { it.member }
                val marks = b.attendance(groupId, eventId)
                _state.update { it.copy(members = members, invited = invited, marks = marks, loading = false) }
            } catch (e: ShellProblem) {
                if (e.signedOut) onSignedOut()
                // A person who may not read these simply has no section.
                _state.update { it.copy(loading = false) }
            }
        }
    }

    fun nameOf(id: String) = _state.value.members.firstOrNull { it.membershipId == id }?.displayName ?: "Someone"
    val visible: Boolean get() = canEdit && !_state.value.loading && _state.value.invited.isNotEmpty()

    fun markOf(member: String): SetCalendarAttendanceRequest.Status? =
        _state.value.marks.firstOrNull { it.member == member && it.occurrence == date }?.status?.let { SetCalendarAttendanceRequest.Status.entries.first { s -> s.value == it.value } }

    /** Notes [status] for [member]; choosing the same one again clears it. */
    fun mark(member: String, status: SetCalendarAttendanceRequest.Status) {
        val next = if (markOf(member) == status) null else status
        _state.update { it.copy(busy = true, error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                b.setAttendance(groupId, eventId, member, next, date.ifEmpty { null })
                val marks = b.attendance(groupId, eventId)
                _state.update { it.copy(marks = marks, busy = false) }
            } catch (e: ShellProblem) {
                if (e.signedOut) onSignedOut()
                _state.update { it.copy(busy = false, error = e.message ?: AttendanceWords.COULD_NOT_SAVE) }
            }
        }
    }
}
