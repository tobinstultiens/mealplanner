package dev.tobins.mealplanner.app.plan

import dev.tobins.mealplanner.api.AddOn
import dev.tobins.mealplanner.api.MealLineChange
import dev.tobins.mealplanner.api.MealLines
import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.app.ApiClient

/**
 * What the Adjust screen asks of the server, so that [AdjustMealState] is tested with a server that answers what a test
 * says. Like the [ApiClient] calls they stand for, they throw when the call fails; the state turns that into what the
 * screen shows.
 */
internal interface AdjustMealServer {
    suspend fun mealLines(weekStart: String, day: Int, slot: MealSlot): MealLines

    /** The recipe's quick add-ons; none from a server from before them. */
    suspend fun addOns(recipeId: Long): List<AddOn>

    /** Saves [changes] as the meal's whole list of changes and answers the meal as it is then. */
    suspend fun adjustMeal(weekStart: String, day: Int, slot: MealSlot, changes: List<MealLineChange>): MealLines
}

/** The Adjust screen's server: the calls of `PlanCalls.kt` on this client. */
internal fun ApiClient.adjustMealServer(): AdjustMealServer {
    val api = this
    return object : AdjustMealServer {
        override suspend fun mealLines(weekStart: String, day: Int, slot: MealSlot) = api.mealLines(weekStart, day, slot)
        override suspend fun addOns(recipeId: Long) = api.addOns(recipeId)
        override suspend fun adjustMeal(weekStart: String, day: Int, slot: MealSlot, changes: List<MealLineChange>) =
            api.adjustMeal(weekStart, day, slot, changes)
    }
}
