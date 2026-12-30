package org.famlogic.core.health

import org.famlogic.core.session.Hardened
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Call
import org.famlogic.core.api.apis.GroupsApi
import org.famlogic.core.api.apis.HealthApi
import org.famlogic.core.api.infrastructure.ApiClient
import org.famlogic.core.api.infrastructure.ClientException
import org.famlogic.core.api.models.AddHealthEntryRequest
import org.famlogic.core.api.models.EditHealthEntryRequest
import org.famlogic.core.api.models.AddHealthAppointmentRequest
import org.famlogic.core.api.models.AddHealthConditionRequest
import org.famlogic.core.api.models.AddHealthDoseRequest
import org.famlogic.core.api.models.AddHealthIllnessRequest
import org.famlogic.core.api.models.AddHealthMedicineRequest
import org.famlogic.core.api.models.EditHealthConditionRequest
import org.famlogic.core.api.models.EditHealthMedicineRequest
import org.famlogic.core.api.models.HealthCareGrant
import org.famlogic.core.api.models.HealthCareRecords
import org.famlogic.core.api.models.HealthCondition
import org.famlogic.core.api.models.NameHealthCarerRequest
import org.famlogic.core.api.models.HealthDose
import org.famlogic.core.api.models.HealthMedicine
import org.famlogic.core.api.models.EditHealthAppointmentRequest
import org.famlogic.core.api.models.EditHealthIllnessRequest
import org.famlogic.core.api.models.HealthAppointment
import org.famlogic.core.api.models.HealthEntry
import org.famlogic.core.api.models.HealthGoal
import org.famlogic.core.api.models.SetHealthGoalRequest
import org.famlogic.core.api.models.HealthIllness
import org.famlogic.core.api.models.HealthIllnessLink
import org.famlogic.core.api.models.HealthIllnessLine
import org.famlogic.core.calendar.WallTime
import org.famlogic.core.session.ApiProblem
import org.famlogic.core.session.ShellProblem
import org.famlogic.core.tasks.newChangeId

