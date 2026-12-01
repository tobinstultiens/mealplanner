package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.app.ApiClient

/**
 * What the recipe picker asks of the server, so that [RecipePickerState] is tested with a server that answers what a test
 * says. Like the [ApiClient] call it stands for, it throws when the call fails. The bank it offers is [RecipeBankServer]'s.
 */
internal interface RecipePickerServer {
    /** My recipes. */
    suspend fun recipes(): List<RecipeSummary>
}

/** The picker's server: the recipes call on this client. */
internal fun ApiClient.recipePickerServer(): RecipePickerServer {
    val api = this
    return object : RecipePickerServer {
        override suspend fun recipes() = api.recipes()
    }
}
