package dev.tobins.mealplanner.app.plan

import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.WeekPlan
import dev.tobins.mealplanner.app.ApiClient

/**
 * What the foods of a slot ask of the server, so that [SlotFoodState] is tested with a server that answers what a test
 * says. Like the [ApiClient] calls they stand for, they throw when the call fails.
 */
internal interface SlotFoodServer {
    suspend fun addFood(weekStart: String, day: Int, slot: MealSlot, food: MealFoodInput): WeekPlan

    suspend fun changeFood(weekStart: String, day: Int, slot: MealSlot, id: Long, food: MealFoodInput): WeekPlan

    suspend fun removeFood(weekStart: String, day: Int, slot: MealSlot, id: Long): WeekPlan
}

/** The foods' server: the calls of `PlanCalls.kt` on this client. */
internal fun ApiClient.slotFoodServer(): SlotFoodServer {
    val api = this
    return object : SlotFoodServer {
        override suspend fun addFood(weekStart: String, day: Int, slot: MealSlot, food: MealFoodInput) = api.addFood(weekStart, day, slot, food)
        override suspend fun changeFood(weekStart: String, day: Int, slot: MealSlot, id: Long, food: MealFoodInput) =
            api.changeFood(weekStart, day, slot, id, food)
        override suspend fun removeFood(weekStart: String, day: Int, slot: MealSlot, id: Long) = api.removeFood(weekStart, day, slot, id)
    }
}
