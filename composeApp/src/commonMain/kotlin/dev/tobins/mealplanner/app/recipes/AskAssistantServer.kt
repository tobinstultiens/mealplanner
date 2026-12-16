package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.ProfileState
import dev.tobins.mealplanner.api.RankedOffers
import dev.tobins.mealplanner.api.RankedRecipes
import dev.tobins.mealplanner.api.RecipeOrder
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.profile

/**
 * What the screen of "Ask Claude or ChatGPT" asks of the server (issue 539), so that [AskAssistantState] is tested with a
 * server that answers what a test says. Only routes that read; nothing is sent.
 */
internal interface AskAssistantServer {
    /** The profile, of which only the targets per day go into the request. */
    suspend fun profile(): ProfileState

    /** My recipes ranked for the week starting on Monday [week] at the account's own stores: the week's offers they use. */
    suspend fun ranked(week: String): RankedRecipes

    /** My recipes, for the servings they usually make. */
    suspend fun recipes(): List<RecipeSummary>

    /** The offers at the account's own stores in the week starting on Monday [week], the biggest saving first: "All offers". */
    suspend fun rankedOffers(week: String): RankedOffers
}

/** The request screen's server: calls of `SharedApiCalls.kt`, `PicksCalls.kt` and `RecipesCalls.kt` on this client. */
internal fun ApiClient.askAssistantServer(): AskAssistantServer {
    val api = this
    return object : AskAssistantServer {
        override suspend fun profile() = api.profile()
        override suspend fun ranked(week: String) = api.rankedRecipes(week, RecipeOrder.SAVING)
        override suspend fun recipes() = api.recipes()
        override suspend fun rankedOffers(week: String) = api.rankedOffers(week)
    }
}
