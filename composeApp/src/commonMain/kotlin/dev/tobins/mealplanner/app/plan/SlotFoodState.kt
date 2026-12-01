package dev.tobins.mealplanner.app.plan

import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.WeekPlan

/**
 * What the foods screen of [place]'s slot, in the week starting [weekStart], sends. The screen it sits in
 * ([dev.tobins.mealplanner.app.ingredients.FoodScreen]) shows a failure and leaves itself as it is, so what the server
 * throws is thrown on; the week the server answers goes to that screen's `onDone`.
 */
internal class SlotFoodState(private val server: SlotFoodServer, private val weekStart: String, private val place: FoodPlace) {
    /** Plans [sent] in the slot, or for a food planned already changes it to [sent]. */
    suspend fun save(sent: MealFoodInput): WeekPlan {
        val food = place.food ?: return server.addFood(weekStart, place.day, place.slot, sent)
        return server.changeFood(weekStart, place.day, place.slot, food.id, sent)
    }

    /** Takes the food planned already out of the slot. */
    suspend fun remove(): WeekPlan = server.removeFood(weekStart, place.day, place.slot, checkNotNull(place.food).id)
}
