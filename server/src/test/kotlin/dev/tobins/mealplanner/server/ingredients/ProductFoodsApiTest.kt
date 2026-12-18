package dev.tobins.mealplanner.server.ingredients

import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.LabelNutrition
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.ProductComparison
import dev.tobins.mealplanner.api.ProductScan
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.server.ServerConfig
import dev.tobins.mealplanner.server.TestTokens
import dev.tobins.mealplanner.server.ingredients.products.BarcodeSource
import dev.tobins.mealplanner.server.ingredients.products.ProductValues
import dev.tobins.mealplanner.server.ingredients.products.StoreListing
import dev.tobins.mealplanner.server.module
import dev.tobins.mealplanner.server.openDatabase
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Which of the account's foods a compared or scanned product already is (issue 715): the food made from the store's product
 * or with its barcode, the first made of several, and never one of the same name alone. That it is the account's own is in
 * `AccountsTest` (`aProductSavedAsAFoodIsThatFoodForItsAccountAlone`).
 */
class ProductFoodsApiTest {
    /** A store whose search lists [products] for every word and whose barcode call finds the one with that barcode. */
    private class Shop(override val store: Store, private val products: List<StoreListing>) : BarcodeSource {
        override suspend fun list(word: String) = products.map { it.copy(ean = it.ean.takeIf { store == Store.JUMBO }) }

        override suspend fun listing(barcode: String) = products.firstOrNull { it.ean == barcode }

        override suspend fun values(listing: StoreListing) = ProductValues.NONE
    }

    /** AH's search gives no barcode ([Shop.list] leaves it out); its barcode call does. */
    private val ah = Shop(Store.AH, listOf(product("4711", "8710400000017"), product("4712", "8710400000024")))

    /** Jumbo's numbers are letters and digits; one is the number of an AH product, which is no AH product. */
    private val jumbo = Shop(Store.JUMBO, listOf(product("123456PAK", "0012345678905"), product("4711", "8712345678906")))

    private fun product(id: String, ean: String) = StoreListing(id, "Wraps $id", ean = ean, values = ProductValues.NONE)

    private fun ApplicationTestBuilder.start(): HttpClient {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        application {
            module(config, openDatabase(config.databaseUrl).second, offerSources = emptyList(), priceSource = null, verifier = TestTokens, productSources = listOf(ah, jumbo))
        }
        return createClient {
            install(ContentNegotiation) { json() }
            defaultRequest {
                bearerAuth("alice")
                contentType(ContentType.Application.Json)
            }
        }
    }

    private val label = LabelNutrition(FoodBasis.PER_100_G, Nutrition(300.0, 20.0, null, null, null, null, null, null))

    /** A new food of the account named [name], its label's values from [source] (null: typed), saved with [barcode]. */
    private suspend fun HttpClient.food(name: String, source: String? = null, barcode: String? = null): Long =
        post("/api/ingredients") { setBody(IngredientInput(name, label = label.copy(source = source), barcode = barcode)) }.body<Ingredient>().id

    /** The account's food of each product of the comparison, by store and number (`AH 4711`). */
    private suspend fun HttpClient.compared(): Map<String, Long?> =
        get("/api/products/compare?q=wraps").body<ProductComparison>().products.associate { "${it.store} ${it.id}" to it.ingredientId }

    /** The account's food of each product of the scan of [barcode], by store and number (`AH 4711`). */
    private suspend fun HttpClient.scanned(barcode: String): Map<String, Long?> =
        get("/api/products/scan?barcode=$barcode").body<ProductScan>().products.associate { "${it.store} ${it.id}" to it.ingredientId }

    @Test
    fun aFoodOfTheProductsNameAloneIsNotTheProduct() = testApplication {
        val http = start()
        // Foods named as the products, made first, and one made from AH's product 4711 after them.
        http.food("Wraps 4711")
        http.food("Wraps 123456PAK", source = "typed by hand")
        val fromTheProduct = http.food("AH wraps", source = "ah:4711")

        val products = mapOf("AH 4711" to fromTheProduct, "AH 4712" to null, "JUMBO 123456PAK" to null, "JUMBO 4711" to null)
        assertEquals(products, http.compared())
        assertEquals(mapOf("AH 4711" to fromTheProduct), http.scanned("8710400000017"))
    }

    @Test
    fun aFoodIsTheProductItsLabelCameFromAtThatStoreOnly() = testApplication {
        val http = start()
        val changedByHand = http.food("AH wraps", source = "ah:4711;changed")
        val compared = http.compared()
        assertEquals(changedByHand, compared["AH 4711"])
        assertEquals(null, compared["JUMBO 4711"], "Jumbo's product of the same number is another product")
        assertEquals(changedByHand, http.scanned("8710400000017")["AH 4711"], "AH's product found by its barcode is the same product")
    }

    /** Issue 715: a Jumbo product's source names its sku, and only Jumbo's product of that sku is it. */
    @Test
    fun aFoodFromAJumboProductIsThatProductAtJumboOnly() = testApplication {
        val http = start()
        val fromJumbo = http.food("Jumbo wraps", source = "jumbo:4711")
        val sku = http.food("Jumbo wraps PAK", source = "jumbo:123456PAK;changed")
        val compared = http.compared()
        assertEquals(mapOf("AH 4711" to null, "AH 4712" to null, "JUMBO 123456PAK" to sku, "JUMBO 4711" to fromJumbo), compared, "AH's product of the same number is another product")
        assertEquals(mapOf("JUMBO 4711" to fromJumbo), http.scanned("8712345678906"))
    }

    @Test
    fun aBarcodeIsMatchedAsAScanReadsItAndSoIsAnOpenFoodFactsLabelOfIt() = testApplication {
        val http = start()
        // A 12-digit UPC-A is kept as its 13-digit EAN, which is what Jumbo lists.
        val upc = http.food("Jumbo wraps", barcode = "012345678905")
        val openFoodFacts = http.food("Wraps from Open Food Facts", source = "off:8712345678906")
        val compared = http.compared()
        assertEquals(upc, compared["JUMBO 123456PAK"])
        assertEquals(openFoodFacts, compared["JUMBO 4711"])
        assertEquals(null, compared["AH 4711"])
    }

    @Test
    fun ofSeveralFoodsThatAreTheProductTheFirstMadeIsIt() = testApplication {
        val http = start()
        val first = http.food("AH wraps", source = "ah:4711;changed")
        http.food("AH wraps (2)", source = "ah:4711")
        // A food with AH's product's barcode made before one with its source: the barcode's is first, once the scan gives it.
        val byBarcode = http.food("Volkoren wraps", barcode = "8710400000024")
        val bySource = http.food("AH volkoren wraps", source = "ah:4712")

        val compared = http.compared()
        assertEquals(first, compared["AH 4711"])
        assertEquals(bySource, compared["AH 4712"], "AH's search gives no barcode")
        assertEquals(mapOf("AH 4712" to byBarcode), http.scanned("8710400000024"))
    }
}