/** What Health needs from the server. Only the person who kept a record ever gets it back; no role changes that, and the server decides. */
interface HealthBackend {
    suspend fun entries(groupId: String): List<HealthEntry> = emptyList()
    suspend fun addEntry(groupId: String, f: EntryForm) { throw ShellProblem("This cannot be done yet.") }
    suspend fun editEntry(groupId: String, e: HealthEntry, f: EntryForm) { throw ShellProblem("This cannot be done yet.") }
    suspend fun deleteEntry(groupId: String, entryId: String) { throw ShellProblem("This cannot be done yet.") }
    /** Private water and sleep goals; never fails the screen. */
    suspend fun goals(groupId: String): List<HealthGoal> = emptyList()
    suspend fun setGoal(groupId: String, kind: HealthGoal.Kind, target: String, unit: String) { throw ShellProblem("This cannot be done yet.") }
    suspend fun clearGoal(groupId: String, kind: HealthGoal.Kind) { throw ShellProblem("This cannot be done yet.") }
    suspend fun visits(groupId: String): List<HealthAppointment> = emptyList()
    suspend fun addVisit(groupId: String, f: VisitForm) { throw ShellProblem("This cannot be done yet.") }
    suspend fun editVisit(groupId: String, a: HealthAppointment, f: VisitForm) { throw ShellProblem("This cannot be done yet.") }
    suspend fun markVisit(groupId: String, a: HealthAppointment, done: Boolean) { throw ShellProblem("This cannot be done yet.") }
    suspend fun deleteVisit(groupId: String, id: String) { throw ShellProblem("This cannot be done yet.") }
    suspend fun illnesses(groupId: String): List<HealthIllness> = emptyList()
    /** Recent readings and doses of the person's own, to tie to an episode; never fails the screen. */
    suspend fun linkOptions(groupId: String): List<HealthIllnessLink> = emptyList()
    suspend fun addIllness(groupId: String, f: IllnessForm) { throw ShellProblem("This cannot be done yet.") }
    suspend fun editIllness(groupId: String, i: HealthIllness, f: IllnessForm) { throw ShellProblem("This cannot be done yet.") }
    suspend fun deleteIllness(groupId: String, id: String) { throw ShellProblem("This cannot be done yet.") }
    suspend fun medicines(groupId: String): List<HealthMedicine> = emptyList()
    suspend fun addMedicine(groupId: String, f: MedicineForm, gapMinutes: Int) { throw ShellProblem("This cannot be done yet.") }
    suspend fun editMedicine(groupId: String, m: HealthMedicine, f: MedicineForm, gapMinutes: Int) { throw ShellProblem("This cannot be done yet.") }
    suspend fun deleteMedicine(groupId: String, id: String) { throw ShellProblem("This cannot be done yet.") }
    suspend fun doses(groupId: String, medicineId: String): List<HealthDose> = emptyList()
    /** Returns the server's warning when another dose is nearer than the gap the person set; the dose is kept either way. */
    suspend fun addDose(groupId: String, m: HealthMedicine, f: DoseForm): String? { throw ShellProblem("This cannot be done yet.") }
    suspend fun deleteDose(groupId: String, doseId: String) { throw ShellProblem("This cannot be done yet.") }
    suspend fun conditions(groupId: String): List<HealthCondition> = emptyList()
    suspend fun addCondition(groupId: String, f: ConditionForm) { throw ShellProblem("This cannot be done yet.") }
    suspend fun editCondition(groupId: String, c: HealthCondition, f: ConditionForm) { throw ShellProblem("This cannot be done yet.") }
    suspend fun deleteCondition(groupId: String, id: String) { throw ShellProblem("This cannot be done yet.") }
    suspend fun people(groupId: String): List<CarePerson> = emptyList()
    suspend fun care(groupId: String): List<HealthCareGrant> = emptyList()
    /** [own] is true when the person names a carer for their own records; otherwise a Group Admin names one for a younger child. */
    suspend fun nameCarer(groupId: String, f: CareForm, own: Boolean) { throw ShellProblem("This cannot be done yet.") }
    suspend fun endCare(groupId: String, grantId: String) { throw ShellProblem("This cannot be done yet.") }
    suspend fun careRecords(groupId: String, subject: String): HealthCareRecords { throw ShellProblem("This cannot be done yet.") }
    suspend fun careDose(groupId: String, subject: String, medicineId: String, skipped: Boolean, note: String): String? { throw ShellProblem("This cannot be done yet.") }
    suspend fun careVisit(groupId: String, subject: String, title: String, day: String, notes: String) { throw ShellProblem("This cannot be done yet.") }
    suspend fun careIllness(groupId: String, subject: String, title: String, started: String, text: String) { throw ShellProblem("This cannot be done yet.") }
    suspend fun careTakeBackVisit(groupId: String, id: String) { throw ShellProblem("This cannot be done yet.") }
    suspend fun careTakeBackIllness(groupId: String, id: String) { throw ShellProblem("This cannot be done yet.") }
}

object NoHealthBackend : HealthBackend

/** The entry form as typed. Times are local wall-clock "yyyy-MM-dd HH:mm" until saved. */
data class EntryForm(
    val kind: HealthEntry.Kind = HealthEntry.Kind.measure,
    val metric: String = "weight",
    val custom: String = "",
    val value: String = "",
    val unit: String = "kg",
    val at: String = "",
    val began: String = "",
    val quality: Int? = null,
    val nap: Boolean = false,
    val note: String = "",
    val estimated: Boolean = false,
)

class ApiHealthBackend(baseUrl: String, client: Call.Factory = Hardened.client, private val zone: () -> ZoneId = { ZoneId.systemDefault() }) : HealthBackend {
    private val api = HealthApi(baseUrl, client)
    private val groups = GroupsApi(baseUrl, client)

    private fun iso(local: String): String? = WallTime.parse(local, false)?.atZone(zone())?.toInstant()?.toString()

