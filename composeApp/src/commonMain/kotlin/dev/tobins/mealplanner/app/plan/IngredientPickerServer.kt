package dev.tobins.mealplanner.app.plan

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.ingredients

/**
 * What the ingredient picker asks of the server, so that [IngredientPickerState] is tested with a server that answers what
 * a test says. Like the [ApiClient] call it stands for, it throws when the call fails.
 */
internal interface IngredientPickerServer {
    /** The account's ingredients, which the picker searches. */
    suspend fun ingredients(): List<Ingredient>
}

/** The picker's server: the catalogue call on this client. */
internal fun ApiClient.ingredientPickerServer(): IngredientPickerServer {
    val api = this
    return object : IngredientPickerServer {
        override suspend fun ingredients() = api.ingredients()
    }
}
