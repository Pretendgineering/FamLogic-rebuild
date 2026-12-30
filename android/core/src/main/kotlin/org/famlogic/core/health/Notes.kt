package org.famlogic.core.health

import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.famlogic.core.api.models.HealthAppointment
import org.famlogic.core.api.models.HealthIllness
import org.famlogic.core.api.models.HealthIllnessLink
import org.famlogic.core.api.models.HealthIllnessLine
import org.famlogic.core.session.ShellProblem

/** A visit note as typed: what the visit is, the day if known, questions to ask, and notes. */
data class VisitForm(val title: String = "", val day: String = "", val notes: String = "", val questions: List<String> = listOf(""), val followUp: String = "")

data class VisitState(
    val loaded: Boolean = false,
    val items: List<HealthAppointment> = emptyList(),
    val editing: HealthAppointment? = null,
    /** Null when the form is closed. */
    val form: VisitForm? = null,
    val busy: String = "",
    val error: String = "",
)

/** Visit notes: private to the person and to any carer they let read them. Nothing here goes on the calendar. */
class VisitNotesModel(
    private val backend: () -> HealthBackend?,
    private val scope: CoroutineScope,
    private val onSignedOut: () -> Unit = {},
) {
    private val _state = MutableStateFlow(VisitState())
    val state: StateFlow<VisitState> = _state
    private var groupId: String? = null

    fun open(groupId: String) {
        if (this.groupId != groupId) _state.value = VisitState()
        this.groupId = groupId
        reload()
    }
    fun clear() { groupId = null; _state.value = VisitState() }
    fun reload() { scope.launch { load() } }

    private fun fail(e: ShellProblem, fallback: String) {
        if (e.signedOut) onSignedOut()
        _state.update { it.copy(busy = "", loaded = true, error = e.message ?: fallback) }
    }

    private suspend fun load() {
        val g = groupId ?: return
        val b = backend() ?: return
        try {
            val list = b.visits(g)
            _state.update { it.copy(loaded = true, items = list, error = "") }
        } catch (e: ShellProblem) {
            fail(e, "Could not load your visit notes.")
        }
    }

    fun startAdd() = _state.update { it.copy(editing = null, form = VisitForm(), error = "") }
    fun startEdit(a: HealthAppointment) = _state.update {
        it.copy(editing = a, form = VisitForm(a.title, a.day, a.notes, a.questions.ifEmpty { listOf("") }, a.followUp.orEmpty()), error = "")
    }
    fun close() = _state.update { it.copy(form = null, editing = null, error = "") }
    fun edit(f: VisitForm) = _state.update { it.copy(form = f) }
    fun addQuestion() = _state.update { s -> s.form?.let { s.copy(form = it.copy(questions = it.questions + "")) } ?: s }
    fun removeQuestion(i: Int) = _state.update { s ->
        val f = s.form ?: return@update s
        val left = f.questions.filterIndexed { k, _ -> k != i }
        s.copy(form = f.copy(questions = left.ifEmpty { listOf("") }))
    }

    fun save() {
        val g = groupId ?: return
        val s = _state.value
        val f = s.form ?: return
        if (f.title.isBlank()) return
        _state.update { it.copy(busy = "save", error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                val e = s.editing
                if (e != null) b.editVisit(g, e, f) else b.addVisit(g, f)
                _state.update { it.copy(busy = "", form = null, editing = null) }
                load()
            } catch (x: ShellProblem) {
                fail(x, "Could not save that visit note.")
            }
        }
    }

    fun toggleDone(a: HealthAppointment) {
        val g = groupId ?: return
        _state.update { it.copy(busy = "t${a.id}", error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                b.markVisit(g, a, !a.done)
                _state.update { it.copy(busy = "") }
                load()
            } catch (x: ShellProblem) {
                fail(x, "Could not change that visit note.")
            }
        }
    }

    fun delete(a: HealthAppointment) {
        val g = groupId ?: return
        _state.update { it.copy(busy = "d${a.id}", error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                b.deleteVisit(g, a.id)
                _state.update { it.copy(busy = "") }
                load()
            } catch (x: ShellProblem) {
                fail(x, "Could not delete that visit note.")
            }
        }
    }
}

/** An illness episode as typed: what it was, the day it began and ended (empty while it goes on), and short dated notes. */
data class IllnessForm(val title: String = "", val started: String = "", val ended: String = "", val log: List<HealthIllnessLine> = emptyList(), val links: List<String> = emptyList())

