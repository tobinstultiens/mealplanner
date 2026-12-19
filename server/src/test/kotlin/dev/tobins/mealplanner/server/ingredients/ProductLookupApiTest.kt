package dev.tobins.mealplanner.server.ingredients

import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.PackSize
import dev.tobins.mealplanner.api.ProductLookup
import dev.tobins.mealplanner.api.ProductScan
import dev.tobins.mealplanner.api.ProductSearch
import dev.tobins.mealplanner.api.ScannedFood
import dev.tobins.mealplanner.nutrition.Salt
import dev.tobins.mealplanner.released.api.LabelSource
import dev.tobins.mealplanner.server.ServerConfig
import dev.tobins.mealplanner.server.TestTokens
import dev.tobins.mealplanner.server.ingredients.products.RecordedSources
import dev.tobins.mealplanner.server.module
import dev.tobins.mealplanner.server.openDatabase
import dev.tobins.mealplanner.server.releasedJson
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import dev.tobins.mealplanner.released.api.ProductLookup as ReleasedProductLookup

/**
 * The routes of the product lookup (issue 354), on the recorded answers of the sources: behind the login, checked input, nothing
 * saved; and a barcode only Jumbo has, found as the scan in the shop finds it (issue 747).
 */
class ProductLookupApiTest {
    private val sources = RecordedSources()

    private fun ApplicationTestBuilder.start(): HttpClient {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        application {
            module(
                config, openDatabase(config.databaseUrl).second, offerSources = emptyList(), priceSource = null,
                verifier = TestTokens, products = sources.finder(), productSources = listOf(sources.ah, sources.jumbo),
            )
        }
        return createClient { install(ContentNegotiation) { json() } }
    }

    @Test
    fun anyAccountLooksAProductUpByNameIdAndBarcodeAndNothingIsSaved() = testApplication {
        val http = start()
        val before = http.get("/api/ingredients") { bearerAuth("t") }.body<List<Ingredient>>()

        val search = http.get("/api/products/search") { bearerAuth("t"); parameter("q", "drinkyoghurt") }.body<ProductSearch>()
        assertEquals("Optimel Drinkyoghurt framboos", search.products.first().name)
        val picked = http.get("/api/products/ah/${search.products.first().id}") { bearerAuth("bob") }.body<ProductLookup>()
        assertEquals(FoodBasis.PER_100_ML, picked.product!!.basis)
        val scanned = http.get("/api/products/barcode/8712800035626") { bearerAuth("bob") }.body<ProductLookup>()
        assertEquals("ah:61758", scanned.product!!.source)

        assertEquals(before, http.get("/api/ingredients") { bearerAuth("t") }.body<List<Ingredient>>())
    }

    @Test
    fun aBarcodeOnlyJumboKnowsIsAnsweredWithJumbosProductAndItsValuesAsTheDiarysScanAsksIt() = testApplication {
        val http = start()
        sources.unknownAtAh += JUMBO_ONLY
        // The diary's scan asks for the account's own food first, and then, as the account has none, for the product.
        assertEquals(ScannedFood(), http.get("/api/diary/barcode/$JUMBO_ONLY") { bearerAuth("t") }.body<ScannedFood>())
        val found = http.get("/api/products/barcode/$JUMBO_ONLY") { bearerAuth("t") }.body<ProductLookup>()

        assertEquals(emptyList(), found.problems, "AH and Open Food Facts do not have it, which is no problem")
        val wraps = found.product!!
        assertEquals("jumbo:81319ZK", wraps.source)
        assertEquals("Santa Maria Tortilla Wraps Medium 8 Stuks 320 g", wraps.name)
        assertEquals(FoodBasis.PER_100_G, wraps.basis)
        assertEquals(Nutrition(297.0, 8.5, 5.0, 1.0, 53.0, 1.5, null, Salt.sodiumMg(1.4)), wraps.per100)
        assertEquals(PackSize(grams = 320.0), wraps.pack)
        assertEquals(1, sources.jumboRequests.size)
    }

    @Test
    fun aJumboPackOfPiecesIsAnsweredWithHowManyAndTheWeightOfOne() = testApplication {
        val http = start()
        val found = http.get("/api/products/barcode/$JUMBO_MINI_WRAPS") { bearerAuth("t") }.body<ProductLookup>()

        val wraps = found.product!!
        assertEquals("jumbo:779649ZK", wraps.source)
        assertEquals(PackSize(grams = 232.0), wraps.pack)
        assertEquals(8, wraps.pieces)
        assertEquals(PackSize(grams = 29.0), wraps.piece)
    }

