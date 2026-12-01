package dev.tobins.mealplanner.app.plan

import dev.tobins.mealplanner.api.DayView
import dev.tobins.mealplanner.api.LogEntry
import dev.tobins.mealplanner.api.LogTextInput
import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.MealStatus
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.api.StandardChosen
import dev.tobins.mealplanner.api.StandardMeals
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.day
import dev.tobins.mealplanner.app.deleteLog
import dev.tobins.mealplanner.app.recipes.recipes
import dev.tobins.mealplanner.app.setMealStatus

/**
 * What Today asks of the server, so that [TodayState] is tested with a server that answers what a test says. Like the
 * [ApiClient] calls they stand for, they throw when the call fails; the state turns that into what the screen shows. It is
 * Today's own, not [PlanServer]'s: Today reads and writes the day and its log, which the plan does not, and a fake need
 * only answer what Today asks.
 */
internal interface TodayServer {
    suspend fun day(date: String): DayView

    /** The week's standard meals; null from a server from before them. */
    suspend fun standardMeals(weekStart: String): StandardMeals?

    suspend fun myRecipes(): List<RecipeSummary>

    suspend fun setMealStatus(weekStart: String, day: Int, slot: MealSlot, status: MealStatus)

    suspend fun chooseStandard(weekStart: String, day: Int, slot: MealSlot, recipeId: Long, eaten: Boolean): StandardChosen

    suspend fun deleteLog(id: Long)

    suspend fun logFood(entry: LogEntry): DayView

    suspend fun retypeLog(id: Long, text: LogTextInput): DayView
}

/** Today's server: the calls of `SharedApiCalls.kt` and `PlanCalls.kt` on this client. */
internal fun ApiClient.todayServer(): TodayServer {
    val api = this
    return object : TodayServer {
        override suspend fun day(date: String) = api.day(date)
        override suspend fun standardMeals(weekStart: String) = api.standardMeals(weekStart)
        override suspend fun myRecipes() = api.recipes()
        override suspend fun setMealStatus(weekStart: String, day: Int, slot: MealSlot, status: MealStatus) = api.setMealStatus(weekStart, day, slot, status)
        override suspend fun chooseStandard(weekStart: String, day: Int, slot: MealSlot, recipeId: Long, eaten: Boolean) =
            api.chooseStandard(weekStart, day, slot, recipeId, eaten)
        override suspend fun deleteLog(id: Long) = api.deleteLog(id)
        override suspend fun logFood(entry: LogEntry) = api.logFood(entry)
        override suspend fun retypeLog(id: Long, text: LogTextInput) = api.retypeLog(id, text)
    }
}