data class IllnessState(
    val loaded: Boolean = false,
    val items: List<HealthIllness> = emptyList(),
    val editing: HealthIllness? = null,
    val form: IllnessForm? = null,
    /** Recent readings and doses that can be tied to the episode, with those already tied. */
    val options: List<HealthIllnessLink> = emptyList(),
    val busy: String = "",
    val error: String = "",
)

/** Illness episodes, in the person's own words. Private to them and to any carer they let read them. */
class IllnessModel(
    private val backend: () -> HealthBackend?,
    private val scope: CoroutineScope,
    private val onSignedOut: () -> Unit = {},
    private val clock: () -> Instant = Instant::now,
    private val zone: ZoneId = ZoneId.systemDefault(),
) {
    private val _state = MutableStateFlow(IllnessState())
    val state: StateFlow<IllnessState> = _state
    private var groupId: String? = null

    fun open(groupId: String) {
        if (this.groupId != groupId) _state.value = IllnessState()
        this.groupId = groupId
        reload()
    }
    fun clear() { groupId = null; _state.value = IllnessState() }
    fun reload() { scope.launch { load() } }

    private fun today() = clock().atZone(zone).toLocalDate().toString()

    private fun fail(e: ShellProblem, fallback: String) {
        if (e.signedOut) onSignedOut()
        _state.update { it.copy(busy = "", loaded = true, error = e.message ?: fallback) }
    }

    private suspend fun load() {
        val g = groupId ?: return
        val b = backend() ?: return
        try {
            val list = b.illnesses(g)
            _state.update { it.copy(loaded = true, items = list, error = "") }
        } catch (e: ShellProblem) {
            fail(e, "Could not load your illness episodes.")
        }
    }

    fun startAdd() { _state.update { it.copy(editing = null, form = IllnessForm(started = today()), options = emptyList(), error = "") }; loadOptions(null) }
    fun startEdit(i: HealthIllness) {
        _state.update { it.copy(editing = i, form = IllnessForm(i.title, i.started, i.ended, i.log.map { l -> l.copy() }, i.links.orEmpty()), options = emptyList(), error = "") }
        loadOptions(i)
    }

    /** The person's own recent readings and doses, so they can be tied to the episode instead of typed again. A convenience: saving works without it. */
    private fun loadOptions(i: HealthIllness?) {
        val g = groupId ?: return
        scope.launch {
            val b = backend() ?: return@launch
            val found = runCatching { b.linkOptions(g) }.getOrDefault(emptyList())
            val all = found + i?.linked.orEmpty().filter { l -> found.none { it.id == l.id } }
            _state.update { s -> if (s.form == null) s else s.copy(options = all.sortedByDescending { it.day }) }
        }
    }
    fun toggleLink(id: String) = _state.update { s ->
        s.form?.let { f -> s.copy(form = f.copy(links = if (id in f.links) f.links - id else f.links + id)) } ?: s
    }
    fun close() = _state.update { it.copy(form = null, editing = null, error = "") }
    fun edit(f: IllnessForm) = _state.update { it.copy(form = f) }
    fun addNote() = _state.update { s -> s.form?.let { s.copy(form = it.copy(log = it.log + HealthIllnessLine(day = today(), text = ""))) } ?: s }
    fun removeNote(i: Int) = _state.update { s -> s.form?.let { s.copy(form = it.copy(log = it.log.filterIndexed { k, _ -> k != i })) } ?: s }
    fun changeNote(i: Int, line: HealthIllnessLine) = _state.update { s ->
        s.form?.let { s.copy(form = it.copy(log = it.log.mapIndexed { k, l -> if (k == i) line else l })) } ?: s
    }

    fun save() {
        val g = groupId ?: return
        val s = _state.value
        val f = s.form ?: return
        if (f.title.isBlank() || f.started.isBlank()) return
        _state.update { it.copy(busy = "save", error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                val e = s.editing
                if (e != null) b.editIllness(g, e, f) else b.addIllness(g, f)
                _state.update { it.copy(busy = "", form = null, editing = null) }
                load()
            } catch (x: ShellProblem) {
                fail(x, "Could not save that episode.")
            }
        }
    }

    fun delete(i: HealthIllness) {
        val g = groupId ?: return
        _state.update { it.copy(busy = "d${i.id}", error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                b.deleteIllness(g, i.id)
                _state.update { it.copy(busy = "") }
                load()
            } catch (x: ShellProblem) {
                fail(x, "Could not delete that episode.")
            }
        }
    }
}
