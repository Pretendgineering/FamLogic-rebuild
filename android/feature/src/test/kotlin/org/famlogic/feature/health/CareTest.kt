package org.famlogic.feature.health

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.api.models.HealthAppointment
import org.famlogic.core.api.models.HealthCareGrant
import org.famlogic.core.api.models.HealthCareRecords
import org.famlogic.core.api.models.HealthDose
import org.famlogic.core.api.models.HealthMedicine
import org.famlogic.core.health.CareForm
import org.famlogic.core.health.CarePerson
import org.famlogic.core.health.HealthBackend
import org.famlogic.core.health.HealthModel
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

internal class FakeCare : HealthBackend {
    val log = mutableListOf<String>()
    val people = listOf(CarePerson("me", "Robin Cedar"), CarePerson("kid", "Casey Cedar"), CarePerson("gran", "Gran Lake"))
    var grants = listOf(
        // A carer I named for myself, which I can end.
        HealthCareGrant(id = "g1", subject = "me", carer = "gran", sections = listOf(HealthCareGrant.Sections.medicines, HealthCareGrant.Sections.conditions), namedBy = "me", createdAt = "2026-12-01T00:00:00Z", mine = true, canEnd = true, endsOn = "2027-02-01", logDoses = true),
        // A child I care for, who cannot end it themselves.
        HealthCareGrant(id = "g2", subject = "kid", carer = "me", sections = HealthCareGrant.Sections.entries.toList(), namedBy = "gran", createdAt = "2026-12-02T00:00:00Z", mine = false, canEnd = true, readEpisodes = true, addEpisodes = true),
    )
    val records = HealthCareRecords(
        sections = listOf(HealthCareRecords.Sections.medicines),
        propertyEntries = emptyList(),
        medicines = listOf(HealthMedicine(id = "m1", revision = 1, name = "Ibuprofen", dose = "100 mg", note = "", minGapMinutes = 360, refillOn = "", stoppedOn = "")),
        conditions = emptyList(),
        doses = listOf(HealthDose(id = "d1", medicineId = "m1", at = "2026-12-24T07:00:00Z", outcome = HealthDose.Outcome.taken, by = "gran")),
        canLog = true, readEpisodes = true, canAddEpisodes = true,
        appointments = listOf(HealthAppointment(id = "v1", revision = 1, title = "Check-up", day = "2027-01-04", questions = emptyList(), notes = "Bring the red book", done = false, by = "me")),
        illnesses = emptyList(),
    )
    override suspend fun people(groupId: String) = people
    override suspend fun care(groupId: String) = grants
    override suspend fun nameCarer(groupId: String, f: CareForm, own: Boolean) { log += "name carer=${f.carer} for=${f.forWho} own=$own sections=${f.sections.sorted()} log=${f.logDoses} read=${f.readEpisodes} add=${f.addEpisodes}" }
    override suspend fun endCare(groupId: String, grantId: String) { log += "end $grantId" }
    override suspend fun careRecords(groupId: String, subject: String) = records
    override suspend fun careDose(groupId: String, subject: String, medicineId: String, skipped: Boolean, note: String): String? { log += "dose $subject $medicineId skipped=$skipped"; return "Another dose is closer than the time set." }
    override suspend fun careTakeBackVisit(groupId: String, id: String) { log += "take back visit $id" }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h4000dp-xxhdpi")
class CareTest {
    @get:Rule val rule = createComposeRule()

    private fun show(b: FakeCare): HealthModel {
        val m = HealthModel({ b }, CoroutineScope(Dispatchers.Unconfined), clock = { Instant.parse("2026-12-24T09:00:00Z") }, zone = ZoneOffset.UTC)
        m.open("g1", "me")
        rule.setContent { FamTheme(UiPrefs()) { Column(Modifier.padding(16.dp)) { HealthCard(m) } } }
        rule.waitForIdle()
        rule.onNodeWithText("Who can read").performScrollTo().performClick(); rule.waitForIdle()
        return m
    }

    @Test fun itSaysPlainlyWhoCanReadWhatAndAnAccessCanBeEnded() {
        val b = FakeCare()
        show(b)
        rule.onNodeWithText("Gran Lake can read your medicines and allergies and conditions until 2027-02-01.").assertExists()
        rule.onNodeWithText("reads medicines and allergies and conditions until 2027-02-01, and can record doses").assertExists()
        rule.onNodeWithContentDescription("End access for Gran Lake").performClick(); rule.waitForIdle()
        assertEquals("end g1", b.log.single())
    }

    @Test fun nothingSharedMeansOnlyTheirOwnerCanRead() {
        val b = FakeCare()
        b.grants = emptyList()
        show(b)
        rule.onNodeWithText("Only you can read your health records. No one else, a Group Admin included.").assertExists()
        rule.onNodeWithText("No one has named you as a carer.").assertExists()
    }

    @Test fun aCarerIsNamedForOneChildWithTheEpisodeSwitchesOnByDefault() {
        val b = FakeCare()
        val m = show(b)
        rule.onNodeWithText("Name a carer").performClick(); rule.waitForIdle()
        // Choosing whose records, then the carer (the names also appear in the lists, so go through the model).
        m.care.chooseSubject("kid")
        m.care.edit(m.care.state.value.form!!.copy(carer = "gran"))
        rule.waitForIdle()
        rule.onNodeWithText("Save").performClick(); rule.waitForIdle()
        assertEquals("name carer=gran for=kid own=false sections=[conditions, measure, medicines, sleep, water] log=false read=true add=true", b.log.single())
    }

    @Test fun aCarerReadsRecordsReadOnlyRecordsADoseAndTakesBackTheirOwnNote() {
        val b = FakeCare()
        show(b)
        rule.onNodeWithContentDescription("Read Casey Cedar's records").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Casey Cedar's records").assertExists()
        rule.onNodeWithText("Ibuprofen, 100 mg").assertExists()
        rule.onNodeWithText("Bring the red book").assertExists()
        rule.onNodeWithContentDescription("Record a dose of Ibuprofen").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Record it").performClick(); rule.waitForIdle()
        assertEquals("dose kid m1 skipped=false", b.log.last())
        rule.onNodeWithText("Another dose is closer than the time set. The dose is kept.").assertExists()
        rule.onNodeWithContentDescription("Take back the visit note Check-up").performClick(); rule.waitForIdle()
        assertTrue(b.log.last() == "take back visit v1")
    }
}
