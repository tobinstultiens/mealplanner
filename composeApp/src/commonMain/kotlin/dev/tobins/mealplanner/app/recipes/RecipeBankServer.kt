package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.app.ApiClient

/**
 * What the bank asks of the server, so that [RecipeBankState] and [BankOfferedState] are tested with a server that answers
 * what a test says. Like the [ApiClient] calls they stand for, they throw when the call fails; the states turn that into what
 * the screen shows. The cooking site's sync and settings are [CookingSiteServer]'s.
 */
internal interface RecipeBankServer : CookingSiteServer {
    /** The recipes of the cooking site not added yet; null from a server from before the bank. */
    suspend fun recipeBank(): List<RecipeSummary>?

    /** Adds one recipe to my recipes, or puts it back. */
    suspend fun setRecipeAdded(id: Long, added: Boolean): RecipeDetail

    /** Adds several recipes to my recipes, or puts them back, all or none; answers my recipes. */
    suspend fun setRecipesAdded(ids: List<Long>, added: Boolean): List<RecipeSummary>
}

/** The bank's server: the calls of `RecipesCalls.kt` on this client. */
internal fun ApiClient.recipeBankServer(): RecipeBankServer {
    val api = this
    return object : RecipeBankServer, CookingSiteServer by api.cookingSiteServer() {
        override suspend fun recipeBank() = api.recipeBank()
        override suspend fun setRecipeAdded(id: Long, added: Boolean) = api.setRecipeAdded(id, added)
        override suspend fun setRecipesAdded(ids: List<Long>, added: Boolean) = api.setRecipesAdded(ids, added)
    }
}
