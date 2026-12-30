package org.famlogic.app.cooking

import android.content.Context
import org.famlogic.core.recipes.CookingPlace
import org.famlogic.core.recipes.CookingPlaces

/** Where the cook got to in each recipe, kept on this phone only: "step|ticked,ticked". */
class SharedPrefsCookingPlaces(context: Context) : CookingPlaces {
    private val prefs = context.getSharedPreferences("famlogic_cooking", Context.MODE_PRIVATE)

    override fun get(recipeId: String): CookingPlace? {
        val raw = prefs.getString("place.$recipeId", null) ?: return null
        val step = raw.substringBefore('|').toIntOrNull() ?: return null
        val done = raw.substringAfter('|', "").split(',').mapNotNull { it.toIntOrNull() }.toSet()
        return CookingPlace(step, done)
    }

    override fun put(recipeId: String, place: CookingPlace) {
        prefs.edit().putString("place.$recipeId", place.step.toString() + "|" + place.done.sorted().joinToString(",")).apply()
    }

    override fun remove(recipeId: String) { prefs.edit().remove("place.$recipeId").apply() }
}
