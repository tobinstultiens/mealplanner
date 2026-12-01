package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.Food
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.searchFoods

/**
 * What the ingredient search asks of the server, so that [FoodSearchState] is tested with a server that answers what a test
 * says. Like the [ApiClient] call it stands for, it throws when the call fails.
 */
internal interface FoodSearchServer {
    /** The NEVO foods whose name matches [query]. */
    suspend fun searchFoods(query: String): List<Food>
}

/** The search's server: the foods call on this client. */
internal fun ApiClient.foodSearchServer(): FoodSearchServer {
    val api = this
    return object : FoodSearchServer {
        override suspend fun searchFoods(query: String) = api.searchFoods(query)
    }
}
