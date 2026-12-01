package dev.tobins.mealplanner.app.plan

import dev.tobins.mealplanner.api.DinnerSuggestions
import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.api.WeekPlan
import dev.tobins.mealplanner.api.WeekPlanning
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.recipes.recipes

/**
 * What the planning screen and "Another recipe" ask of the server, so that [PlanningState] and [AnotherDinnerState] are
 * tested with a server that answers what a test says. Like the [ApiClient] calls they stand for, they throw when the call
 * fails; the states turn that into what the screen shows. One interface for both because the two screens are one
 * flow (the same suggestions, the same hiding for the week) and share most of these calls; [PlanServer] is the plan
 * screen's own.
 */
internal interface PlanningServer {
    /** The week's planning; null from a server from before the screen. */
    suspend fun planning(weekStart: String): WeekPlanning?

    /** The next suggestions; null from a server from before them. */
    suspend fun dinnerSuggestions(weekStart: String, seen: Collection<Long>, count: Int, query: String?): DinnerSuggestions?

    suspend fun chooseDinner(weekStart: String, recipeId: Long, chosen: Boolean): WeekPlanning

    suspend fun hideForWeek(weekStart: String, recipeId: Long, hidden: Boolean): WeekPlanning

    suspend fun planningDone(weekStart: String): WeekPlan

    /** Plans the week in one go, for a server from before the screen. */
    suspend fun generatePlan(weekStart: String): WeekPlan

    suspend fun myRecipes(): List<RecipeSummary>

    suspend fun rerollMeal(weekStart: String, day: Int, slot: MealSlot): WeekPlan

    /** Null from a server from before the route. */
    suspend fun chooseRecipe(weekStart: String, day: Int, slot: MealSlot, recipeId: Long): WeekPlan?
}

/** The planning screens' server: the calls of `PlanCalls.kt` on this client. */
internal fun ApiClient.planningServer(): PlanningServer {
    val api = this
    return object : PlanningServer {
        override suspend fun planning(weekStart: String) = api.planning(weekStart)
        override suspend fun dinnerSuggestions(weekStart: String, seen: Collection<Long>, count: Int, query: String?) =
            api.dinnerSuggestions(weekStart, seen, count, query)
        override suspend fun chooseDinner(weekStart: String, recipeId: Long, chosen: Boolean) = api.chooseDinner(weekStart, recipeId, chosen)
        override suspend fun hideForWeek(weekStart: String, recipeId: Long, hidden: Boolean) = api.hideForWeek(weekStart, recipeId, hidden)
        override suspend fun planningDone(weekStart: String) = api.planningDone(weekStart)
        override suspend fun generatePlan(weekStart: String) = api.generatePlan(weekStart)
        override suspend fun myRecipes() = api.recipes()
        override suspend fun rerollMeal(weekStart: String, day: Int, slot: MealSlot) = api.rerollMeal(weekStart, day, slot)
        override suspend fun chooseRecipe(weekStart: String, day: Int, slot: MealSlot, recipeId: Long) = api.chooseRecipe(weekStart, day, slot, recipeId)
    }
}
