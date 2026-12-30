package org.famlogic.core.recipes

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.famlogic.core.api.models.Recipe
import org.famlogic.core.api.models.RecipeIngredient
import org.famlogic.core.session.ShellProblem
import org.famlogic.core.timers.TimersBackend

/** Cooking Mode's words and step reading, the same as web/src/recipes/words.ts and Cooking.svelte. */
object CookingWords {
    const val NO_STEPS = "This recipe has no steps yet."
    const val FINISHED = "Finished cooking"
    const val NEXT = "Next step"
    const val PREVIOUS = "Previous step"
    const val COULD_NOT_TIMER = "Could not start that timer."
    fun cook(title: String) = "Cook $title"
    fun title(title: String) = "Cooking $title"
    fun count(step: Int, total: Int) = "Step ${step + 1} of $total"
    fun ingredients(done: Int, total: Int) = "Ingredients, $done of $total ready"
    fun timerButton(secs: Int) = "Start a ${spoken(secs)} timer"
    fun started(secs: Int, step: Int) = "Started ${spoken(secs)} for step ${step + 1}."
    fun timerName(title: String, step: Int) = "$title, step ${step + 1}"

    private val durations = Regex("(\\d+(?:[.,]\\d+)?)\\s*(hours?|hrs?|h|minutes?|mins?|m|seconds?|secs?|s)\\b", RegexOption.IGNORE_CASE)

    /** Durations a step mentions, in seconds: "simmer for 10 minutes", "rest 1 hour", "30 sec". */
    fun durationsIn(step: String): List<Int> = durations.findAll(step).mapNotNull { m ->
        val n = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return@mapNotNull null
        val u = m.groupValues[2].lowercase()
        val secs = if (u.startsWith("h")) n * 3600 else if (u.startsWith("m")) n * 60 else n
        if (secs in 1.0..86400.0) Math.round(secs).toInt() else null
    }.toList()

    /** "10 minutes", "1 hour 30 minutes", "45 seconds". */
    fun spoken(secs: Int): String {
        val h = secs / 3600; val m = (secs % 3600) / 60; val s = secs % 60
        val parts = listOfNotNull(
            if (h > 0) "$h " + (if (h == 1) "hour" else "hours") else null,
            if (m > 0) "$m " + (if (m == 1) "minute" else "minutes") else null,
            if (h == 0 && s > 0) "$s " + (if (s == 1) "second" else "seconds") else null,
        )
        return parts.joinToString(" ").ifEmpty { "0 seconds" }
    }
}

/** Where the cook got to in one recipe: kept on this device only. */
data class CookingPlace(val step: Int, val done: Set<Int>)

interface CookingPlaces {
    fun get(recipeId: String): CookingPlace?
    fun put(recipeId: String, place: CookingPlace)
    fun remove(recipeId: String)
}

class MemoryCookingPlaces : CookingPlaces {
    private val map = mutableMapOf<String, CookingPlace>()
    override fun get(recipeId: String) = map[recipeId]
    override fun put(recipeId: String, place: CookingPlace) { map[recipeId] = place }
    override fun remove(recipeId: String) { map.remove(recipeId) }
}

data class CookingState(
    val active: Boolean = false,
    val recipeId: String = "",
    val groupId: String = "",
    val title: String = "",
    val steps: List<String> = emptyList(),
    val ingredients: List<String> = emptyList(),
    val step: Int = 0,
    val done: Set<Int> = emptySet(),
    /** The last timer started, in words; empty until one is. */
    val started: String = "",
    val error: String = "",
) {
    val times: List<Int> get() = CookingWords.durationsIn(steps.getOrNull(step).orEmpty())
}

/** Cooking Mode: one step at a time, the ingredients as a checklist, a timer for any time a step mentions. */
class CookingModel(
    private val timers: () -> TimersBackend?,
    private val scope: CoroutineScope,
    private val places: CookingPlaces = MemoryCookingPlaces(),
    private val onSignedOut: () -> Unit = {},
) {
    private val _state = MutableStateFlow(CookingState())
    val state: StateFlow<CookingState> = _state

    fun clear() { _state.value = CookingState() }

    /** Starts cooking [r] with the ingredients as shown (possibly scaled), picking up where this device left off. */
    fun begin(groupId: String, r: Recipe, ingredients: List<RecipeIngredient>) {
        val lines = ingredients.map { RecipeWords.line(it) }
        val saved = places.get(r.id)
        val step = (saved?.step ?: 0).coerceIn(0, maxOf(0, r.steps.size - 1))
        val done = saved?.done.orEmpty().filter { it in lines.indices }.toSet()
        _state.value = CookingState(true, r.id, groupId, r.title, r.steps, lines, step, done)
    }

    private fun keep() { val s = _state.value; places.put(s.recipeId, CookingPlace(s.step, s.done)) }

    fun go(n: Int) {
        _state.update { it.copy(step = n.coerceIn(0, maxOf(0, it.steps.size - 1))) }
        keep()
    }

    fun tick(i: Int) {
        _state.update { it.copy(done = if (i in it.done) it.done - i else it.done + i) }
        keep()
    }

    /** Leaves Cooking Mode; [finished] forgets the place, so the next time starts from the first step. */
    fun close(finished: Boolean) {
        if (finished) places.remove(_state.value.recipeId)
        _state.value = CookingState()
    }

    fun startTimer(secs: Int) {
        val s = _state.value
        _state.update { it.copy(error = "") }
        scope.launch {
            val b = timers() ?: return@launch
            try {
                b.startTimer(s.groupId, CookingWords.timerName(s.title, s.step), secs)
                _state.update { it.copy(started = CookingWords.started(secs, s.step)) }
            } catch (e: ShellProblem) {
                if (e.signedOut) onSignedOut()
                _state.update { it.copy(error = e.message ?: CookingWords.COULD_NOT_TIMER) }
            }
        }
    }
}
