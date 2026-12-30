package org.famlogic.core.health

import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.famlogic.core.api.models.HealthCareGrant
import org.famlogic.core.api.models.HealthCareRecords
import org.famlogic.core.api.models.HealthMedicine
import org.famlogic.core.session.ShellProblem

/** A person in the group, for choosing a carer and for naming who wrote something. */
data class CarePerson(val id: String, val name: String)

object CareWords {
    val allSections = listOf("measure", "water", "sleep", "medicines", "conditions")
    private val labels = mapOf("measure" to "measurements", "water" to "water", "sleep" to "sleep", "medicines" to "medicines", "conditions" to "allergies and conditions")
    fun label(section: String) = labels[section] ?: section

    /** "medicines", "water and sleep", "measurements, water and sleep", or "everything". */
    fun sectionWords(sections: List<String>): String {
        if (allSections.all { it in sections }) return "everything"
        val names = allSections.filter { it in sections }.map(::label)
        return if (names.size <= 1) names.joinToString("") else "${names.dropLast(1).joinToString(", ")} and ${names.last()}"
    }

    /** What a grant lets the carer do beyond reading the chosen sections. */
    fun endWords(g: HealthCareGrant): String =
        (if (!g.endsOn.isNullOrEmpty()) " until ${g.endsOn}" else "") +
            (if (g.logDoses == true) ", and can record doses" else "") +
            (if (g.readEpisodes == true) (if (g.addEpisodes == true) ", and can read and add visit notes and illness episodes" else ", and can read visit notes and illness episodes") else "")

    /** The line that says who can read a person's records, shown before they add anything. */
    fun whoReads(mine: List<HealthCareGrant>, nameOf: (String) -> String): List<String> =
        if (mine.isEmpty()) listOf("Only you can read your health records. No one else, a Group Admin included.")
        else mine.map { "${nameOf(it.carer)} can read your ${sectionWords(it.sections.map { s -> s.value })}${if (!it.endsOn.isNullOrEmpty()) " until ${it.endsOn}" else ""}." }
}

/** Naming a carer as typed. [forWho] is the membership whose records these are; the person's own when they name for themselves. */
data class CareForm(
    val forWho: String = "",
    val carer: String = "",
    val sections: Set<String> = CareWords.allSections.toSet(),
    val endsOn: String = "",
    val logDoses: Boolean = false,
    val readEpisodes: Boolean = false,
    val addEpisodes: Boolean = false,
)

data class CareState(
    val loaded: Boolean = false,
    val me: String = "",
    val grants: List<HealthCareGrant> = emptyList(),
    val people: List<CarePerson> = emptyList(),
    val form: CareForm? = null,
    /** A person's records a carer is reading. */
    val reading: CareReading? = null,
    val giving: HealthMedicine? = null,
    val doseSkipped: Boolean = false,
    val doseNote: String = "",
    val warning: String = "",
    /** "visit" or "episode" while a carer is adding one. */
    val noteKind: String = "",
    val noteTitle: String = "",
    val noteDay: String = "",
    val noteText: String = "",
    val busy: String = "",
    val error: String = "",
) {
    fun nameOf(id: String) = people.firstOrNull { it.id == id }?.name ?: if (id == me) "You" else "Someone"
    val mine get() = grants.filter { it.mine }
    val others get() = grants.filter { !it.mine && it.carer != me }
    val iCare get() = grants.filter { it.carer == me }
}

data class CareReading(val who: String, val subject: String, val data: HealthCareRecords)

