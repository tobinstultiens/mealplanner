package dev.tobins.mealplanner.app.ingredients

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.createIngredient
import dev.tobins.mealplanner.app.ingredients

/**
 * What the food screen asks of the server, so that [FoodScreenState] is tested with a server that answers what a test says.
 * Like the [ApiClient] calls they stand for, they throw when the call fails. Saving and removing the food are the
 * caller's (`save`, `remove`); the search of NEVO foods is the ingredient search's own.
 */
internal interface FoodScreenServer {
    /** The account's ingredients, which the search and the chosen row use. */
    suspend fun ingredients(): List<Ingredient>

    /** Makes the account an ingredient of a NEVO food (or of whatever [input] says). */
    suspend fun createIngredient(input: IngredientInput): Ingredient
}

/** The food screen's server: these calls on this client. */
internal fun ApiClient.foodScreenServer(): FoodScreenServer {
    val api = this
    return object : FoodScreenServer {
        override suspend fun ingredients() = api.ingredients()
        override suspend fun createIngredient(input: IngredientInput) = api.createIngredient(input)
    }
}
