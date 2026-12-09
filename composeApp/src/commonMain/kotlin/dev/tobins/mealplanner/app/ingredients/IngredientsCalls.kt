package dev.tobins.mealplanner.app.ingredients

import dev.tobins.mealplanner.api.FoodDataset
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.ProductHit
import dev.tobins.mealplanner.api.ProductLookup
import dev.tobins.mealplanner.api.ProductSearch
import dev.tobins.mealplanner.app.ApiClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart

/*
 * The ingredients' server calls: the catalogue, products and foods.
 * They are extensions of [ApiClient], which keeps the address, the login, the errors and the retries for all of them.
 */

/** Replaces ingredient [id] with [input], such as a product with the values of its label and its portions (issue 351). */
suspend fun ApiClient.updateIngredient(id: Long, input: IngredientInput): Ingredient = http.put("api/ingredients/$id") {
    contentType(ContentType.Application.Json)
    setBody(input)
}.body()

/** AH's products for a name, to fill the product form with one of (issue 354). */
suspend fun ApiClient.searchProducts(text: String): ProductSearch = http.get("api/products/search") { parameter("q", text) }.body()

/** AH's product [hit] with its label's values; of a multi-pack, its single item. */
suspend fun ApiClient.ahProduct(hit: ProductHit): ProductLookup =
    http.get("api/products/ah/${hit.id}") { hit.packOf?.let { parameter("packOf", it) } }.body()

/** The product of [barcode] (digits only), at AH or else at Open Food Facts. */
suspend fun ApiClient.productByBarcode(barcode: String): ProductLookup = http.get("api/products/barcode/${barcode.encodeURLPathPart()}").body()

suspend fun ApiClient.foodDataset(): FoodDataset = http.get("api/foods/dataset").body()
