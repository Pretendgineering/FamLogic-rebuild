package org.famlogic.feature.health

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.api.models.HealthCondition
import org.famlogic.core.api.models.HealthDose
import org.famlogic.core.api.models.HealthMedicine
import org.famlogic.core.health.ConditionForm
import org.famlogic.core.health.DoseForm
import org.famlogic.core.health.HealthBackend
import org.famlogic.core.health.HealthModel
import org.famlogic.core.health.MedicineForm
import org.famlogic.core.ui.FamTheme
import org.famlogic.core.ui.UiPrefs
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

internal class FakeMeds : HealthBackend {
    val log = mutableListOf<String>()
    var meds = listOf(HealthMedicine(id = "m1", revision = 3, name = "Ibuprofen", dose = "200 mg", note = "With food", minGapMinutes = 360, refillOn = "2027-01-05", stoppedOn = ""))
    var taken = listOf(HealthDose(id = "d1", medicineId = "m1", at = "2026-12-24T07:00:00Z", outcome = HealthDose.Outcome.taken))
    var conds = listOf(HealthCondition(id = "c1", revision = 1, kind = HealthCondition.Kind.allergy, name = "Peanuts", detail = "Hives", since = "2020-03-01", endedOn = ""))
    override suspend fun medicines(groupId: String) = meds
    override suspend fun addMedicine(groupId: String, f: MedicineForm, gapMinutes: Int) { log += "add med [${f.name}] [${f.dose}] gap $gapMinutes" }
    override suspend fun editMedicine(groupId: String, m: HealthMedicine, f: MedicineForm, gapMinutes: Int) { log += "edit med ${m.id} gap $gapMinutes" }
    override suspend fun deleteMedicine(groupId: String, id: String) { log += "delete med $id" }
    override suspend fun doses(groupId: String, medicineId: String) = taken
    override suspend fun addDose(groupId: String, m: HealthMedicine, f: DoseForm): String? { log += "dose ${m.id} ${f.at} skipped=${f.skipped}"; return null }
    override suspend fun deleteDose(groupId: String, doseId: String) { log += "take back $doseId" }
    override suspend fun conditions(groupId: String) = conds
    override suspend fun addCondition(groupId: String, f: ConditionForm) { log += "add cond [${f.name}] allergy=${f.allergy}" }
    override suspend fun editCondition(groupId: String, c: HealthCondition, f: ConditionForm) { log += "edit cond ${c.id}" }
    override suspend fun deleteCondition(groupId: String, id: String) { log += "delete cond $id" }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h3000dp-xxhdpi")
class MedicinesTest {
    @get:Rule val rule = createComposeRule()

    private fun show(b: FakeMeds, tab: String): HealthModel {
        val m = HealthModel({ b }, CoroutineScope(Dispatchers.Unconfined), clock = { Instant.parse("2026-12-24T09:00:00Z") }, zone = ZoneOffset.UTC)
        m.open("g1")
        rule.setContent { FamTheme(UiPrefs()) { Column(Modifier.padding(16.dp)) { HealthCard(m) } } }
        rule.waitForIdle()
        rule.onNodeWithText(tab).performClick(); rule.waitForIdle()
        return m
    }

    @Test fun aMedicineShowsWhatWasTypedAndTheGapAsWords() {
        show(FakeMeds(), "Medicines")
        rule.onNodeWithText("Ibuprofen, 200 mg").assertExists()
        rule.onNodeWithText("At least 6 hours between doses").assertExists()
        rule.onNodeWithText("Refill on 2027-01-05").assertExists()
        rule.onNodeWithText("With food").assertExists()
    }

    @Test fun aMedicineIsAddedWithTheGapInHours() {
        val b = FakeMeds()
        show(b, "Medicines")
        rule.onNodeWithText("Add a medicine").performClick(); rule.waitForIdle()
        rule.onNodeWithContentDescription("Name").performTextInput("Cetirizine")
        rule.onNodeWithContentDescription("How long").performTextInput("1.5")
        rule.onNodeWithText("Save").performClick(); rule.waitForIdle()
        assertEquals("add med [Cetirizine] [] gap 90", b.log.single())
    }

    @Test fun aDoseTooCloseToAnotherWarnsOnceAndCanStillBeLogged() {
        val b = FakeMeds()
        val m = show(b, "Medicines")
        rule.onNodeWithContentDescription("Log a dose of Ibuprofen").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Log it").performClick(); rule.waitForIdle()
        // Two hours after the one on record at 07:00 is closer than the six hours set: warn first.
        rule.onNodeWithText("Another dose is on record", substring = true).assertExists()
        assertEquals(emptyList<String>(), b.log)
        rule.onNodeWithText("Log it anyway").performClick(); rule.waitForIdle()
        assertEquals("dose m1 2026-12-24 09:00 skipped=false", b.log.single())
        assertEquals(null, m.medicines.state.value.logging)
    }

    @Test fun aDoseOnRecordCanBeTakenBack() {
        val b = FakeMeds()
        show(b, "Medicines")
        rule.onNodeWithContentDescription("History of Ibuprofen").performClick(); rule.waitForIdle()
        rule.onNodeWithContentDescription("Take back the dose from Thu 24 Dec, 07:00").performClick(); rule.waitForIdle()
        assertEquals("take back d1", b.log.single())
    }

    @Test fun anAllergyIsShownAndAddedAsPrivate() {
        val b = FakeMeds()
        show(b, "Allergies and conditions")
        rule.onNodeWithText("Peanuts").assertExists()
        rule.onNodeWithText("Allergy").assertExists()
        rule.onNodeWithText("Add an allergy or condition").performClick(); rule.waitForIdle()
        rule.onNodeWithContentDescription("Name").performTextInput("Asthma")
        rule.onNodeWithText("A condition").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Save").performClick(); rule.waitForIdle()
        assertEquals("add cond [Asthma] allergy=false", b.log.single())
    }
}
