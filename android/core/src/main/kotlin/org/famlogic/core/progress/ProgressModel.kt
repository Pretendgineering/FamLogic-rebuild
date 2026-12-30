package org.famlogic.core.progress

import org.famlogic.core.session.Hardened
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Call
import org.famlogic.core.api.apis.ChoresApi
import org.famlogic.core.api.apis.GroupsApi
import org.famlogic.core.api.apis.ProgressApi
import org.famlogic.core.api.apis.RoutinesApi
import org.famlogic.core.api.infrastructure.ApiClient
import org.famlogic.core.api.infrastructure.ClientException
import org.famlogic.core.api.models.Routine
import org.famlogic.core.api.models.Tracker
import org.famlogic.core.api.models.TrackerEntryRequest
import org.famlogic.core.api.models.TrackerMilestone
import org.famlogic.core.api.models.TrackerRequest
import org.famlogic.core.api.models.TrackerShare
import org.famlogic.core.recipes.RecipeWords
import org.famlogic.core.session.ApiProblem
import org.famlogic.core.session.ShellProblem

/** Words for the Progress Tracker, the same as web/src/progress/words.ts. Nothing here ever says a streak was lost. */
object ProgressWords {
    const val EMPTY = "No trackers yet. Add one to follow a number over time, such as minutes read or a weight."
    const val BAD_TARGET = "The target is a number, such as 100 or 7.5."
    const val BAD_MILESTONE = "Each milestone needs a name and a number."
    const val BAD_ENTRY = "Enter a number, such as 30 or 7.5."
    const val SHARED_NOTE = "Only you and the people you choose can see it. A Group Admin who is not chosen cannot."
    const val FOLLOW_NOTE = "Each time you finish every step of a routine or complete a chore, one is added for that day. Undoing a chore takes its one away. Days you are away are skipped, not missed."
    const val BREAKDOWN_NOTE = "Off by default. When it is on, each person's total is shown in name order, never as a ranking. When it is off, other people's additions do not say who made them."
    const val COULD_NOT_LOAD = "Could not load the trackers."
    const val COULD_NOT_SAVE = "That did not work."

    fun amount(n: Double): String = (Math.round(n * 100) / 100.0).let { if (it == Math.floor(it) && !it.isInfinite()) it.toLong().toString() else it.toString() }

    /** "40 of 100 min", "7.5 min (goal 8)", or just the value when there is no target. */
    fun standing(t: Tracker): String {
        val unit = if (t.unit.isNotEmpty()) " ${t.unit}" else ""
        val target = t.target ?: return amount(t.current) + unit
        return if (t.kind == Tracker.Kind.count) "${amount(t.current)} of ${amount(target)}$unit" else "${amount(t.current)}$unit (goal ${amount(target)})"
    }

    fun streak(n: Int) = if (n < 2) "" else "$n days in a row"
    fun percent(t: Tracker) = t.fraction?.let { Math.round(it * 100).toInt() } ?: 0

    /** For a count the chart shows the running total; for a level, each reading. */
    fun series(t: Tracker): List<Double> {
        if (t.kind == Tracker.Kind.level) return t.propertyEntries.map { it.value }
        var sum = 0.0
        return t.propertyEntries.map { sum += it.value; sum }
    }

    fun whoSees(t: Tracker, name: (String) -> String, me: String): String {
        if (t.audience == Tracker.Audience.group) return "Shared with the group"
        val others = t.sharedWith.orEmpty().map { it.member }.filter { it != me }
        if (t.ownerId != me) return "Shared with you by ${name(t.ownerId)}"
        return if (others.isEmpty()) "Only you" else "Only you and " + others.joinToString(", ") { name(it) }
    }

    /** Each person's own total, by name and never ranked by amount. */
    fun breakdown(t: Tracker, name: (String) -> String): List<Pair<String, String>> =
        t.contributions.orEmpty().map { name(it.member) to amount(it.total) }.sortedBy { it.first.lowercase() }

    fun milestone(label: String, at: Double, reached: Boolean, unit: String) = "$label at ${amount(at)}" + (if (unit.isNotEmpty()) " $unit" else "") + (if (reached) ", reached" else "")
}

/** One choice in "Adds itself when you finish": the value kept on the tracker ("routine:<id>" or "chore:<id>") and its words. */
data class FollowChoice(val value: String, val label: String)

interface ProgressBackend {
    suspend fun list(groupId: String): List<Tracker>
    suspend fun members(groupId: String): Map<String, String>
    suspend fun follows(groupId: String): List<FollowChoice>
    suspend fun save(groupId: String, id: String?, request: TrackerRequest)
    suspend fun addEntry(groupId: String, trackerId: String, value: Double, note: String?)
    suspend fun archive(groupId: String, trackerId: String)
}

