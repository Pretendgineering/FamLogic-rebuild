package org.famlogic.core.tasks

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Call
import org.famlogic.core.api.apis.TasksApi
import org.famlogic.core.api.infrastructure.ClientException
import org.famlogic.core.api.models.ChecklistReset
import org.famlogic.core.api.models.ChecklistResetRequest
import org.famlogic.core.api.models.ChecklistRound
import org.famlogic.core.session.ApiProblem
import org.famlogic.core.session.Hardened
import org.famlogic.core.session.ShellProblem

/** A checklist that starts a fresh round by itself: ticks are cleared each time, the finished round stays in the history. */
interface ChecklistResetBackend {
    /** The schedule, or null when the list stays as it is. */
    suspend fun reset(groupId: String, taskId: String): ChecklistReset?
    suspend fun rounds(groupId: String, taskId: String): List<ChecklistRound>
    suspend fun save(groupId: String, taskId: String, request: ChecklistResetRequest): ChecklistReset
    suspend fun stop(groupId: String, taskId: String)
    suspend fun startNow(groupId: String, taskId: String)
    /** The group's kinds of day as id and name, empty when it has none. */
    suspend fun dayKinds(groupId: String): List<Pair<String, String>>
}

object NoChecklistResetBackend : ChecklistResetBackend {
    override suspend fun reset(groupId: String, taskId: String): ChecklistReset? = null
    override suspend fun rounds(groupId: String, taskId: String) = emptyList<ChecklistRound>()
    override suspend fun save(groupId: String, taskId: String, request: ChecklistResetRequest): ChecklistReset = error("no server")
    override suspend fun stop(groupId: String, taskId: String) = error("no server")
    override suspend fun startNow(groupId: String, taskId: String) = error("no server")
    override suspend fun dayKinds(groupId: String) = emptyList<Pair<String, String>>()
}

class ApiChecklistResetBackend(baseUrl: String, client: Call.Factory = Hardened.client) : ChecklistResetBackend {
    private val api = TasksApi(baseUrl, client)
    private val kinds = org.famlogic.core.api.apis.DayprofilesApi(baseUrl, client)
    override suspend fun reset(groupId: String, taskId: String) = try { guarded { api.getChecklistReset(groupId, taskId) } } catch (e: ShellProblem) { if (e.notFound) null else throw e }
    override suspend fun rounds(groupId: String, taskId: String) = runCatching { guarded { api.listChecklistRounds(groupId, taskId).rounds } }.getOrDefault(emptyList())
    override suspend fun save(groupId: String, taskId: String, request: ChecklistResetRequest) = guarded { api.setChecklistReset(groupId, taskId, request) }
    override suspend fun stop(groupId: String, taskId: String) = guarded { api.clearChecklistReset(groupId, taskId) }
    override suspend fun startNow(groupId: String, taskId: String) { guarded { api.resetChecklistNow(groupId, taskId) } }
    override suspend fun dayKinds(groupId: String) = runCatching { guarded { kinds.listDayProfiles(groupId).profiles.map { it.id to it.name } } }.getOrDefault(emptyList())

    private suspend fun <T> guarded(block: suspend () -> T): T = try {
        block()
    } catch (e: java.io.IOException) {
        throw ShellProblem("Cannot reach the server. Check the connection and try again.", offline = true)
    } catch (e: ClientException) {
        throw if (e.statusCode == 401) ShellProblem("You were signed out. Sign in again.", signedOut = true)
        else ShellProblem(ApiProblem.message(e), conflict = e.statusCode == 409, notFound = e.statusCode == 404)
    }
}

enum class ResetFreq(val label: String) { Daily("Every day"), Weekly("Every week"), Monthly("Every month") }

/** The schedules the form offers, as the rules the server keeps (anything else the server holds is a custom schedule). Same as web/src/tasks/resetRule.ts. */
data class ResetPlan(val freq: ResetFreq = ResetFreq.Weekly, val day: String = "SA", val monthDay: Int = 1, val time: String = "07:00")

object ResetRules {
    val weekdays = listOf("MO" to "Monday", "TU" to "Tuesday", "WE" to "Wednesday", "TH" to "Thursday", "FR" to "Friday", "SA" to "Saturday", "SU" to "Sunday")

    fun ruleFor(p: ResetPlan) = when (p.freq) {
        ResetFreq.Daily -> "FREQ=DAILY"
        ResetFreq.Weekly -> "FREQ=WEEKLY;BYDAY=${p.day}"
        ResetFreq.Monthly -> "FREQ=MONTHLY;BYMONTHDAY=${p.monthDay.coerceIn(1, 28)}"
    }

    /** The first local time the schedule counts from: today at the chosen time, so it never reaches back. */
    fun startFor(time: String, today: java.time.LocalDate) = "$today" + "T" + (time.takeIf { Regex("\\d\\d:\\d\\d").matches(it) } ?: "07:00") + ":00"

    fun planFrom(rule: String, start: String): ResetPlan? {
        val time = Regex("T(\\d\\d:\\d\\d)").find(start)?.groupValues?.get(1) ?: "07:00"
        if (rule == "FREQ=DAILY") return ResetPlan(ResetFreq.Daily, time = time)
        Regex("^FREQ=WEEKLY;BYDAY=(MO|TU|WE|TH|FR|SA|SU)$").find(rule)?.let { return ResetPlan(ResetFreq.Weekly, day = it.groupValues[1], time = time) }
        Regex("^FREQ=MONTHLY;BYMONTHDAY=(\\d{1,2})$").find(rule)?.let { return ResetPlan(ResetFreq.Monthly, monthDay = it.groupValues[1].toInt(), time = time) }
        return null
    }

