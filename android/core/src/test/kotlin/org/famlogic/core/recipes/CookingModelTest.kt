package org.famlogic.core.recipes

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.api.models.Recipe
import org.famlogic.core.api.models.RecipeIngredient
import org.famlogic.core.session.ShellProblem
import org.famlogic.core.timers.NoTimersBackend
import org.famlogic.core.timers.TimersBackend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private val stew = Recipe(
    "rc1", "m-g1", Recipe.Audience.group, 1, 1, "Bean stew", 4,
    listOf(RecipeIngredient("Beans", quantity = 400.0, unit = "g"), RecipeIngredient("Stock", quantity = 1.0, unit = "l")),
    listOf("Soak the beans.", "Simmer for 10 minutes, then rest 1 hour.", "Serve."), true,
)

private class FakeTimers(var fail: ShellProblem? = null) : TimersBackend by NoTimersBackend {
    val started = mutableListOf<String>()
    override suspend fun startTimer(groupId: String, name: String, secs: Int) { fail?.let { throw it }; started += "$groupId $name $secs" }
}

class CookingModelTest {
    private fun model(t: TimersBackend, places: CookingPlaces = MemoryCookingPlaces()) = CookingModel({ t }, CoroutineScope(Dispatchers.Unconfined), places)

    @Test fun timesInAStepAreFoundAndSpokenLikeWebs() {
        assertEquals(listOf(600, 3600), CookingWords.durationsIn(stew.steps[1]))
        assertEquals(listOf(30), CookingWords.durationsIn("Whisk 30 sec"))
        assertEquals(listOf(90), CookingWords.durationsIn("Stir for 1,5 min"))
        assertEquals(emptyList<Int>(), CookingWords.durationsIn("Serve with 3 spoons of rice"))
        assertEquals("10 minutes", CookingWords.spoken(600))
        assertEquals("1 hour 30 minutes", CookingWords.spoken(5400))
        assertEquals("45 seconds", CookingWords.spoken(45))
        assertEquals("1 minute", CookingWords.spoken(60))
    }

    @Test fun cookingGoesStepByStepAndTheIngredientsAreTicked() {
        val m = model(FakeTimers())
        m.begin("g1", stew, stew.ingredients)
        assertEquals(listOf("Beans, 400 g", "Stock, 1 l").size, m.state.value.ingredients.size)
        assertEquals("Step 1 of 3", CookingWords.count(m.state.value.step, 3))
        m.go(1); m.go(99)
        assertEquals(2, m.state.value.step)
        m.go(-4)
        assertEquals(0, m.state.value.step)
        m.tick(0); m.tick(1); m.tick(0)
        assertEquals(setOf(1), m.state.value.done)
        assertEquals("Ingredients, 1 of 2 ready", CookingWords.ingredients(m.state.value.done.size, 2))
    }

    @Test fun theCooksPlaceIsKeptOnThisDeviceUntilFinished() {
        val places = MemoryCookingPlaces()
        val a = model(FakeTimers(), places); a.begin("g1", stew, stew.ingredients); a.go(1); a.tick(0)
        a.close(false)
        val b = model(FakeTimers(), places); b.begin("g1", stew, stew.ingredients)
        assertEquals(1, b.state.value.step)
        assertEquals(setOf(0), b.state.value.done)
        b.close(true)
        val c = model(FakeTimers(), places); c.begin("g1", stew, stew.ingredients)
        assertEquals(0, c.state.value.step)
        assertTrue(c.state.value.done.isEmpty())
    }

    @Test fun aStepsTimerIsStartedAndSaidAndAFailureIsShown() {
        val t = FakeTimers(); val m = model(t)
        m.begin("g1", stew, stew.ingredients); m.go(1)
        assertEquals(listOf(600, 3600), m.state.value.times)
        m.startTimer(600)
        assertEquals(listOf("g1 Bean stew, step 2 600"), t.started)
        assertEquals("Started 10 minutes for step 2.", m.state.value.started)
        t.fail = ShellProblem("Cannot reach the server. Check the connection and try again.", offline = true)
        m.startTimer(3600)
        assertEquals("Cannot reach the server. Check the connection and try again.", m.state.value.error)
    }
}
