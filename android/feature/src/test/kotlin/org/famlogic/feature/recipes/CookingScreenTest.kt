package org.famlogic.feature.recipes

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.recipes.CookingModel
import org.famlogic.core.recipes.RecipesModel
import org.famlogic.core.timers.NoTimersBackend
import org.famlogic.core.timers.TimersBackend
import org.famlogic.core.ui.FamTheme
import org.famlogic.core.ui.UiPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private class Timers : TimersBackend by NoTimersBackend {
    val started = mutableListOf<String>()
    override suspend fun startTimer(groupId: String, name: String, secs: Int) { started += "$name $secs" }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h2400dp-xxhdpi")
class CookingScreenTest {
    @get:Rule val rule = createComposeRule()
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    private fun recipes(): RecipesModel = RecipesModel({ FakeRecipes() }, scope).also { it.open("g1") }

    @Test fun cookingAStepAtATimeWithATimerAndTheIngredientsToTick() {
        val t = Timers()
        val cooking = CookingModel({ t }, scope)
        val m = recipes()
        rule.setContent { FamTheme(UiPrefs()) { RecipesCard(m, cooking) } }
        rule.onNodeWithText("Open Tomato pasta").performClick()
        rule.onNodeWithText("Cook Tomato pasta").performClick()
        rule.onNodeWithText("Cooking Tomato pasta").assertExists()
        rule.onNodeWithText("Step 1 of 2").assertExists()
        rule.onNodeWithText("Boil the pasta.").assertExists()
        rule.onNodeWithText("Ingredients, 0 of 3 ready").assertExists()
        rule.onNodeWithContentDescription("200 g Pasta").performClick()
        rule.onNodeWithText("Ingredients, 1 of 3 ready").assertExists()
        rule.onRoot().captureRoboImage(System.getenv("FAMLOGIC_SHOTS")?.let { "$it/cooking-step-phone.png" } ?: "build/outputs/cooking-step-phone.png")
        rule.onNodeWithText("Next step").performClick()
        rule.onNodeWithText("Step 2 of 2").assertExists()
        rule.onNodeWithText("Finished cooking").performClick()
        assertFalse(cooking.state.value.active)
        rule.onNodeWithText("Recipes").assertExists()
    }

    @Test fun aTimeInTheStepOffersATimer() {
        val t = Timers()
        val cooking = CookingModel({ t }, scope)
        val m = recipes()
        rule.setContent { FamTheme(UiPrefs()) { RecipesCard(m, cooking) } }
        val r = m.state.value.list.first()
        cooking.begin("g1", r.copy(steps = listOf("Simmer for 10 minutes.")), r.ingredients)
        rule.onNodeWithText("Start a 10 minutes timer").performClick()
        assertEquals(listOf("Tomato pasta, step 1 600"), t.started)
        rule.onNodeWithText("Started 10 minutes for step 1.").assertExists()
    }
}
