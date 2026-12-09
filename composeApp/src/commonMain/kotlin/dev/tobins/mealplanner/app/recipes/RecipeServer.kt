package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.app.ApiClient

/**
 * What the recipe page asks of the server, so that [RecipeState] is tested with a server that answers what a test says.
 * Like the [ApiClient] calls they stand for, they throw when the call fails; [RecipeState] turns that into what the page shows.
 */
internal interface RecipeServer {
    suspend fun recipe(id: Long): RecipeDetail

    /** Takes the recipe into my recipes or puts it back in the bank; [inRotation] says whether it is in the rotation once taken. */
    suspend fun setRecipeAdded(id: Long, added: Boolean, inRotation: Boolean): RecipeDetail

    suspend fun deleteRecipe(id: Long)

    suspend fun rateRecipe(id: Long, rating: Int?): RecipeDetail

    suspend fun setRecipeRotation(id: Long, inRotation: Boolean): RecipeDetail
}

/** The recipe page's server: the calls of `RecipesCalls.kt` on this client. */
internal fun ApiClient.recipeServer(): RecipeServer {
    val api = this
    return object : RecipeServer {
        override suspend fun recipe(id: Long) = api.recipe(id)
        override suspend fun setRecipeAdded(id: Long, added: Boolean, inRotation: Boolean) = api.setRecipeAdded(id, added, inRotation)
        override suspend fun deleteRecipe(id: Long) = api.deleteRecipe(id)
        override suspend fun rateRecipe(id: Long, rating: Int?) = api.rateRecipe(id, rating)
        override suspend fun setRecipeRotation(id: Long, inRotation: Boolean) = api.setRecipeRotation(id, inRotation)
    }
}
