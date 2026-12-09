package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.OfferExclusionRequest
import dev.tobins.mealplanner.api.RankedRecipes
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeOrder
import dev.tobins.mealplanner.api.WeekPicks
import dev.tobins.mealplanner.app.ApiClient

/**
 * What the recipe's page asks of the server, so that [RecipePageState] is tested with a server that answers what a test
 * says. Like the [ApiClient] calls they stand for, they throw when the call fails; the state turns that into what the page shows.
 */
internal interface RecipePageServer {
    suspend fun recipe(id: Long): RecipeDetail

    /** My recipes ranked for the week starting on Monday [week], at the account's own stores: where the recipe's serving is read. */
    suspend fun ranked(week: String, order: RecipeOrder): RankedRecipes

    suspend fun picks(week: String): WeekPicks

    suspend fun pick(week: String, recipeId: Long, servings: Int): WeekPicks

    suspend fun unpick(week: String, recipeId: Long): WeekPicks

    suspend fun diary(date: String): DiaryDay

    suspend fun logRecipe(date: String, recipeId: Long): DiaryDay

    suspend fun logPick(date: String, pickId: Long): DiaryDay

    suspend fun excludeOffer(request: OfferExclusionRequest)
}

/** The recipe page's server: the calls of `PicksCalls.kt` and `RecipesCalls.kt` on this client. */
internal fun ApiClient.recipePageServer(): RecipePageServer {
    val api = this
    return object : RecipePageServer {
        override suspend fun recipe(id: Long) = api.recipe(id)
        override suspend fun ranked(week: String, order: RecipeOrder) = api.rankedRecipes(week, order)
        override suspend fun picks(week: String) = api.weekPicks(week)
        override suspend fun pick(week: String, recipeId: Long, servings: Int) = api.pickRecipe(week, recipeId, servings)
        override suspend fun unpick(week: String, recipeId: Long) = api.unpickRecipe(week, recipeId)
        override suspend fun diary(date: String) = api.diaryOf(date)
        override suspend fun logRecipe(date: String, recipeId: Long) = api.logRecipeServing(date, recipeId)
        override suspend fun logPick(date: String, pickId: Long) = api.logPickServing(date, pickId)
        override suspend fun excludeOffer(request: OfferExclusionRequest) = api.excludeOffer(request)
    }
}
