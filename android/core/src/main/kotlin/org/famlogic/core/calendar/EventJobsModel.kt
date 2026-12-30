package org.famlogic.core.calendar

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.famlogic.core.api.models.CalendarJob
import org.famlogic.core.api.models.Member
import org.famlogic.core.session.ShellProblem

/** Same words as web/src/calendar/jobs.ts and EventJobs.svelte. */
object JobWords {
    const val NOTE = "Only the people asked to this event and the people who can edit it see these jobs. No notice goes out when one is added or taken."
    const val OPEN_A_DATE = "Open one date of this event to see or add its jobs."
    const val NONE = "No jobs yet."
    const val OPEN = "Open"
    const val YOU = "You"
    const val OPEN_FOR_ANYONE = "Open for anyone invited"
    const val COULD_NOT_ADD = "Could not add the job."
    const val COULD_NOT_TAKE = "Could not take the job."
    const val COULD_NOT_GIVE_BACK = "Could not give the job back."
    const val COULD_NOT_SAVE = "Could not save that."
    const val COULD_NOT_REMOVE = "Could not remove the job."
    const val COULD_NOT_LOAD = "Could not load the jobs."
}

/** What a person may do with one job (the same rule as jobActions in jobs.ts). */
data class JobActions(val take: Boolean, val giveBack: Boolean, val tick: Boolean, val edit: Boolean)

data class EventJobsState(
    val jobs: List<CalendarJob> = emptyList(),
    val members: List<Member> = emptyList(),
    val invited: List<String> = emptyList(),
    val visible: Boolean = false,
    val loading: Boolean = true,
    val busy: Boolean = false,
    val error: String = "",
)

/**
 * Jobs on an event (06P "Assign gives responsibility for specific duties", Proposed): short things to do for the event,
 * each held by one invited person or open to be taken. The people who can edit the event add and hand out jobs; an
 * invitee takes an open one, gives back their own and ticks it off. For a repeating event the jobs belong to the date
 * being looked at. Nobody is notified when a job changes.
 */
class EventJobsModel(
    private val backend: () -> CalendarBackend?,
    private val scope: CoroutineScope,
    private val groupId: String,
    private val eventId: String,
    private val me: String,
    val canEdit: Boolean,
    val recurring: Boolean,
    private val occurrence: String?,
    private val onSignedOut: () -> Unit = {},
) {
    private val _state = MutableStateFlow(EventJobsState())
    val state: StateFlow<EventJobsState> = _state

    /** The date being looked at, for a repeating event. */
    private val date: String get() = if (recurring) occurrence.orEmpty() else ""
    val needsDate: Boolean get() = recurring && date.isEmpty()

    init {
        scope.launch {
            val b = backend()
            if (b == null) { _state.update { it.copy(loading = false) }; return@launch }
            try {
                val jobs = b.jobs(groupId, eventId)
                val members = b.members(groupId)
                val invited = try { b.invites(groupId, eventId).map { it.member } } catch (e: ShellProblem) { if (e.signedOut) throw e; emptyList() }
                _state.update { it.copy(jobs = jobs, members = members, invited = invited, visible = true, loading = false) }
            } catch (e: ShellProblem) {
                if (e.signedOut) onSignedOut()
                // Not asked to the event and not an editor: there is nothing to show, and no error either. A lost
                // connection is the one case worth saying so.
                _state.update { it.copy(loading = false, visible = e.offline, error = if (e.offline) JobWords.COULD_NOT_LOAD else "") }
            }
        }
    }

    val invitedMe: Boolean get() = _state.value.invited.contains(me)

    /** The jobs of the date being looked at. */
    val list: List<CalendarJob> get() = _state.value.jobs.filter { it.occurrence.orEmpty() == date }

    /** Whether the section is worth showing: someone who may edit it, an invitee, or anyone who can already see a job. */
    val shown: Boolean get() { val s = _state.value; return !s.loading && s.visible && (canEdit || invitedMe || s.jobs.isNotEmpty()) }

    fun nameOf(id: String) = _state.value.members.firstOrNull { it.membershipId == id }?.displayName ?: "Someone"

    fun holder(job: CalendarJob): String = when {
        job.assignee == null -> JobWords.OPEN
        job.assignee == me -> JobWords.YOU
        else -> nameOf(job.assignee!!)
    }

    fun actions(job: CalendarJob): JobActions {
        val mine = job.assignee == me
        return JobActions(
            take = invitedMe && job.assignee == null,
            giveBack = (mine && invitedMe) || (canEdit && job.assignee != null),
            tick = mine || canEdit,
            edit = canEdit,
        )
    }

    private fun run(failure: String, change: suspend CalendarBackend.() -> Unit) {
        _state.update { it.copy(busy = true, error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                b.change()
                val jobs = b.jobs(groupId, eventId)
                _state.update { it.copy(jobs = jobs, busy = false) }
            } catch (e: ShellProblem) {
                if (e.signedOut) onSignedOut()
                _state.update { it.copy(busy = false, error = e.message ?: failure) }
            }
        }
    }

    /** Adds a job for the date being looked at, held by [holder] or open to anyone invited. */
    fun add(title: String, holder: String?) {
        val t = title.trim()
        if (t.isEmpty() || needsDate) return
        run(JobWords.COULD_NOT_ADD) { addJob(groupId, eventId, t, date.ifEmpty { null }, holder) }
    }
    fun take(job: CalendarJob) = run(JobWords.COULD_NOT_TAKE) { setJobMine(groupId, eventId, job.id, true) }
    fun giveBack(job: CalendarJob) = run(JobWords.COULD_NOT_GIVE_BACK) { setJobMine(groupId, eventId, job.id, false) }
    fun toggleDone(job: CalendarJob) = run(JobWords.COULD_NOT_SAVE) { setJobDone(groupId, eventId, job.id, !job.done) }
    fun remove(job: CalendarJob) = run(JobWords.COULD_NOT_REMOVE) { deleteJob(groupId, eventId, job.id) }
}