object NoProgressBackend : ProgressBackend {
    override suspend fun list(groupId: String) = emptyList<Tracker>()
    override suspend fun members(groupId: String) = emptyMap<String, String>()
    override suspend fun follows(groupId: String) = emptyList<FollowChoice>()
    override suspend fun save(groupId: String, id: String?, request: TrackerRequest) = error("no server")
    override suspend fun addEntry(groupId: String, trackerId: String, value: Double, note: String?) = error("no server")
    override suspend fun archive(groupId: String, trackerId: String) = error("no server")
}

class ApiProgressBackend(baseUrl: String, client: Call.Factory = Hardened.client) : ProgressBackend {
    private val api = ProgressApi(baseUrl, client)
    private val groups = GroupsApi(baseUrl, client)
    private val chores = ChoresApi(baseUrl, client)
    private val routines = RoutinesApi(baseUrl, client)
    override suspend fun list(groupId: String) = guarded { api.listTrackers(groupId).trackers }
    override suspend fun members(groupId: String) = guarded { groups.listMembers(groupId).members.filter { !it.suspended }.associate { it.membershipId to it.displayName } }
    override suspend fun follows(groupId: String): List<FollowChoice> {
        val r = runCatching { routines.listRoutines(groupId).routines.filter { it.kind == Routine.Kind.routine && !it.retired }.map { FollowChoice("routine:${it.id}", "Routine: ${it.title}") } }.getOrDefault(emptyList())
        val c = runCatching { chores.listChoreOccurrences(groupId, ChoresApi.TabListChoreOccurrences.`open`).occurrences.associate { it.choreId to it.title }.map { FollowChoice("chore:${it.key}", "Chore: ${it.value}") } }.getOrDefault(emptyList())
        return r + c
    }
    override suspend fun save(groupId: String, id: String?, request: TrackerRequest) {
        guarded { if (id == null) api.createTracker(groupId, request) else api.updateTracker(groupId, id, request) }
    }
    override suspend fun addEntry(groupId: String, trackerId: String, value: Double, note: String?) {
        guarded { api.addTrackerEntry(groupId, trackerId, TrackerEntryRequest(value, note = note)) }
    }
    override suspend fun archive(groupId: String, trackerId: String) { guarded { api.archiveTracker(groupId, trackerId) } }

    private suspend fun <T> guarded(block: suspend () -> T): T = try {
        block()
    } catch (e: ClientException) {
        throw if (e.statusCode == 401) ShellProblem("You were signed out. Sign in again.", signedOut = true)
        else ShellProblem(ApiProblem.message(e), conflict = e.statusCode == 409)
    } catch (e: IOException) {
        throw ShellProblem("Cannot reach the server. Check the connection and try again.", offline = true)
    }
}

enum class TrackerWho { Me, Chosen, Group }
data class MilestoneRow(val label: String = "", val at: String = "")

/** The tracker form as typed. */
data class TrackerDraft(
    val existing: Tracker? = null,
    val name: String = "",
    val unit: String = "",
    val kind: Tracker.Kind = Tracker.Kind.count,
    val direction: Tracker.Direction = Tracker.Direction.up,
    val target: String = "",
    val deadline: String = "",
    val who: TrackerWho = TrackerWho.Me,
    /** Person id to whether they may add as well as see. */
    val picked: Map<String, Boolean> = emptyMap(),
    val contribute: Tracker.Contribute = Tracker.Contribute.editors,
    val breakdown: Boolean = false,
    val follows: String = "",
    val marks: List<MilestoneRow> = emptyList(),
) {
    val valid get() = name.isNotBlank()
    val isGroup get() = if (existing != null) existing.audience == Tracker.Audience.group else who == TrackerWho.Group
    val showPeople get() = if (existing != null) existing.audience != Tracker.Audience.group else who == TrackerWho.Chosen
}

data class ProgressState(
    val loaded: Boolean = false,
    val list: List<Tracker> = emptyList(),
    val names: Map<String, String> = emptyMap(),
    val follows: List<FollowChoice> = emptyList(),
    val draft: TrackerDraft? = null,
    /** The tracker being added to, and what was typed. */
    val adding: Tracker? = null,
    val value: String = "",
    val note: String = "",
    val busy: String = "",
    val error: String = "",
)

