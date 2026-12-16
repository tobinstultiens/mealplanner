package dev.tobins.mealplanner.app.ingredients

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.ProductLookup
import dev.tobins.mealplanner.api.ScannedFood
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.createIngredient

/**
 * What the new-food form asks of the server, so that [NewFoodState] is tested with a server that answers what a test
 * says. Like the [ApiClient] calls they stand for, they throw when the call fails. The server asks AH and Open Food Facts;
 * the app never does.
 */
internal interface NewFoodServer {
    /** The product of [barcode] (digits only), at AH or else at Open Food Facts. */
    suspend fun productByBarcode(barcode: String): ProductLookup

    /**
     * The account's own food with [barcode] (digits only), the diary scanner's question (issue 523) without the stores; its
     * food is null when the account has none. Asked on saving a food with a barcode, so that one is never moved unasked (issue 621).
     */
    suspend fun ownFood(barcode: String): ScannedFood

    suspend fun createIngredient(input: IngredientInput): Ingredient

    /** Changes the account's food [id] to what [input] says. */
    suspend fun updateIngredient(id: Long, input: IngredientInput): Ingredient
}

/** The new-food form's server: these calls on this client. */
internal fun ApiClient.newFoodServer(): NewFoodServer {
    val api = this
    return object : NewFoodServer {
        override suspend fun productByBarcode(barcode: String) = api.productByBarcode(barcode)
        // From the account's foods alone, so that a save waits for no store (issue 621). A server from before `ownOnly`
        // ignores it and still answers, only slower: it may ask AH first, and may then also name a food known only by AH's id.
        override suspend fun ownFood(barcode: String) = api.scannedFood(barcode, ownOnly = true)
        override suspend fun createIngredient(input: IngredientInput) = api.createIngredient(input)
        override suspend fun updateIngredient(id: Long, input: IngredientInput) = api.updateIngredient(id, input)
    }
}