    override suspend fun entries(groupId: String) = guarded { api.listHealthEntries(groupId, limit = 500).propertyEntries }
    override suspend fun addEntry(groupId: String, f: EntryForm) {
        val at = iso(f.at) ?: throw ShellProblem("Enter when it was, for example 2026-12-24 08:30.")
        val src = if (f.estimated) AddHealthEntryRequest.Source.estimated else AddHealthEntryRequest.Source.manual
        val req = when (f.kind) {
            HealthEntry.Kind.measure -> AddHealthEntryRequest(kind = AddHealthEntryRequest.Kind.measure, changeId = newChangeId(), metric = if (f.metric == "custom") f.custom.trim() else f.metric, value = f.value.trim(), unit = f.unit.trim(), at = at, source = src, note = f.note.trim())
            HealthEntry.Kind.water -> AddHealthEntryRequest(kind = AddHealthEntryRequest.Kind.water, changeId = newChangeId(), value = f.value.trim(), unit = f.unit.trim(), at = at, source = src, note = f.note.trim())
            else -> AddHealthEntryRequest(kind = AddHealthEntryRequest.Kind.sleep, changeId = newChangeId(), at = at, startedAt = iso(f.began) ?: throw ShellProblem("Enter when the sleep began."), quality = f.quality, nap = f.nap, source = src, note = f.note.trim())
        }
        guarded { api.addHealthEntry(groupId, req) }
    }
    override suspend fun editEntry(groupId: String, e: HealthEntry, f: EntryForm) {
        val at = iso(f.at) ?: throw ShellProblem("Enter when it was, for example 2026-12-24 08:30.")
        val src = if (f.estimated) EditHealthEntryRequest.Source.estimated else EditHealthEntryRequest.Source.manual
        val req = when (f.kind) {
            HealthEntry.Kind.measure -> EditHealthEntryRequest(baseRevision = e.revision, changeId = newChangeId(), metric = if (f.metric == "custom") f.custom.trim() else f.metric, value = f.value.trim(), unit = f.unit.trim(), at = at, source = src, note = f.note.trim())
            HealthEntry.Kind.water -> EditHealthEntryRequest(baseRevision = e.revision, changeId = newChangeId(), value = f.value.trim(), unit = f.unit.trim(), at = at, source = src, note = f.note.trim())
            else -> EditHealthEntryRequest(baseRevision = e.revision, changeId = newChangeId(), at = at, startedAt = iso(f.began) ?: throw ShellProblem("Enter when the sleep began."), quality = f.quality, nap = f.nap, source = src, note = f.note.trim())
        }
        guarded { api.editHealthEntry(groupId, e.id, req) }
    }
    override suspend fun deleteEntry(groupId: String, entryId: String) { guarded { api.deleteHealthEntry(groupId, entryId) } }

