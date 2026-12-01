package dev.tobins.mealplanner.app.ingredients

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.Pantry
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.ingredients
import dev.tobins.mealplanner.app.setOnHand

/**
 * What the pantry asks of the server, so that [PantryState] is tested with a server that answers what a test says. Like
 * the [ApiClient] calls they stand for, they throw when the call fails.
 */
internal interface PantryServer {
    /** The account's ingredients, which the pantry lists. */
    suspend fun ingredients(): List<Ingredient>

    suspend fun pantry(): Pantry

    /** Makes [ingredientId] a staple or not; answers the pantry as it is now. */
    suspend fun setStaple(ingredientId: Long, staple: Boolean): Pantry

    /** Marks [ingredientId] as on hand or not; answers the pantry as it is now. */
    suspend fun setOnHand(ingredientId: Long, onHand: Boolean): Pantry
}

/** The pantry's server: these calls on this client. */
internal fun ApiClient.pantryServer(): PantryServer {
    val api = this
    return object : PantryServer {
        override suspend fun ingredients() = api.ingredients()
        override suspend fun pantry() = api.pantry()
        override suspend fun setStaple(ingredientId: Long, staple: Boolean) = api.setStaple(ingredientId, staple)
        override suspend fun setOnHand(ingredientId: Long, onHand: Boolean) = api.setOnHand(ingredientId, onHand)
    }
}