/** The Progress Tracker: a number over time. A count adds up toward a target; a level is compared with one. A streak is only ever shown as good news. */
class ProgressModel(
    private val backend: () -> ProgressBackend?,
    private val scope: CoroutineScope,
    private val onSignedOut: () -> Unit = {},
) {
    private val _state = MutableStateFlow(ProgressState())
    val state: StateFlow<ProgressState> = _state
    private var groupId: String? = null

    fun open(groupId: String) {
        if (this.groupId != groupId) _state.value = ProgressState()
        this.groupId = groupId
        scope.launch {
            val b = backend() ?: return@launch
            val names = runCatching { b.members(groupId) }.getOrDefault(emptyMap())
            val follows = b.follows(groupId)
            _state.update { it.copy(names = names, follows = follows) }
            load()
        }
    }

    fun clear() { groupId = null; _state.value = ProgressState() }

    private fun problem(e: ShellProblem, fallback: String) {
        if (e.signedOut) onSignedOut()
        _state.update { it.copy(error = e.message ?: fallback) }
    }

    private suspend fun load() {
        val b = backend() ?: return
        val g = groupId ?: return
        try { _state.update { it.copy(loaded = true, list = b.list(g), error = "") } } catch (e: ShellProblem) {
            _state.update { it.copy(loaded = true) }
            problem(e, ProgressWords.COULD_NOT_LOAD)
        }
    }

    // ---- the form ----
    fun startNew() = _state.update { it.copy(draft = TrackerDraft(), error = "") }

    fun startEdit(t: Tracker) = _state.update {
        it.copy(error = "", draft = TrackerDraft(
            existing = t, name = t.name, unit = t.unit, kind = t.kind, direction = t.direction,
            target = t.target?.let { v -> ProgressWords.amount(v) }.orEmpty(), deadline = t.deadline.orEmpty(),
            who = if (t.audience == Tracker.Audience.group) TrackerWho.Group else if (t.sharedWith.orEmpty().isNotEmpty()) TrackerWho.Chosen else TrackerWho.Me,
            picked = t.sharedWith.orEmpty().associate { s -> s.member to s.canAdd },
            contribute = t.contribute ?: Tracker.Contribute.editors, breakdown = t.breakdown ?: false,
            follows = if (!t.routine.isNullOrEmpty()) "routine:${t.routine}" else if (!t.chore.isNullOrEmpty()) "chore:${t.chore}" else "",
            marks = t.milestones.orEmpty().map { m -> MilestoneRow(m.label, ProgressWords.amount(m.at)) },
        ))
    }

    fun edit(change: (TrackerDraft) -> TrackerDraft) = _state.update { s -> s.copy(draft = s.draft?.let(change)) }
    fun cancel() = _state.update { it.copy(draft = null, adding = null, value = "", note = "") }

    fun save() {
        val g = groupId ?: return
        val d = _state.value.draft ?: return
        val target = RecipeWords.parseQuantity(d.target)
        if (target == RecipeWords.BAD) { _state.update { it.copy(error = ProgressWords.BAD_TARGET) }; return }
        val marks = mutableListOf<TrackerMilestone>()
        for (m in d.marks.filter { it.label.isNotBlank() || it.at.isNotBlank() }) {
            val v = RecipeWords.parseQuantity(m.at)
            if (m.label.isBlank() || v == null || v == RecipeWords.BAD) { _state.update { it.copy(error = ProgressWords.BAD_MILESTONE) }; return }
            marks += TrackerMilestone(m.label.trim(), v)
        }
        val count = d.kind == Tracker.Kind.count
        val sharedWith = if (d.isGroup) null else if (d.who == TrackerWho.Chosen || d.existing != null) d.picked.map { (m, add) -> TrackerShare(m, add) } else emptyList()
        val request = TrackerRequest(
            name = d.name.trim(), kind = if (count) TrackerRequest.Kind.count else TrackerRequest.Kind.level,
            unit = d.unit.trim().ifEmpty { null }, target = target,
            direction = if (count) TrackerRequest.Direction.up else if (d.direction == Tracker.Direction.down) TrackerRequest.Direction.down else TrackerRequest.Direction.up,
            deadline = d.deadline.ifEmpty { null }, shared = d.isGroup, sharedWith = sharedWith,
            contribute = if (d.isGroup) (if (d.contribute == Tracker.Contribute.members) TrackerRequest.Contribute.members else TrackerRequest.Contribute.editors) else null,
            breakdown = count && d.breakdown, milestones = marks,
            routine = if (count && d.follows.startsWith("routine:")) d.follows.removePrefix("routine:") else "",
            chore = if (count && d.follows.startsWith("chore:")) d.follows.removePrefix("chore:") else "",
        )
        act("save") { b -> b.save(g, d.existing?.id, request); _state.update { it.copy(draft = null) } }
    }

    // ---- adding to a tracker ----
    fun startAdding(t: Tracker) = _state.update { it.copy(adding = t, value = "", note = "", error = "") }
    fun type(value: String) = _state.update { it.copy(value = value) }
    fun typeNote(note: String) = _state.update { it.copy(note = note) }

    fun add() {
        val g = groupId ?: return
        val s = _state.value
        val t = s.adding ?: return
        val v = RecipeWords.parseQuantity(s.value)
        if (v == null || v == RecipeWords.BAD) { _state.update { it.copy(error = ProgressWords.BAD_ENTRY) }; return }
        act("entry") { b -> b.addEntry(g, t.id, v, s.note.trim().ifEmpty { null }); _state.update { it.copy(adding = null, value = "", note = "") } }
    }

    fun archive(t: Tracker) {
        val g = groupId ?: return
        act("a" + t.id) { b -> b.archive(g, t.id) }
    }

    private fun act(key: String, block: suspend (ProgressBackend) -> Unit) {
        _state.update { it.copy(busy = key, error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try { block(b); load() } catch (e: ShellProblem) { problem(e, ProgressWords.COULD_NOT_SAVE) }
            _state.update { it.copy(busy = "") }
        }
    }
}