    override suspend fun goals(groupId: String) = guarded { api.listHealthGoals(groupId).goals }
    override suspend fun setGoal(groupId: String, kind: HealthGoal.Kind, target: String, unit: String) {
        val k = HealthApi.KindSetHealthGoal.entries.first { it.value == kind.value }
        guarded { api.setHealthGoal(groupId, k, SetHealthGoalRequest(target.trim(), unit.trim().ifEmpty { null })) }
    }
    override suspend fun clearGoal(groupId: String, kind: HealthGoal.Kind) {
        val k = HealthApi.KindClearHealthGoal.entries.first { it.value == kind.value }
        guarded { api.clearHealthGoal(groupId, k) }
    }
    override suspend fun visits(groupId: String) = guarded { api.listHealthAppointments(groupId).appointments }
    override suspend fun addVisit(groupId: String, f: VisitForm) {
        guarded { api.addHealthAppointment(groupId, AddHealthAppointmentRequest(title = f.title.trim(), changeId = newChangeId(), day = f.day, questions = f.questions.map { it.trim() }.filter { it.isNotEmpty() }, notes = f.notes.trim(), followUp = f.followUp.ifEmpty { null })) }
    }
    override suspend fun editVisit(groupId: String, a: HealthAppointment, f: VisitForm) {
        guarded { api.editHealthAppointment(groupId, a.id, EditHealthAppointmentRequest(baseRevision = a.revision, changeId = newChangeId(), title = f.title.trim(), day = f.day, questions = f.questions.map { it.trim() }.filter { it.isNotEmpty() }, notes = f.notes.trim(), followUp = f.followUp)) }
    }
    override suspend fun markVisit(groupId: String, a: HealthAppointment, done: Boolean) {
        guarded { api.editHealthAppointment(groupId, a.id, EditHealthAppointmentRequest(baseRevision = a.revision, changeId = newChangeId(), done = done)) }
    }
    override suspend fun deleteVisit(groupId: String, id: String) { guarded { api.deleteHealthAppointment(groupId, id) } }
    override suspend fun illnesses(groupId: String) = guarded { api.listHealthIllnesss(groupId).illnesses }
    override suspend fun linkOptions(groupId: String): List<HealthIllnessLink> {
        val out = mutableListOf<HealthIllnessLink>()
        val reads = guarded { api.listHealthEntries(groupId, HealthApi.KindListHealthEntries.measure, limit = 30).propertyEntries }
        for (e in reads) out += HealthIllnessLink(e.id, HealthIllnessLink.Kind.reading, e.at.take(10), "${(e.metric ?: "").replace('_', ' ')} ${e.value} ${e.unit}".trim())
        for (m in guarded { api.listHealthMedicines(groupId).medicines }.take(10)) {
            for (d in guarded { api.listHealthDoses(groupId, m.id).doses }.take(10)) out += HealthIllnessLink(d.id, HealthIllnessLink.Kind.dose, d.at.take(10), "${m.name}, ${d.outcome.value}")
        }
        return out
    }
    override suspend fun addIllness(groupId: String, f: IllnessForm) {
        guarded { api.addHealthIllness(groupId, AddHealthIllnessRequest(title = f.title.trim(), started = f.started, changeId = newChangeId(), ended = f.ended, log = f.log.filter { it.text.isNotBlank() }, links = f.links.ifEmpty { null })) }
    }
    override suspend fun editIllness(groupId: String, i: HealthIllness, f: IllnessForm) {
        guarded { api.editHealthIllness(groupId, i.id, EditHealthIllnessRequest(baseRevision = i.revision, changeId = newChangeId(), title = f.title.trim(), started = f.started, ended = f.ended, log = f.log.filter { it.text.isNotBlank() }, links = f.links)) }
    }
    override suspend fun deleteIllness(groupId: String, id: String) { guarded { api.deleteHealthIllness(groupId, id) } }

