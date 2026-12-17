package dev.tobins.mealplanner.server.ingredients

import dev.tobins.mealplanner.api.ProductComparison
import dev.tobins.mealplanner.api.ProductVerdict
import dev.tobins.mealplanner.api.ProductVerdictInput
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.server.ServerConfig
import dev.tobins.mealplanner.server.TestTokens
import dev.tobins.mealplanner.server.ingredients.products.ProductSource
import dev.tobins.mealplanner.server.ingredients.products.ProductValues
import dev.tobins.mealplanner.server.ingredients.products.ProductVerdicts
import dev.tobins.mealplanner.server.ingredients.products.StoreListing
import dev.tobins.mealplanner.server.module
import dev.tobins.mealplanner.server.openDatabase
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

/** An account's verdicts on the compared products (issue 681): kept, changed and taken back, and shown with every later comparison. */
class ProductVerdictApiTest {
    private val now = Instant.parse("2026-12-17T12:00:00Z")

    /** AH's products for a word: the word's own list of [lists], else products 1 and 2. */
    private val lists = mutableMapOf<String, List<String>>()

    private val ah = object : ProductSource {
        override val store = Store.AH

        override suspend fun list(word: String) = lists[word].orEmpty().ifEmpty { listOf("1", "2") }.map { StoreListing(it, "Wraps $it", values = ProductValues.NONE) }

        override suspend fun values(listing: StoreListing) = error("The list gives the values")
    }

    private fun ApplicationTestBuilder.start(): HttpClient {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        application {
            module(config, openDatabase(config.databaseUrl).second, offerSources = emptyList(), priceSource = null, verifier = TestTokens, productSources = listOf(ah), now = { now })
        }
        return createClient {
            install(ContentNegotiation) { json() }
            defaultRequest {
                bearerAuth("alice")
                contentType(ContentType.Application.Json)
            }
        }
    }

    private suspend fun HttpClient.verdicts(word: String): Map<String, ProductVerdict?> =
        get("/api/products/compare?q=$word").body<ProductComparison>().products.associate { it.id to it.verdict }

    private suspend fun HttpClient.give(id: String, verdict: ProductVerdict, store: String = "AH") =
        put("/api/products/$store/$id/verdict") { setBody(ProductVerdictInput(verdict)) }.status

    @Test
    fun aVerdictIsKeptChangedAndTakenBackAndShowsInEveryLaterComparison() = testApplication {
        val http = start()
        assertEquals(mapOf("1" to null, "2" to null), http.verdicts("wraps"))

        assertEquals(HttpStatusCode.NoContent, http.give("2", ProductVerdict.NOT_AGAIN))
        assertEquals(mapOf("1" to null, "2" to ProductVerdict.NOT_AGAIN), http.verdicts("wraps"))
        assertEquals(mapOf("1" to null, "2" to ProductVerdict.NOT_AGAIN), http.verdicts("tortilla"), "another word listing the product")

        assertEquals(HttpStatusCode.NoContent, http.give("2", ProductVerdict.GOOD))
        assertEquals(HttpStatusCode.NoContent, http.give("1", ProductVerdict.FINE, store = "ah"))
        assertEquals(mapOf("1" to ProductVerdict.FINE, "2" to ProductVerdict.GOOD), http.verdicts("wraps"))

        assertEquals(HttpStatusCode.NoContent, http.delete("/api/products/AH/2/verdict").status)
        assertEquals(HttpStatusCode.NoContent, http.delete("/api/products/AH/2/verdict").status, "taken back twice")
        assertEquals(mapOf("1" to ProductVerdict.FINE, "2" to null), http.verdicts("wraps"))
    }

    @Test
    fun aVerdictOnAProductNoLongerListedDoesNoHarmAndShowsWhenItComesBack() = testApplication {
        val http = start()
        lists["gone"] = listOf("1")
        lists["back"] = listOf("3", "2")
        assertEquals(HttpStatusCode.NoContent, http.give("2", ProductVerdict.NOT_AGAIN))
        assertEquals(HttpStatusCode.NoContent, http.give("never-listed", ProductVerdict.GOOD))

        assertEquals(mapOf("1" to null), http.verdicts("gone"))
        assertEquals(mapOf("3" to null, "2" to ProductVerdict.NOT_AGAIN), http.verdicts("back"))
    }

    @Test
    fun anUnknownStoreAnEmptyOrOverlongNumberOrAnUnknownVerdictIsRefused() = testApplication {
        val http = start()
        assertEquals(HttpStatusCode.BadRequest, http.give("1", ProductVerdict.GOOD, store = "bogus"))
        assertEquals(HttpStatusCode.BadRequest, http.delete("/api/products/bogus/1/verdict").status)
        assertEquals(HttpStatusCode.BadRequest, http.give("%20", ProductVerdict.GOOD))
        assertEquals(HttpStatusCode.BadRequest, http.delete("/api/products/AH/%20/verdict").status)
        assertEquals(HttpStatusCode.BadRequest, http.give("1".repeat(ProductVerdicts.MAX_ID + 1), ProductVerdict.GOOD))
        assertEquals(HttpStatusCode.BadRequest, http.put("/api/products/AH/1/verdict") { setBody("""{"verdict":"MEH"}""") }.status)
        assertEquals(HttpStatusCode.BadRequest, http.put("/api/products/AH/1/verdict") { setBody("{}") }.status)
        assertEquals(HttpStatusCode.Unauthorized, createClient {}.put("/api/products/AH/1/verdict").status)
        assertEquals(mapOf("1" to null, "2" to null), http.verdicts("wraps"))
    }
}
