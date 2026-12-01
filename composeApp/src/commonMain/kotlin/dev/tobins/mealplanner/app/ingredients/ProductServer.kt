package dev.tobins.mealplanner.app.ingredients

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.ProductHit
import dev.tobins.mealplanner.api.ProductLookup
import dev.tobins.mealplanner.api.ProductSearch
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.createIngredient

/**
 * What the product's form asks of the server, so that [ProductState] is tested with a server that answers what a test
 * says. Like the [ApiClient] calls they stand for, they throw when the call fails. The server asks AH and Open Food Facts;
 * the app never does.
 */
internal interface ProductServer {
    /** AH's products for a name. */
    suspend fun searchProducts(text: String): ProductSearch

    /** AH's product [hit] with its label's values. */
    suspend fun ahProduct(hit: ProductHit): ProductLookup

    /** The product of [barcode] (digits only), at AH or else at Open Food Facts. */
    suspend fun productByBarcode(barcode: String): ProductLookup

    suspend fun createIngredient(input: IngredientInput): Ingredient

    suspend fun updateIngredient(id: Long, input: IngredientInput): Ingredient
}

/** The product form's server: these calls on this client. */
internal fun ApiClient.productServer(): ProductServer {
    val api = this
    return object : ProductServer {
        override suspend fun searchProducts(text: String) = api.searchProducts(text)
        override suspend fun ahProduct(hit: ProductHit) = api.ahProduct(hit)
        override suspend fun productByBarcode(barcode: String) = api.productByBarcode(barcode)
        override suspend fun createIngredient(input: IngredientInput) = api.createIngredient(input)
        override suspend fun updateIngredient(id: Long, input: IngredientInput) = api.updateIngredient(id, input)
    }
}