    override suspend fun medicines(groupId: String) = guarded { api.listHealthMedicines(groupId).medicines }
    override suspend fun addMedicine(groupId: String, f: MedicineForm, gapMinutes: Int) {
        guarded { api.addHealthMedicine(groupId, AddHealthMedicineRequest(name = f.name.trim(), changeId = newChangeId(), dose = f.dose.trim(), note = f.note.trim(), minGapMinutes = gapMinutes, refillOn = f.refillOn, stoppedOn = f.stoppedOn)) }
    }
    override suspend fun editMedicine(groupId: String, m: HealthMedicine, f: MedicineForm, gapMinutes: Int) {
        guarded { api.editHealthMedicine(groupId, m.id, EditHealthMedicineRequest(baseRevision = m.revision, changeId = newChangeId(), name = f.name.trim(), dose = f.dose.trim(), note = f.note.trim(), minGapMinutes = gapMinutes, refillOn = f.refillOn, stoppedOn = f.stoppedOn)) }
    }
    override suspend fun deleteMedicine(groupId: String, id: String) { guarded { api.deleteHealthMedicine(groupId, id) } }
    override suspend fun doses(groupId: String, medicineId: String) = guarded { api.listHealthDoses(groupId, medicineId).doses }
    override suspend fun addDose(groupId: String, m: HealthMedicine, f: DoseForm): String? {
        val at = iso(f.at) ?: throw ShellProblem("Enter when it was, for example 2026-12-24 08:30.")
        val outcome = if (f.skipped) AddHealthDoseRequest.Outcome.skipped else AddHealthDoseRequest.Outcome.taken
        return guarded { api.addHealthDose(groupId, m.id, AddHealthDoseRequest(changeId = newChangeId(), at = at, outcome = outcome, note = f.note.trim().ifEmpty { null })) }.warning
    }
    override suspend fun deleteDose(groupId: String, doseId: String) { guarded { api.deleteHealthDose(groupId, doseId) } }
    override suspend fun conditions(groupId: String) = guarded { api.listHealthConditions(groupId).conditions }
    override suspend fun addCondition(groupId: String, f: ConditionForm) {
        val kind = if (f.allergy) AddHealthConditionRequest.Kind.allergy else AddHealthConditionRequest.Kind.condition
        guarded { api.addHealthCondition(groupId, AddHealthConditionRequest(kind = kind, name = f.name.trim(), changeId = newChangeId(), detail = f.detail.trim(), since = f.since, endedOn = f.endedOn)) }
    }
    override suspend fun editCondition(groupId: String, c: HealthCondition, f: ConditionForm) {
        guarded { api.editHealthCondition(groupId, c.id, EditHealthConditionRequest(baseRevision = c.revision, changeId = newChangeId(), name = f.name.trim(), detail = f.detail.trim(), since = f.since, endedOn = f.endedOn)) }
    }
    override suspend fun deleteCondition(groupId: String, id: String) { guarded { api.deleteHealthCondition(groupId, id) } }

    override suspend fun people(groupId: String) = guarded { groups.listMembers(groupId).members.filter { !it.suspended }.map { CarePerson(it.membershipId, it.displayName) } }
    override suspend fun care(groupId: String) = guarded { api.listHealthCare(groupId).grants }
    override suspend fun nameCarer(groupId: String, f: CareForm, own: Boolean) {
        val sections = CareWords.allSections.filter { it in f.sections }.map { s -> NameHealthCarerRequest.Sections.entries.first { it.value == s } }
        val req = NameHealthCarerRequest(
            carer = f.carer, subject = if (own) null else f.forWho, sections = sections, endsOn = f.endsOn.ifEmpty { null },
            logDoses = if (f.logDoses && "medicines" in f.sections) true else null,
            readEpisodes = if (f.readEpisodes) true else null, addEpisodes = if (f.readEpisodes && f.addEpisodes) true else null,
        )
        guarded { api.nameHealthCarer(groupId, req) }
    }
    override suspend fun endCare(groupId: String, grantId: String) { guarded { api.endHealthCare(groupId, grantId) } }
    override suspend fun careRecords(groupId: String, subject: String) = guarded { api.readHealthCareRecords(groupId, subject) }
    override suspend fun careDose(groupId: String, subject: String, medicineId: String, skipped: Boolean, note: String): String? {
        val outcome = if (skipped) AddHealthDoseRequest.Outcome.skipped else AddHealthDoseRequest.Outcome.taken
        return guarded { api.addHealthCareDose(groupId, subject, medicineId, AddHealthDoseRequest(changeId = newChangeId(), outcome = outcome, note = note.trim().ifEmpty { null })) }.warning
    }
    override suspend fun careVisit(groupId: String, subject: String, title: String, day: String, notes: String) {
        guarded { api.addHealthCareAppointment(groupId, subject, AddHealthAppointmentRequest(title = title, changeId = newChangeId(), day = day.ifEmpty { null }, notes = notes.ifEmpty { null })) }
    }
    override suspend fun careIllness(groupId: String, subject: String, title: String, started: String, text: String) {
        val log = if (text.isEmpty()) null else listOf(HealthIllnessLine(day = started, text = text))
        guarded { api.addHealthCareIllness(groupId, subject, AddHealthIllnessRequest(title = title, started = started, changeId = newChangeId(), log = log)) }
    }
    override suspend fun careTakeBackVisit(groupId: String, id: String) { guarded { api.deleteHealthCareAppointment(groupId, id) } }
    override suspend fun careTakeBackIllness(groupId: String, id: String) { guarded { api.deleteHealthCareIllness(groupId, id) } }