    fun describe(p: ResetPlan?) = when {
        p == null -> "on a custom schedule"
        p.freq == ResetFreq.Daily -> "every day at ${p.time}"
        p.freq == ResetFreq.Weekly -> "every ${weekdays.firstOrNull { it.first == p.day }?.second ?: p.day} at ${p.time}"
        else -> "on day ${p.monthDay} of each month at ${p.time}"
    }

    fun round(r: ChecklistRound, show: (String) -> String) =
        "Round ${r.round}, ended ${show(r.endedAt.toString())}: ${r.done} of ${r.total} done" + if (r.how == ChecklistRound.How.manual) ", started fresh by hand" else ""
    const val ABOUT = "This list stays as it is until you choose when it starts again. Steps, assignments and instructions are kept every time; only the ticks are cleared."
}

data class ChecklistResetState(
    val task: org.famlogic.core.api.models.Task? = null,
    val loaded: Boolean = false,
    val current: ChecklistReset? = null,
    val rounds: List<ChecklistRound> = emptyList(),
    val plan: ResetPlan = ResetPlan(),
    val carry: Boolean = false,
    val kinds: List<Pair<String, String>> = emptyList(),
    val only: Set<String> = emptySet(),
    val except: Set<String> = emptySet(),
    val busy: Boolean = false,
    val error: String = "",
    val note: String = "",
)

class ChecklistResetModel(
    private val backend: () -> ChecklistResetBackend?,
    private val scope: CoroutineScope,
    private val onSignedOut: () -> Unit = {},
    private val onChanged: () -> Unit = {},
    private val zone: () -> String = { java.time.ZoneId.systemDefault().id },
    private val today: () -> java.time.LocalDate = { java.time.LocalDate.now() },
) {
    private val _state = MutableStateFlow(ChecklistResetState())
    val state: StateFlow<ChecklistResetState> = _state
    private var groupId: String? = null

    fun open(groupId: String, task: org.famlogic.core.api.models.Task) {
        this.groupId = groupId
        _state.value = ChecklistResetState(task = task)
        load(first = true)
    }

    fun close() { _state.value = ChecklistResetState() }
    fun clear() { groupId = null; close() }

    private fun load(first: Boolean = false) {
        val g = groupId ?: return
        val t = _state.value.task ?: return
        scope.launch {
            val b = backend() ?: return@launch
            try {
                val cur = b.reset(g, t.id)
                val rounds = b.rounds(g, t.id)
                val kinds = if (first) b.dayKinds(g) else _state.value.kinds
                _state.update { s ->
                    val plan = cur?.let { ResetRules.planFrom(it.rule, it.start) }
                    s.copy(loaded = true, current = cur, rounds = rounds, kinds = kinds, busy = false,
                        plan = plan ?: s.plan, carry = cur?.carryOver ?: s.carry,
                        only = cur?.onlyKinds?.toSet() ?: s.only, except = cur?.exceptKinds?.toSet() ?: s.except)
                }
            } catch (e: ShellProblem) { fail(e, "Could not load this.") }
        }
    }

    private fun fail(e: ShellProblem, fallback: String) {
        if (e.signedOut) onSignedOut()
        _state.update { it.copy(busy = false, loaded = true, error = e.message ?: fallback) }
    }

    fun freq(f: ResetFreq) = _state.update { it.copy(plan = it.plan.copy(freq = f), note = "") }
    fun day(d: String) = _state.update { it.copy(plan = it.plan.copy(day = d), note = "") }
    fun monthDay(v: String) = _state.update { s -> s.copy(plan = s.plan.copy(monthDay = v.filter(Char::isDigit).take(2).toIntOrNull()?.coerceIn(1, 28) ?: 1), note = "") }
    fun time(v: String) = _state.update { it.copy(plan = it.plan.copy(time = v.take(5)), note = "") }
    fun carry(on: Boolean) = _state.update { it.copy(carry = on, note = "") }
    fun onlyOn(id: String) = _state.update { it.copy(only = it.only.flip(id), note = "") }
    fun exceptOn(id: String) = _state.update { it.copy(except = it.except.flip(id), note = "") }
    private fun Set<String>.flip(id: String) = if (id in this) this - id else this + id

    private fun act(done: String, call: suspend (ChecklistResetBackend, String, String) -> Unit) {
        val g = groupId ?: return
        val t = _state.value.task ?: return
        _state.update { it.copy(busy = true, error = "", note = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                call(b, g, t.id)
                _state.update { it.copy(note = done) }
                load()
                onChanged()
            } catch (e: ShellProblem) { fail(e, "That did not work. Try again.") }
        }
    }

    fun save() {
        val s = _state.value
        act("Saved.") { b, g, id ->
            b.save(g, id, ChecklistResetRequest(ResetRules.ruleFor(s.plan), ResetRules.startFor(s.plan.time, today()), zone(), s.carry, s.only.toList(), s.except.toList()))
        }
    }
    fun stop() = act("It no longer starts again by itself.") { b, g, id -> b.stop(g, id) }
    fun startNow() = act("Started a fresh round.") { b, g, id -> b.startNow(g, id) }
}
