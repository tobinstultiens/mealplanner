package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.LinkedRecipe
import dev.tobins.mealplanner.app.ApiClient

/**
 * What "Paste a recipe" asks of the server, so that [PasteRecipeState] is tested with a server that answers what a test
 * says: only a link (issue 537), as a text is read in the app. Like the [ApiClient] call it stands for, it throws when
 * the call fails.
 */
internal interface PasteRecipeServer {
    /** The recipe the page at [url] publishes, fetched and read by the server. */
    suspend fun readLink(url: String): LinkedRecipe
}

/** The paste screen's server: the call of `RecipesCalls.kt` on this client. */
internal fun ApiClient.pasteRecipeServer(): PasteRecipeServer {
    val api = this
    return object : PasteRecipeServer {
        override suspend fun readLink(url: String) = api.readRecipeLink(url)
    }
}