    private suspend fun <T> guarded(block: suspend () -> T): T = try {
        block()
    } catch (e: IOException) {
        throw ShellProblem("Cannot reach the server. Check the connection and try again.", offline = true)
    } catch (e: ClientException) {
        throw if (e.statusCode == 401) ShellProblem("You were signed out. Sign in again.", signedOut = true) else ShellProblem(ApiProblem.message(e), conflict = e.statusCode == 409)
    }
}

enum class EntryFilter(val label: String) { All("Everything"), Measures("Measurements"), Water("Water"), Sleep("Sleep") }

data class HealthState(
    val loaded: Boolean = false,
    val entries: List<HealthEntry> = emptyList(),
    val filter: EntryFilter = EntryFilter.All,
    val goals: List<HealthGoal> = emptyList(),
    val goalError: String = "",
    val editing: HealthEntry? = null,
    /** Null when the form is closed. */
    val form: EntryForm? = null,
    val busy: String = "",
    val error: String = "",
) {
    val shown: List<HealthEntry> get() = when (filter) {
        EntryFilter.All -> entries
        EntryFilter.Measures -> entries.filter { it.kind == HealthEntry.Kind.measure }
        EntryFilter.Water -> entries.filter { it.kind == HealthEntry.Kind.water }
        EntryFilter.Sleep -> entries.filter { it.kind == HealthEntry.Kind.sleep }
    }
}

