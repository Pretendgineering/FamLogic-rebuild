package org.famlogic.core.health

import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.famlogic.core.api.models.HealthCondition
import org.famlogic.core.api.models.HealthDose
import org.famlogic.core.api.models.HealthMedicine
import org.famlogic.core.calendar.WallTime
import org.famlogic.core.session.ShellProblem

/** Words and sums for medicines. Everything is what the person typed, including the time between doses: nothing here suggests a dose or a gap. */
object MedicineWords {
    const val PRIVATE = "Only you can see your medicines. FamLogic never suggests a dose or a time between doses; it only keeps what you type."
    const val GAP_NOTE = "You choose this. Leave it empty for no warning. It only warns; it never stops you logging a dose."

    fun gapWords(mins: Int): String = when {
        mins <= 0 -> "No time between doses set"
        mins % 60 == 0 -> "At least ${mins / 60} ${if (mins == 60) "hour" else "hours"} between doses"
        mins < 60 -> "At least $mins minutes between doses"
        else -> "At least ${mins / 60} h ${mins % 60} min between doses"
    }

    /** Hours or minutes typed with a unit, as minutes. -1 when it is not a non-negative whole number of minutes up to a week; 0 when empty. */
    fun gapMinutes(amount: String, hours: Boolean): Int {
        val t = amount.trim().replace(',', '.')
        if (t.isEmpty()) return 0
        val n = t.toDoubleOrNull() ?: return -1
        if (n < 0 || n.isNaN() || n.isInfinite()) return -1
        val mins = if (hours) Math.round(n * 60) else n.toLong().takeIf { it.toDouble() == n } ?: return -1
        return if (mins <= 7 * 24 * 60) mins.toInt() else -1
    }

    /** The amount and unit to show again for stored minutes, in hours when it comes out even. */
    fun gapFields(mins: Int): Pair<String, Boolean> = when {
        mins <= 0 -> "" to true
        mins % 60 == 0 -> (mins / 60).toString() to true
        else -> mins.toString() to false
    }

    /** The nearest dose taken to a time within the gap, as minutes away, or null. */
    fun nearDose(doses: List<HealthDose>, at: Instant, gapMins: Int): Pair<HealthDose, Long>? {
        if (gapMins <= 0) return null
        var best: Pair<HealthDose, Long>? = null
        for (d in doses) {
            if (d.outcome != HealthDose.Outcome.taken) continue
            val taken = runCatching { Instant.parse(d.at) }.getOrNull() ?: continue
            val mins = Math.abs(at.toEpochMilli() - taken.toEpochMilli()) / 60000.0
            if (mins < gapMins && (best == null || Math.round(mins) < best.second)) best = d to Math.round(mins)
        }
        return best
    }
}

/** A medicine as typed. The gap is typed as an amount in hours or minutes. */
data class MedicineForm(
    val name: String = "",
    val dose: String = "",
    val gap: String = "",
    val gapHours: Boolean = true,
    val refillOn: String = "",
    val stoppedOn: String = "",
    val note: String = "",
)

/** A dose being logged: when it was (local wall-clock "yyyy-MM-dd HH:mm"), taken or skipped, and a note. */
data class DoseForm(val at: String = "", val skipped: Boolean = false, val note: String = "")

data class MedicineState(
    val loaded: Boolean = false,
    val items: List<HealthMedicine> = emptyList(),
    val editing: HealthMedicine? = null,
    val form: MedicineForm? = null,
    /** The medicine a dose is being logged for, with its earlier doses for the closeness warning. */
    val logging: HealthMedicine? = null,
    val dose: DoseForm = DoseForm(),
    val history: List<HealthDose> = emptyList(),
    /** True once the person has seen the closeness warning and chosen to log anyway. */
    val confirming: Boolean = false,
    /** The medicine whose past doses are shown. */
    val viewing: HealthMedicine? = null,
    val viewed: List<HealthDose> = emptyList(),
    val notice: String = "",
    val busy: String = "",
    val error: String = "",
) {
    /** The dose already on record that is nearer than the gap the person set, if the dose being logged would be too close. */
    fun near(zone: ZoneId): Pair<HealthDose, Long>? {
        val m = logging ?: return null
        if (dose.skipped) return null
        val at = WallTime.parse(dose.at, false)?.atZone(zone)?.toInstant() ?: return null
        return MedicineWords.nearDose(history, at, m.minGapMinutes)
    }
}

