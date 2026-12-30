package org.famlogic.core.map

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.api.models.PrivacyCheckup
import org.famlogic.core.api.models.PrivacyCheckupItem
import org.famlogic.core.api.models.PrivacyCheckupSection
import org.famlogic.core.session.ShellProblem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private class FakeCheckup : PrivacyCheckupBackend {
    var data = PrivacyCheckup(listOf(PrivacyCheckupSection("sharing", "Who sees where I am", listOf(PrivacyCheckupItem("Jonas sees my position.", "map:sharing"), PrivacyCheckupItem("Nobody sees my battery.")))), "", true)
    var refuse: ShellProblem? = null
    var finished = 0
    override suspend fun checkup(groupId: String) = data
    override suspend fun finish(groupId: String): PrivacyCheckup { refuse?.let { throw it }; finished++; data = data.copy(lastDoneAt = "2026-12-30T10:00:00Z", due = false); return data }
}

class PrivacyCheckupTest {
    @Test fun theCheckupReadsOutWhoSeesWhatAndSaysWhereToChangeIt() {
        val b = FakeCheckup()
        val m = PrivacyCheckupModel({ b }, CoroutineScope(Dispatchers.Unconfined))
        m.open("g1")
        val d = m.state.value.data!!
        assertEquals("Take a look at what you share and who can see it.", CheckupWords.intro(d))
        assertEquals("Change in Sharing.", CheckupWords.where(d.sections.single().items[0].where))
        assertNull(CheckupWords.where(d.sections.single().items[1].where))
        assertEquals("Change in its own screen.", CheckupWords.where("something:new"))
    }

    @Test fun finishingQuietensItAndSaysWhen() {
        val b = FakeCheckup()
        val m = PrivacyCheckupModel({ b }, CoroutineScope(Dispatchers.Unconfined))
        m.open("g1")
        m.finish()
        assertEquals(1, b.finished)
        assertEquals(CheckupWords.THANKS, m.state.value.note)
        assertEquals("You finished this on 2026-12-30. It is here whenever you want to look again.", CheckupWords.intro(m.state.value.data!!))
    }

    @Test fun aRefusalIsShownAndTheCheckupStays() {
        val b = FakeCheckup().apply { refuse = ShellProblem("Could not finish it.") }
        val m = PrivacyCheckupModel({ b }, CoroutineScope(Dispatchers.Unconfined))
        m.open("g1")
        m.finish()
        assertEquals("Could not finish it.", m.state.value.error)
        assertEquals(true, m.state.value.data?.due)
    }
}