/** Health: a person's own measurements, water and sleep. Behaviour only; the screen shows [state] and calls these. */
class HealthModel(
    private val backend: () -> HealthBackend?,
    private val scope: CoroutineScope,
    private val onSignedOut: () -> Unit = {},
    private val clock: () -> Instant = Instant::now,
    private val zone: ZoneId = ZoneId.systemDefault(),
) {
    /** Visit notes and illness episodes sit beside the log and open and clear with it. */
    val visits = VisitNotesModel(backend, scope, onSignedOut)
    val illness = IllnessModel(backend, scope, onSignedOut, clock, zone)
    val medicines = MedicinesModel(backend, scope, onSignedOut, clock, zone)
    val conditions = ConditionsModel(backend, scope, onSignedOut)
    val care = CareModel(backend, scope, onSignedOut, clock, zone)
    private val _state = MutableStateFlow(HealthState())
    val state: StateFlow<HealthState> = _state
    private var groupId: String? = null

    fun open(groupId: String, membershipId: String = "") {
        if (this.groupId != groupId) _state.value = HealthState()
        this.groupId = groupId
        visits.open(groupId)
        illness.open(groupId)
        medicines.open(groupId)
        conditions.open(groupId)
        care.open(groupId, membershipId)
        reload()
    }
    fun clear() { groupId = null; _state.value = HealthState(); visits.clear(); illness.clear(); medicines.clear(); conditions.clear(); care.clear() }
    fun reload() { scope.launch { load() } }

    private fun fail(e: ShellProblem, fallback: String) {
        if (e.signedOut) onSignedOut()
        _state.update { it.copy(busy = "", loaded = true, error = e.message ?: fallback) }
    }

    private suspend fun load() {
        val g = groupId ?: return
        val b = backend() ?: return
        try {
            val list = b.entries(g)
            val goals = runCatching { b.goals(g) }.getOrDefault(emptyList())
            _state.update { it.copy(loaded = true, entries = list, goals = goals, error = "") }
        } catch (e: ShellProblem) {
            fail(e, "Could not load your entries.")
        }
    }

    fun filter(f: EntryFilter) = _state.update { it.copy(filter = f) }

    /** Saves a private goal for water or sleep. A bad figure is refused by the server and its words are shown. */
    fun saveGoal(kind: HealthGoal.Kind, target: String, unit: String) = goal("Could not save your goal.") { b, g -> b.setGoal(g, kind, target, unit) }
    fun clearGoal(kind: HealthGoal.Kind) = goal("Could not clear your goal.") { b, g -> b.clearGoal(g, kind) }

    private fun goal(fallback: String, call: suspend (HealthBackend, String) -> Unit) {
        val g = groupId ?: return
        _state.update { it.copy(goalError = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                call(b, g)
                _state.update { it.copy(goals = runCatching { b.goals(g) }.getOrDefault(it.goals)) }
            } catch (x: ShellProblem) {
                if (x.signedOut) onSignedOut()
                _state.update { it.copy(goalError = x.message ?: fallback) }
            }
        }
    }

    private fun nowLocal() = WallTime.format(clock().atZone(zone).toLocalDateTime(), false)

    fun startAdd() = _state.update { it.copy(editing = null, form = EntryForm(at = nowLocal()), error = "") }

    fun startEdit(e: HealthEntry) {
        fun local(iso: String?) = iso?.let { runCatching { WallTime.format(Instant.parse(it).atZone(zone).toLocalDateTime(), false) }.getOrNull() }.orEmpty()
        val known = HealthWords.metrics.any { it.id == e.metric }
        val form = EntryForm(
            kind = e.kind, metric = if (known || e.metric == null) (e.metric ?: "weight") else "custom", custom = if (!known && e.metric != null) e.metric!! else "",
            value = e.value, unit = e.unit, at = local(e.at), began = local(e.startedAt), quality = e.quality, nap = e.nap == true, note = e.note.orEmpty(),
            estimated = e.source == HealthEntry.Source.estimated,
        )
        _state.update { it.copy(editing = e, form = form, error = "") }
    }
    fun close() = _state.update { it.copy(form = null, editing = null, error = "") }
    fun edit(f: EntryForm) = _state.update { it.copy(form = f) }

    /** Picking what the entry is also picks a unit that fits, unless an entry is being changed. */
    fun pickKind(k: HealthEntry.Kind) = _state.update { s ->
        val f = s.form ?: return@update s
        if (s.editing != null) return@update s.copy(form = f.copy(kind = k))
        val unit = when (k) {
            HealthEntry.Kind.water -> HealthWords.waterUnits.first()
            HealthEntry.Kind.measure -> HealthWords.metrics.firstOrNull { it.id == f.metric }?.units?.first().orEmpty()
            else -> ""
        }
        s.copy(form = f.copy(kind = k, unit = unit))
    }
    fun pickMetric(id: String) = _state.update { s ->
        val f = s.form ?: return@update s
        val unit = if (s.editing == null) HealthWords.metrics.firstOrNull { it.id == id }?.units?.first() ?: f.unit else f.unit
        s.copy(form = f.copy(metric = id, unit = unit))
    }

    fun save() {
        val g = groupId ?: return
        val s = _state.value
        val f = s.form ?: return
        if (f.kind != HealthEntry.Kind.sleep && f.value.isBlank()) return
        _state.update { it.copy(busy = "save", error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                val e = s.editing
                if (e != null) b.editEntry(g, e, f) else b.addEntry(g, f)
                _state.update { it.copy(busy = "", form = null, editing = null) }
                load()
            } catch (x: ShellProblem) {
                fail(x, "Could not save that entry.")
            }
        }
    }

    fun delete(e: HealthEntry) {
        val g = groupId ?: return
        _state.update { it.copy(busy = "d${e.id}", error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                b.deleteEntry(g, e.id)
                _state.update { it.copy(busy = "") }
                load()
            } catch (x: ShellProblem) {
                fail(x, "Could not delete that entry.")
            }
        }
    }
}