/** Medicines: what a person takes and when they took it. A repeat dose closer than the gap they set shows a warning and can still be logged. */
class MedicinesModel(
    private val backend: () -> HealthBackend?,
    private val scope: CoroutineScope,
    private val onSignedOut: () -> Unit = {},
    private val clock: () -> Instant = Instant::now,
    val zone: ZoneId = ZoneId.systemDefault(),
) {
    private val _state = MutableStateFlow(MedicineState())
    val state: StateFlow<MedicineState> = _state
    private var groupId: String? = null

    fun open(groupId: String) {
        if (this.groupId != groupId) _state.value = MedicineState()
        this.groupId = groupId
        reload()
    }
    fun clear() { groupId = null; _state.value = MedicineState() }
    fun reload() { scope.launch { load() } }

    private fun fail(e: ShellProblem, fallback: String) {
        if (e.signedOut) onSignedOut()
        _state.update { it.copy(busy = "", loaded = true, error = e.message ?: fallback) }
    }

    private suspend fun load() {
        val g = groupId ?: return
        val b = backend() ?: return
        try {
            val list = b.medicines(g)
            _state.update { it.copy(loaded = true, items = list, error = "") }
        } catch (e: ShellProblem) {
            fail(e, "Could not load your medicines.")
        }
    }

    fun startAdd() = _state.update { it.copy(editing = null, form = MedicineForm(), error = "") }
    fun startEdit(m: HealthMedicine) {
        val (amount, hours) = MedicineWords.gapFields(m.minGapMinutes)
        _state.update { it.copy(editing = m, form = MedicineForm(m.name, m.dose, amount, hours, m.refillOn, m.stoppedOn, m.note), error = "") }
    }
    fun close() = _state.update { it.copy(form = null, editing = null, error = "") }
    fun edit(f: MedicineForm) = _state.update { it.copy(form = f) }

    fun save() {
        val g = groupId ?: return
        val s = _state.value
        val f = s.form ?: return
        if (f.name.isBlank()) return
        val minutes = MedicineWords.gapMinutes(f.gap, f.gapHours)
        if (minutes == -1) {
            _state.update { it.copy(error = "The time between doses is a whole number of minutes, or hours such as 4 or 1.5, up to a week.") }
            return
        }
        _state.update { it.copy(busy = "save", error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                val e = s.editing
                if (e != null) b.editMedicine(g, e, f, minutes) else b.addMedicine(g, f, minutes)
                _state.update { it.copy(busy = "", form = null, editing = null) }
                load()
            } catch (x: ShellProblem) {
                fail(x, "Could not save that medicine.")
            }
        }
    }

    fun delete(m: HealthMedicine) {
        val g = groupId ?: return
        _state.update { it.copy(busy = "d${m.id}", error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                b.deleteMedicine(g, m.id)
                _state.update { it.copy(busy = "") }
                load()
            } catch (x: ShellProblem) {
                fail(x, "Could not delete that medicine.")
            }
        }
    }

    fun startDose(m: HealthMedicine) {
        val g = groupId ?: return
        val now = WallTime.format(clock().atZone(zone).toLocalDateTime(), false)
        _state.update { it.copy(logging = m, dose = DoseForm(at = now), history = emptyList(), confirming = false, error = "", notice = "") }
        scope.launch {
            val b = backend() ?: return@launch
            val past = try { b.doses(g, m.id) } catch (x: ShellProblem) { emptyList() }
            _state.update { s -> if (s.logging?.id == m.id) s.copy(history = past) else s }
        }
    }
    fun editDose(d: DoseForm) = _state.update { it.copy(dose = d, confirming = false) }
    fun closeDose() = _state.update { it.copy(logging = null, confirming = false, error = "") }

    /** The first press on a dose that is too close shows the warning; pressing again logs it. */
    fun logDose() {
        val g = groupId ?: return
        val s = _state.value
        val m = s.logging ?: return
        if (WallTime.parse(s.dose.at, false) == null) {
            _state.update { it.copy(error = "Enter when it was, for example 2026-12-24 08:30.") }
            return
        }
        if (s.near(zone) != null && !s.confirming) {
            _state.update { it.copy(confirming = true) }
            return
        }
        _state.update { it.copy(busy = "dose", error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                val warning = b.addDose(g, m, s.dose)
                _state.update { it.copy(busy = "", logging = null, confirming = false, notice = warning.orEmpty()) }
                load()
            } catch (x: ShellProblem) {
                fail(x, "Could not record that dose.")
            }
        }
    }

    fun showHistory(m: HealthMedicine) {
        val g = groupId ?: return
        _state.update { it.copy(viewing = m, viewed = emptyList(), error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                val list = b.doses(g, m.id)
                _state.update { it.copy(viewed = list) }
            } catch (x: ShellProblem) {
                fail(x, "Could not load the history.")
            }
        }
    }
    fun closeHistory() = _state.update { it.copy(viewing = null, viewed = emptyList()) }

    fun takeBack(d: HealthDose) {
        val g = groupId ?: return
        val m = _state.value.viewing ?: return
        _state.update { it.copy(busy = "x${d.id}", error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                b.deleteDose(g, d.id)
                val list = b.doses(g, m.id)
                _state.update { it.copy(busy = "", viewed = list) }
            } catch (x: ShellProblem) {
                fail(x, "Could not take that dose back.")
            }
        }
    }
}