/** Who can read a person's health records, and a carer's read-only view. The server decides who may name and end carers. */
class CareModel(
    private val backend: () -> HealthBackend?,
    private val scope: CoroutineScope,
    private val onSignedOut: () -> Unit = {},
    private val clock: () -> Instant = Instant::now,
    private val zone: ZoneId = ZoneId.systemDefault(),
) {
    private val _state = MutableStateFlow(CareState())
    val state: StateFlow<CareState> = _state
    private var groupId: String? = null

    fun open(groupId: String, me: String = "") {
        if (this.groupId != groupId) _state.value = CareState()
        this.groupId = groupId
        _state.update { it.copy(me = me) }
        reload()
    }
    fun clear() { groupId = null; _state.value = CareState() }
    fun reload() { scope.launch { load() } }

    private fun fail(e: ShellProblem, fallback: String) {
        if (e.signedOut) onSignedOut()
        _state.update { it.copy(busy = "", loaded = true, error = e.message ?: fallback) }
    }

    private suspend fun load() {
        val g = groupId ?: return
        val b = backend() ?: return
        try {
            val list = b.care(g)
            val people = runCatching { b.people(g) }.getOrDefault(_state.value.people)
            _state.update { it.copy(loaded = true, grants = list, people = people, error = "") }
        } catch (e: ShellProblem) {
            fail(e, "Could not load who can read health records.")
        }
    }

    fun startName() = _state.update { it.copy(form = CareForm(forWho = it.me), error = "") }
    fun close() = _state.update { it.copy(form = null, error = "") }
    fun edit(f: CareForm) = _state.update { it.copy(form = f) }

    /** Choosing whose records these are. A younger child's carers start with both episode switches on, because a Group Admin names them and the child cannot end it. */
    fun chooseSubject(id: String) = _state.update { s ->
        val f = s.form ?: return@update s
        val other = id != s.me
        s.copy(form = f.copy(forWho = id, carer = if (f.carer == id) "" else f.carer, readEpisodes = other, addEpisodes = other))
    }
    fun toggleSection(section: String) = _state.update { s ->
        val f = s.form ?: return@update s
        val left = if (section in f.sections) f.sections - section else f.sections + section
        s.copy(form = f.copy(sections = left, logDoses = f.logDoses && "medicines" in left))
    }
    fun everything() = _state.update { s -> s.form?.let { s.copy(form = it.copy(sections = CareWords.allSections.toSet())) } ?: s }
    fun setReadEpisodes(on: Boolean) = _state.update { s -> s.form?.let { s.copy(form = it.copy(readEpisodes = on, addEpisodes = it.addEpisodes && on)) } ?: s }

    fun name() {
        val g = groupId ?: return
        val s = _state.value
        val f = s.form ?: return
        if (f.carer.isEmpty()) return
        _state.update { it.copy(busy = "name", error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                b.nameCarer(g, f, own = f.forWho == s.me || f.forWho.isEmpty())
                _state.update { it.copy(busy = "", form = null) }
                load()
            } catch (x: ShellProblem) {
                fail(x, "Could not name a carer.")
            }
        }
    }

    fun end(grant: HealthCareGrant) {
        val g = groupId ?: return
        _state.update { it.copy(busy = "e${grant.id}", error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                b.endCare(g, grant.id)
                _state.update { it.copy(busy = "") }
                load()
            } catch (x: ShellProblem) {
                fail(x, "Could not end this access.")
            }
        }
    }

    fun read(grant: HealthCareGrant) = readSubject(grant.subject)

    private fun readSubject(subject: String) {
        val g = groupId ?: return
        _state.update { it.copy(busy = "r$subject", error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                val data = b.careRecords(g, subject)
                _state.update { s -> s.copy(busy = "", reading = CareReading(s.nameOf(subject), subject, data)) }
            } catch (x: ShellProblem) {
                fail(x, "Could not read these records.")
            }
        }
    }
    fun closeReading() = _state.update { it.copy(reading = null, giving = null, noteKind = "", warning = "") }

    fun startGive(m: HealthMedicine) = _state.update { it.copy(giving = m, doseSkipped = false, doseNote = "", warning = "") }
    fun editDose(skipped: Boolean, note: String) = _state.update { it.copy(doseSkipped = skipped, doseNote = note.take(500)) }
    fun cancelGive() = _state.update { it.copy(giving = null) }

    fun giveDose() {
        val g = groupId ?: return
        val s = _state.value
        val m = s.giving ?: return
        val r = s.reading ?: return
        _state.update { it.copy(busy = "dose", error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                val warning = b.careDose(g, r.subject, m.id, s.doseSkipped, s.doseNote)
                _state.update { it.copy(busy = "", giving = null, doseNote = "", warning = warning.orEmpty()) }
                refreshReading(r.subject)
            } catch (x: ShellProblem) {
                fail(x, "Could not record this dose.")
            }
        }
    }

    fun startNote(kind: String) = _state.update { it.copy(noteKind = kind, noteTitle = "", noteDay = if (kind == "episode") clock().atZone(zone).toLocalDate().toString() else "", noteText = "") }
    fun editNote(title: String = _state.value.noteTitle, day: String = _state.value.noteDay, text: String = _state.value.noteText) = _state.update { it.copy(noteTitle = title.take(100), noteDay = day, noteText = text.take(2000)) }
    fun cancelNote() = _state.update { it.copy(noteKind = "") }

    fun addNote() {
        val g = groupId ?: return
        val s = _state.value
        val r = s.reading ?: return
        if (s.noteTitle.isBlank() || (s.noteKind == "episode" && s.noteDay.isBlank())) return
        _state.update { it.copy(busy = "note", error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                if (s.noteKind == "visit") b.careVisit(g, r.subject, s.noteTitle.trim(), s.noteDay, s.noteText.trim())
                else b.careIllness(g, r.subject, s.noteTitle.trim(), s.noteDay, s.noteText.trim())
                _state.update { it.copy(busy = "", noteKind = "") }
                refreshReading(r.subject)
            } catch (x: ShellProblem) {
                fail(x, "Could not save this.")
            }
        }
    }

    fun takeBackVisit(id: String) = takeBack { b, g -> b.careTakeBackVisit(g, id) }
    fun takeBackIllness(id: String) = takeBack { b, g -> b.careTakeBackIllness(g, id) }

    private fun takeBack(call: suspend (HealthBackend, String) -> Unit) {
        val g = groupId ?: return
        val r = _state.value.reading ?: return
        _state.update { it.copy(busy = "back", error = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                call(b, g)
                _state.update { it.copy(busy = "") }
                refreshReading(r.subject)
            } catch (x: ShellProblem) {
                fail(x, "Could not take this back.")
            }
        }
    }

    private suspend fun refreshReading(subject: String) {
        val g = groupId ?: return
        val b = backend() ?: return
        try {
            val data = b.careRecords(g, subject)
            _state.update { s -> s.copy(reading = CareReading(s.nameOf(subject), subject, data)) }
        } catch (x: ShellProblem) {
            fail(x, "Could not read these records.")
        }
    }
}
