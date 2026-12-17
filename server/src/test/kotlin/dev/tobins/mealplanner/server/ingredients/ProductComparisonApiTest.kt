package dev.tobins.mealplanner.server.ingredients

import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.ProductComparison
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.StoreSearch
import dev.tobins.mealplanner.server.ServerConfig
import dev.tobins.mealplanner.server.TestTokens
import dev.tobins.mealplanner.server.ingredients.products.ProductComparisons
import dev.tobins.mealplanner.server.ingredients.products.RecordedSources
import dev.tobins.mealplanner.server.module
import dev.tobins.mealplanner.server.openDatabase
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** `GET /api/products/compare` (issue 678) on AH's recorded answers: behind the login, checked input, the setting. */
class ProductComparisonApiTest {
    private val sources = RecordedSources()

    private val now = Instant.parse("2026-12-17T12:00:00Z")

    private fun ApplicationTestBuilder.start(): HttpClient {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        application {
            module(
                config, openDatabase(config.databaseUrl).second, offerSources = emptyList(), priceSource = null,
                verifier = TestTokens, productSources = listOf(sources.ah), now = { now },
            )
        }
        return createClient { install(ContentNegotiation) { json() } }
    }

    @Test
    fun anAccountGetsAhsProductsForAWordWithTheirValues() = testApplication {
        val http = start()

        val answer = http.get("/api/products/compare") { bearerAuth("alice"); parameter("q", "Drinkyoghurt") }.body<ProductComparison>()

        assertEquals("drinkyoghurt", answer.query)
        assertEquals(listOf(StoreSearch(Store.AH, now.toString())), answer.stores)
        assertEquals(11, answer.products.size)
        assertEquals(FoodBasis.PER_100_ML, answer.products.first().basis)
        assertEquals(31.0, answer.products.first().per100.kcal)
    }

    @Test
    fun withoutALoginOrWithAWordThatIsNoneNothingIsAsked() = testApplication {
        val http = start()
        assertEquals(HttpStatusCode.Unauthorized, http.get("/api/products/compare") { parameter("q", "drinkyoghurt") }.status)
        for (word in listOf(null, "a", " ", "x".repeat(81))) {
            assertEquals(HttpStatusCode.BadRequest, http.get("/api/products/compare") { bearerAuth("alice"); word?.let { parameter("q", it) } }.status, word)
        }
        assertEquals(emptyList(), sources.requests)
    }

    @Test
    fun theTimeAWordIsAnsweredFromWhatIsStoredIsASettingInWholeDays() {
        assertEquals(ProductComparisons.FRESH_FOR, ServerConfig.fromEnv(emptyMap()).productFreshFor)
        assertEquals(Duration.ofDays(7), ProductComparisons.FRESH_FOR)
        assertEquals(Duration.ofDays(3), ServerConfig.fromEnv(mapOf("MEALPLANNER_PRODUCT_DAYS" to " 3 ")).productFreshFor)
        assertEquals(ProductComparisons.FRESH_FOR, ServerConfig.fromEnv(mapOf("MEALPLANNER_PRODUCT_DAYS" to " ")).productFreshFor)
        for (wrong in listOf("0", "-1", "1.5", "a week")) {
            assertFailsWith<IllegalArgumentException>(wrong) { ServerConfig.fromEnv(mapOf("MEALPLANNER_PRODUCT_DAYS" to wrong)) }
        }
    }
}