/** An allergy or condition as typed. */
data class ConditionForm(val allergy: Boolean = true, val name: String = "", val detail: String = "", val since: String = "", val endedOn: String = "")

data class ConditionState(
    val loaded: Boolean = false,
    val items: List<HealthCondition> = emptyList(),
    val editing: HealthCondition? = null,
    val form: ConditionForm? = null,
    val busy: String = "",
    val error: String = "",
)

/** Allergies and conditions a person keeps for themselves. Private to them: not on the emergency card, a Care Card or a profile. */
class ConditionsModel(
    private val backend: () -> HealthBackend?,
    private val scope: CoroutineScope,
    private val onSignedOut: () -> Unit = {},
) {
    private val _state = MutableStateFlow(ConditionState())
    val state: StateFlow<ConditionState> = _state
    private var groupId: String? = null

    fun open(groupId: String) {
        if (this.groupId != groupId) _state.value = ConditionState()
        this.groupId = groupId
        reload()
    }
    fun clear() { groupId = null; _state.value = ConditionState() }
    fun reload() { scope.launch { load() } }

    private fun fail(e: ShellProblem, fallback: String) {
        if (e.signedOut) onSignedOut()
        _state.update { it.copy(busy = "", loaded = true, error = e.message ?: fallback) }
    }

    private suspend fun load() {
        val g = groupId ?: return
        val b = backend() ?: return
        try {
            val list = b.conditions(g)
            _state.update { it.copy(loaded = true, items = list, error = "") }
        } catch (e: ShellProblem) {
            fail(e, "Could not load your allergies and conditions.")
        }
    }

    fun startAdd() = _state.update { it.copy(editing = null, form = ConditionForm(), error = "") }
    fun startEdit(c: HealthCondition) = _state.update {
        it.copy(editing = c, form = ConditionForm(c.kind == HealthCondition.Kind.allergy, c.name, c.detail, c.since, c.endedOn), error = "")
    }
    fun close() = _state.update { it.copy(form = null, editing = null, error = "") }
    fun edit(f: ConditionForm) = _state.update { it.copy(form = f) }

    fun save() {
        val g = groupId ?: return
        val s = _state.value
        val f = s.form ?: return
        if (f.name.isBlank()) return
        _state.update { it.copy(busy = "save", error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                val e = s.editing
                if (e != null) b.editCondition(g, e, f) else b.addCondition(g, f)
                _state.update { it.copy(busy = "", form = null, editing = null) }
                load()
            } catch (x: ShellProblem) {
                fail(x, "Could not save that.")
            }
        }
    }

    fun delete(c: HealthCondition) {
        val g = groupId ?: return
        _state.update { it.copy(busy = "d${c.id}", error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                b.deleteCondition(g, c.id)
                _state.update { it.copy(busy = "") }
                load()
            } catch (x: ShellProblem) {
                fail(x, "Could not delete that.")
            }
        }
    }
}
