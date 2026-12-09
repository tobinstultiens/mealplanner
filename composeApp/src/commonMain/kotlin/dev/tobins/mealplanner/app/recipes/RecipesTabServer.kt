package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.RankedRecipes
import dev.tobins.mealplanner.api.RecipeOrder
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.WeekPicks
import dev.tobins.mealplanner.app.ApiClient

/**
 * What the Recipes tab asks of the server, so that [RecipesTabState] is tested with a server that answers what a test says.
 * Like the [ApiClient] calls they stand for, they throw when the call fails; the state turns that into what the tab shows.
 */
internal interface RecipesTabServer {
    /** My recipes ranked for the week starting on Monday [week], with the offers of [stores] only. */
    suspend fun ranked(week: String, order: RecipeOrder, stores: Set<Store>): RankedRecipes

    suspend fun picks(week: String): WeekPicks

    suspend fun pick(week: String, recipeId: Long, servings: Int): WeekPicks

    suspend fun unpick(week: String, recipeId: Long): WeekPicks

    /** My recipes, for how many servings each makes. */
    suspend fun recipes(): List<RecipeSummary>
}

/** The Recipes tab's server: the calls of `PicksCalls.kt` and `RecipesCalls.kt` on this client. */
internal fun ApiClient.recipesTabServer(): RecipesTabServer {
    val api = this
    return object : RecipesTabServer {
        override suspend fun ranked(week: String, order: RecipeOrder, stores: Set<Store>) = api.rankedRecipes(week, order, stores)
        override suspend fun picks(week: String) = api.weekPicks(week)
        override suspend fun pick(week: String, recipeId: Long, servings: Int) = api.pickRecipe(week, recipeId, servings)
        override suspend fun unpick(week: String, recipeId: Long) = api.unpickRecipe(week, recipeId)
        override suspend fun recipes() = api.recipes()
    }
}
