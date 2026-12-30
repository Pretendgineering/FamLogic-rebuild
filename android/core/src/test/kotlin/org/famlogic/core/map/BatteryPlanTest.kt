package org.famlogic.core.map

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.api.models.LocationPower
import org.famlogic.core.session.ShellProblem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakePlan : BatteryPlanBackend {
    var stored = LocationPower(20, 10, LocationPower.Saver.off, 0, false)
    var refuse: ShellProblem? = null
    val log = mutableListOf<String>()
    override suspend fun plan(groupId: String) = stored
    override suspend fun save(groupId: String, plan: LocationPower): LocationPower {
        refuse?.let { throw it }
        log += "save ${plan.lowPercent} ${plan.criticalPercent} ${plan.saver.value} ${plan.minIntervalSec} ${plan.lowAlert}"
        stored = plan
        return plan
    }
}

class BatteryPlanTest {
    @Test fun thePlanLoadsIsEditedAsNumbersOnlyAndSaved() {
        val b = FakePlan().apply { stored = LocationPower(30, 12, LocationPower.Saver.saver, 60, true) }
        val m = BatteryPlanModel({ b }, CoroutineScope(Dispatchers.Unconfined))
        m.open("g1")
        assertEquals(BatteryPlanState(loaded = true, low = "30", critical = "12", saver = LocationPower.Saver.saver, every = "60", alert = true), m.state.value)
        m.low("2x5"); m.critical("1 0"); m.saver(LocationPower.Saver.minimal); m.every("0"); m.alert(false)
        assertEquals("25", m.state.value.low)
        assertEquals("10", m.state.value.critical)
        m.save()
        assertEquals(listOf("save 25 10 minimal 0 false"), b.log)
        assertEquals("Battery plan saved.", m.state.value.note)
    }

    @Test fun theOffChoiceIsSentAsOffNotAsABoolean() {
        // The generated client once wrote the unquoted YAML word off as "false"; the server only knows "off".
        assertEquals("off", LocationPower.Saver.off.value)
    }

    @Test fun aRefusalIsShownInTheServersWordsAndKeepsTheEdits() {
        val b = FakePlan().apply { refuse = ShellProblem("Very low has to be under low.") }
        val m = BatteryPlanModel({ b }, CoroutineScope(Dispatchers.Unconfined))
        m.open("g1")
        m.critical("40")
        m.save()
        assertEquals("Very low has to be under low.", m.state.value.error)
        assertEquals("40", m.state.value.critical)
        assertTrue(!m.state.value.busy)
    }
}
