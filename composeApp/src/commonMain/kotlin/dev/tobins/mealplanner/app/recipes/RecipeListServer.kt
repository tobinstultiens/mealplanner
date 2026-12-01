package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.GenerateRequest
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.app.ApiClient

/**
 * What the Recipes tab asks of the server, so that [RecipeListState] is tested with a server that answers what a test says.
 * Like the [ApiClient] calls they stand for, they throw when the call fails; the state turns that into what the screen
 * shows. The bank it offers is [RecipeBankServer]'s.
 */
internal interface RecipeListServer : CookingSiteServer {
    /** My recipes. */
    suspend fun recipes(): List<RecipeSummary>

    suspend fun setRecipeRotation(id: Long, inRotation: Boolean): RecipeDetail

    /** Puts several recipes in the rotation or takes them out, all or none; answers my recipes. */
    suspend fun setRecipesRotation(ids: List<Long>, inRotation: Boolean): List<RecipeSummary>

    /** Puts several recipes back in the bank, all or none; answers my recipes. */
    suspend fun removeRecipes(ids: List<Long>): List<RecipeSummary>

    /** Has the server write a recipe. */
    suspend fun generateRecipe(request: GenerateRequest): RecipeDetail
}

/** The Recipes tab's server: the calls of `RecipesCalls.kt` on this client. */
internal fun ApiClient.recipeListServer(): RecipeListServer {
    val api = this
    return object : RecipeListServer, CookingSiteServer by api.cookingSiteServer() {
        override suspend fun recipes() = api.recipes()
        override suspend fun setRecipeRotation(id: Long, inRotation: Boolean) = api.setRecipeRotation(id, inRotation)
        override suspend fun setRecipesRotation(ids: List<Long>, inRotation: Boolean) = api.setRecipesRotation(ids, inRotation)
        override suspend fun removeRecipes(ids: List<Long>) = api.setRecipesAdded(ids, added = false)
        override suspend fun generateRecipe(request: GenerateRequest) = api.generateRecipe(request)
    }
}
