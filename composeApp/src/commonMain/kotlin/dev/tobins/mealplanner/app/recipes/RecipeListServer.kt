package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.app.ApiClient

/**
 * What the Recipes tab's part "My recipes" asks of the server, so that [RecipeListState] is tested with a server that answers
 * what a test says. Like the [ApiClient] calls they stand for, they throw when the call fails; the state turns that into what
 * the screen shows.
 */
internal interface RecipeListServer {
    /** My recipes. */
    suspend fun recipes(): List<RecipeSummary>

    /** Puts several recipes back in the bank, all or none; answers my recipes. */
    suspend fun removeRecipes(ids: List<Long>): List<RecipeSummary>

    /** One of my recipes in full, which "Copy one of mine" starts a new recipe from; nothing is saved (issue 577). */
    suspend fun recipe(id: Long): RecipeDetail

    /** Brings back a recipe deleted from its page a moment ago: "Undo" on the bar (issue 535). */
    suspend fun restore(id: Long): RecipeDetail
}

/** The server of "My recipes": the calls of `RecipesCalls.kt` on this client. */
internal fun ApiClient.recipeListServer(): RecipeListServer {
    val api = this
    return object : RecipeListServer {
        override suspend fun recipes() = api.recipes()
        override suspend fun removeRecipes(ids: List<Long>) = api.setRecipesAdded(ids, added = false)
        override suspend fun recipe(id: Long) = api.recipe(id)
        override suspend fun restore(id: Long) = api.restoreRecipe(id)
    }
}
