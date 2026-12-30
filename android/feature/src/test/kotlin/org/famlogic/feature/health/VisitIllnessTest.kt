package org.famlogic.feature.health

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.api.models.HealthAppointment
import org.famlogic.core.api.models.HealthIllness
import org.famlogic.core.api.models.HealthIllnessLine
import org.famlogic.core.health.HealthBackend
import org.famlogic.core.health.HealthModel
import org.famlogic.core.health.IllnessForm
import org.famlogic.core.health.VisitForm
import org.famlogic.core.ui.FamTheme
import org.famlogic.core.ui.UiPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

internal class FakeNotes : HealthBackend {
    val log = mutableListOf<String>()
    var visits = listOf(
        HealthAppointment(id = "v1", revision = 2, title = "Dentist", day = "2027-01-12", questions = listOf("Is the brace needed?"), notes = "Bring the X-ray", done = false, followUp = "2027-01-14"),
        HealthAppointment(id = "v2", revision = 1, title = "Eye test", day = "", questions = emptyList(), notes = "", done = true, by = "m9"),
    )
    var episodes = listOf(
        HealthIllness(id = "i1", revision = 1, title = "Chickenpox", started = "2026-12-01", ended = "", log = listOf(HealthIllnessLine(day = "2026-12-02", text = "Spots on the back"))),
    )
    override suspend fun visits(groupId: String) = visits
    override suspend fun addVisit(groupId: String, f: VisitForm) { log += "add visit [${f.title}] [${f.day}] ${f.questions}" }
    override suspend fun editVisit(groupId: String, a: HealthAppointment, f: VisitForm) { log += "edit visit ${a.id} [${f.title}]" }
    override suspend fun markVisit(groupId: String, a: HealthAppointment, done: Boolean) { log += "mark ${a.id} $done" }
    override suspend fun deleteVisit(groupId: String, id: String) { log += "delete visit $id" }
    override suspend fun illnesses(groupId: String) = episodes
    override suspend fun linkOptions(groupId: String) = listOf(
        org.famlogic.core.api.models.HealthIllnessLink("e1", org.famlogic.core.api.models.HealthIllnessLink.Kind.reading, "2026-12-03", "temperature 38.4 C"),
        org.famlogic.core.api.models.HealthIllnessLink("d1", org.famlogic.core.api.models.HealthIllnessLink.Kind.dose, "2026-12-02", "Ibuprofen, taken"),
    )
    override suspend fun addIllness(groupId: String, f: IllnessForm) { log += "add illness [${f.title}] ${f.started} [${f.ended}] ${f.log.map { it.text }}" }
    override suspend fun editIllness(groupId: String, i: HealthIllness, f: IllnessForm) { log += "edit illness ${i.id} [${f.ended}] links=${f.links}" }
    override suspend fun deleteIllness(groupId: String, id: String) { log += "delete illness $id" }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h3000dp-xxhdpi")
class VisitIllnessTest {
    @get:Rule val rule = createComposeRule()

    private fun show(b: FakeNotes): HealthModel {
        val m = HealthModel({ b }, CoroutineScope(Dispatchers.Unconfined), clock = { Instant.parse("2026-12-24T09:00:00Z") }, zone = ZoneOffset.UTC)
        m.open("g1")
        rule.setContent { FamTheme(UiPrefs()) { Column(Modifier.padding(16.dp)) { HealthCard(m) } } }
        rule.waitForIdle()
        return m
    }

    @Test fun visitNotesShowQuestionsAndAPersonalNoteCanBeChangedButACarersCanOnlyBeTakenBack() {
        val b = FakeNotes()
        show(b)
        rule.onNodeWithText("Visit notes").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithText("Dentist").assertExists()
        rule.onNodeWithText("- Is the brace needed?").assertExists()
        rule.onNodeWithText("Bring the X-ray").assertExists()
        rule.onNodeWithText("2027-01-12, reminder 2027-01-14").assertExists()
        rule.onNodeWithText("Added by a carer").assertExists()
        rule.onNodeWithContentDescription("Change Dentist").assertExists()
        rule.onNodeWithContentDescription("Change Eye test").assertDoesNotExist()
        rule.onNodeWithContentDescription("Mark Eye test done").assertDoesNotExist()
        rule.onNodeWithContentDescription("Delete Eye test").performClick(); rule.waitForIdle()
        assertEquals("delete visit v2", b.log.single())
    }

    @Test fun aVisitNoteIsAddedAndTicked() {
        val b = FakeNotes()
        show(b)
        rule.onNodeWithText("Visit notes").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithText("Add a visit note").performClick(); rule.waitForIdle()
        rule.onNodeWithContentDescription("What the visit is").performTextInput("Vaccine")
        rule.onNodeWithContentDescription("Question 1").performTextInput("Which one?")
        rule.onNodeWithText("Save").performClick(); rule.waitForIdle()
        assertEquals("add visit [Vaccine] [] [Which one?]", b.log.single())
        rule.onNodeWithContentDescription("Mark Dentist done").performClick(); rule.waitForIdle()
        assertEquals("mark v1 true", b.log.last())
    }

    @Test fun anIllnessEpisodeShowsItsNotesAndIsAddedWithToday() {
        val b = FakeNotes()
        val m = show(b)
        rule.onNodeWithText("Illness", substring = false).performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithText("Chickenpox").assertExists()
        rule.onNodeWithText("2026-12-01, still going").assertExists()
        rule.onNodeWithText("2026-12-02: Spots on the back").assertExists()
        rule.onNodeWithText("Add an episode").performClick(); rule.waitForIdle()
        assertEquals("2026-12-24", m.illness.state.value.form!!.started)
        rule.onNodeWithContentDescription("What it was").performTextInput("Cold")
        rule.onNodeWithText("Add a note").performClick(); rule.waitForIdle()
        rule.onNodeWithContentDescription("Note 1").performTextInput("Runny nose")
        rule.onNodeWithText("Save").performClick(); rule.waitForIdle()
        assertTrue(b.log.single().startsWith("add illness [Cold] 2026-12-24 [] [Runny nose]"))
    }

    @Test fun readingsAndDosesCanBeTiedToAnEpisode() {
        val b = FakeNotes()
        show(b)
        rule.onNodeWithText("Illness", substring = false).performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithContentDescription("Change Chickenpox").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Tie readings and doses to this episode").assertExists()
        rule.onNodeWithText("2026-12-02: Ibuprofen, taken").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Save").performClick(); rule.waitForIdle()
        assertTrue(b.log.last().endsWith("links=[d1]"))
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h3000dp-xxhdpi")
class TrendsTabTest {
    @get:Rule val rule = createComposeRule()

    @Test fun aTrendIsDrawnAndItsFiguresAreWrittenBeneathAsTyped() {
        val b = FakeHealth()
        b.entries = b.entries + listOf(
            entry("e4", org.famlogic.core.api.models.HealthEntry.Kind.measure, "72.0", "kg", "weight", at = "2026-12-20T08:00:00Z"),
        )
        val m = HealthModel({ b }, CoroutineScope(Dispatchers.Unconfined), clock = { Instant.parse("2026-12-24T09:00:00Z") }, zone = ZoneOffset.UTC)
        m.open("g1")
        rule.setContent { FamTheme(UiPrefs()) { Column(Modifier.padding(16.dp)) { HealthCard(m) } } }
        rule.waitForIdle()
        rule.onNodeWithText("Trends").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Weight, in kg").assertExists()
        rule.onNodeWithText("72.5 kg, Thu 24 Dec").assertExists()
        rule.onNodeWithText("72.0 kg, Sun 20 Dec").assertExists()
    }
}