    @Test
    fun aPackThatCountsNoPiecesIsAnsweredWithoutAPiece() = testApplication {
        val http = start()
        val bottle = http.get("/api/products/barcode/8712800035626") { bearerAuth("t") }.body<ProductLookup>().product!!

        assertEquals(PackSize(ml = 1000.0), bottle.pack)
        assertNull(bottle.pieces)
        assertNull(bottle.piece)
    }

    @Test
    fun theInstalledAppReadsJumbosProductAsFromJumbo() = testApplication {
        val http = start()
        sources.unknownAtAh += JUMBO_ONLY
        val text = http.get("/api/products/barcode/$JUMBO_ONLY") { bearerAuth("t") }.bodyAsText()

        val found = releasedJson.decodeFromString<ReleasedProductLookup>(text).product!!
        assertEquals(LabelSource.Origin.JUMBO, LabelSource.parse(found.source)!!.origin)
        assertEquals(297.0, found.per100.kcal)
    }

    @Test
    fun theInstalledAppReadsAProductWithItsPiecesAsBefore() = testApplication {
        val http = start()
        val text = http.get("/api/products/barcode/$JUMBO_MINI_WRAPS") { bearerAuth("t") }.bodyAsText()

        assertTrue("\"piece\"" in text, text)
        val found = releasedJson.decodeFromString<ReleasedProductLookup>(text).product!!
        assertEquals(282.0, found.per100.kcal)
        assertEquals(232.0, found.pack!!.grams)
    }

    @Test
    fun jumboIsAskedNoMoreOftenThanByTheScanInTheShop() = testApplication {
        val http = start()
        sources.unknownAtAh += JUMBO_ONLY
        http.get("/api/products/scan") { bearerAuth("t"); parameter("barcode", JUMBO_ONLY) }.body<ProductScan>()
        assertEquals(1, sources.jumboRequests.size)

        val found = http.get("/api/products/barcode/$JUMBO_ONLY") { bearerAuth("bob") }.body<ProductLookup>()
        assertEquals("jumbo:81319ZK", found.product!!.source)
        assertEquals(1, sources.jumboRequests.size, "what the scan stored answers, for any account")
    }

    @Test
    fun aBarcodeAhKnowsIsAnsweredAsBeforeAndJumboIsNotAsked() = testApplication {
        val http = start()
        val before = RecordedSources().finder().barcode("8712800035626")

        val found = http.get("/api/products/barcode/8712800035626") { bearerAuth("t") }.body<ProductLookup>()

        assertEquals(before, found)
        assertEquals("ah:61758", found.product!!.source)
        assertEquals(31.0, found.product!!.per100.kcal)
        assertTrue(sources.jumboRequests.isEmpty())
    }

    @Test
    fun theContactForOpenFoodFactsIsASettingAndBlankIsNone() {
        assertEquals("owner@example.org", ServerConfig.fromEnv(mapOf("MEALPLANNER_OPENFOODFACTS_CONTACT" to " owner@example.org ")).openFoodFactsContact)
        assertNull(ServerConfig.fromEnv(mapOf("MEALPLANNER_OPENFOODFACTS_CONTACT" to " ")).openFoodFactsContact)
        assertNull(ServerConfig.fromEnv(emptyMap()).openFoodFactsContact)
    }

    @Test
    fun withoutALoginNothingIsAsked() = testApplication {
        val http = start()
        assertEquals(HttpStatusCode.Unauthorized, http.get("/api/products/search") { parameter("q", "drinkyoghurt") }.status)
        assertEquals(HttpStatusCode.Unauthorized, http.get("/api/products/barcode/8712800035626").status)
        assertEquals(HttpStatusCode.Unauthorized, http.get("/api/products/ah/61758").status)
        assertEquals(emptyList(), sources.requests)
    }

    @Test
    fun inputThatIsNoBarcodeIdOrSearchIsRefusedBeforeASourceIsAsked() = testApplication {
        val http = start()
        for (path in listOf("/api/products/barcode/123", "/api/products/barcode/8712800035626%2F..", "/api/products/ah/abc", "/api/products/ah/61758?packOf=x", "/api/products/search?q=a", "/api/products/search")) {
            assertEquals(HttpStatusCode.BadRequest, http.get(path) { bearerAuth("t") }.status, path)
        }
        assertEquals(emptyList(), sources.requests)
    }

    private companion object {
        /** Santa Maria's wraps, recorded at AH and at Jumbo with its table; a test that makes AH not know them has them at Jumbo only. */
        const val JUMBO_ONLY = "7311310331276"

        /** Jumbo's own mini wraps, 8 in 232 g, recorded at Jumbo only, as `jumbo-search-tortilla-wraps.json` has them. */
        const val JUMBO_MINI_WRAPS = "8726900008244"
    }
}
