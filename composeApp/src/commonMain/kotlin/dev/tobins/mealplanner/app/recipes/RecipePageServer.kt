package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.DeletedRecipe
import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.OfferExclusionRequest
import dev.tobins.mealplanner.api.RankedRecipes
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeOrder
import dev.tobins.mealplanner.api.RecipeSettings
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

    /** Takes a recipe of the bank into my recipes, in the rotation, or puts it back in the bank. */
    suspend fun setAdded(id: Long, added: Boolean): RecipeDetail

    suspend fun rate(id: Long, rating: Int?): RecipeDetail

    /** A meal, which "This week" ranks, or not ("Not a meal"), with the recipe's slots as they are. */
    suspend fun setSettings(id: Long, settings: RecipeSettings): RecipeDetail

    /** A copy of one of my recipes, "<name> (copy)" (issue 535). */
    suspend fun copy(id: Long): RecipeDetail

    /** Deletes one of my recipes so that the server can bring it back for a few minutes. */
    suspend fun delete(id: Long): DeletedRecipe

    /** Deletes a recipe for good: the copy that "Undo" of "Duplicate" takes away. */
    suspend fun deleteForGood(id: Long)

    /** Makes [jpeg] the recipe's photo (issue 538). */
    suspend fun setPhoto(id: Long, jpeg: ByteArray): RecipeDetail

    /** Takes the recipe's picture off. */
    suspend fun removePhoto(id: Long): RecipeDetail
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
        override suspend fun setAdded(id: Long, added: Boolean) = api.setRecipeAdded(id, added)
        override suspend fun rate(id: Long, rating: Int?) = api.rateRecipe(id, rating)
        override suspend fun setSettings(id: Long, settings: RecipeSettings) = api.setRecipeSettings(id, settings)
        override suspend fun copy(id: Long) = api.copyRecipe(id)
        override suspend fun delete(id: Long) = api.deleteRecipeForUndo(id)
        override suspend fun deleteForGood(id: Long) = api.deleteRecipe(id)
        override suspend fun setPhoto(id: Long, jpeg: ByteArray) = api.setRecipePhoto(id, jpeg)
        override suspend fun removePhoto(id: Long) = api.removeRecipePhoto(id)
    }
}
