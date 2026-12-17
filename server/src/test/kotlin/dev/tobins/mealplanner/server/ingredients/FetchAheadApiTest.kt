package dev.tobins.mealplanner.server.ingredients

import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.server.FetchAheadHealth
import dev.tobins.mealplanner.server.ServerConfig
import dev.tobins.mealplanner.server.TestTokens
import dev.tobins.mealplanner.server.ingredients.products.AheadAtStore
import dev.tobins.mealplanner.server.ingredients.products.AheadRun
import dev.tobins.mealplanner.server.ingredients.products.OneNight
import dev.tobins.mealplanner.server.ingredients.products.WordStore
import dev.tobins.mealplanner.server.module
import dev.tobins.mealplanner.server.openDatabase
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/**
 * The night's fetch ahead (issue 690) as the server runs it: its settings, the night it waits for, and what the health
 * page (`GET /health/fetch-ahead`) says, on stores that answer any word.
 */
class FetchAheadApiTest {
    private val ah = WordStore(Store.AH)
    private val jumbo = WordStore(Store.JUMBO)
    private val night = OneNight()
    private val now = Instant.parse("2026-12-18T03:00:00Z")

    private fun ApplicationTestBuilder.start(on: Boolean): HttpClient {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null, fetchAhead = on)
        application {
            module(
                config, openDatabase(config.databaseUrl).second, offerSources = emptyList(), priceSource = null,
                verifier = TestTokens, productSources = listOf(ah, jumbo), now = { now }, night = night.night,
            )
        }
        return createClient { install(ContentNegotiation) { json() } }
    }

    @Test
    fun theFetchIsOnAtFourWithFiftyWordsUnlessSetAndAnythingElseStopsTheStart() {
        val unset = ServerConfig.fromEnv(emptyMap())
        assertEquals(Triple(true, 4, 50), Triple(unset.fetchAhead, unset.fetchAheadHour, unset.fetchAheadWords))
        assertFalse(ServerConfig(port = 0, databaseUrl = "", cookingRepo = null).fetchAhead, "off where a test builds the settings")
        for (off in listOf("false", "OFF", " 0 ")) assertFalse(ServerConfig.fromEnv(mapOf("MEALPLANNER_FETCH_AHEAD" to off)).fetchAhead, off)
        val set = ServerConfig.fromEnv(mapOf("MEALPLANNER_FETCH_AHEAD_HOUR" to " 0 ", "MEALPLANNER_FETCH_AHEAD_WORDS" to "200"))
        assertEquals(0 to 200, set.fetchAheadHour to set.fetchAheadWords)
        assertEquals(4, ServerConfig.fromEnv(mapOf("MEALPLANNER_FETCH_AHEAD_HOUR" to " ")).fetchAheadHour)
        for (wrong in listOf("24", "-1", "3.5", "four")) {
            assertFailsWith<IllegalArgumentException>(wrong) { ServerConfig.fromEnv(mapOf("MEALPLANNER_FETCH_AHEAD_HOUR" to wrong)) }
        }
        for (wrong in listOf("0", "-5", "1.5", "many")) {
            assertFailsWith<IllegalArgumentException>(wrong) { ServerConfig.fromEnv(mapOf("MEALPLANNER_FETCH_AHEAD_WORDS" to wrong)) }
        }
    }

    @Test
    fun withTheFetchOnTheHealthPageSaysWhenItLastRanAndHowManyWordsItFetched() = testApplication {
        val http = start(on = true)
        suspend fun health() = http.get("/health/fetch-ahead").body<FetchAheadHealth>()
        assertEquals(FetchAheadHealth(on = true, hour = 4, wordsPerNight = 50, running = false, lastRun = null), health())
        http.post("/api/ingredients") { bearerAuth("alice"); contentType(ContentType.Application.Json); setBody(IngredientInput("Kipfilet")) }
        http.post("/api/recipes") { bearerAuth("alice"); contentType(ContentType.Application.Json); setBody(RecipeInput("Stew", 2, "300 | g | kipfilet", "Stew.")) }

        night.pass()

        assertEquals(listOf("kipfilet"), ah.asked)
        assertEquals(listOf("kipfilet"), jumbo.asked)
        val stores = listOf(AheadAtStore(Store.AH, 1, 1, 0, false), AheadAtStore(Store.JUMBO, 1, 1, 0, false))
        assertEquals(FetchAheadHealth(true, 4, 50, false, AheadRun(now.toString(), now.toString(), 1, stores)), health())
    }

    @Test
    fun withTheFetchOffNoNightIsWaitedForAndTheHealthPageSaysSo() = testApplication {
        val http = start(on = false)

        assertEquals(FetchAheadHealth(on = false, hour = 4, wordsPerNight = 50, running = false, lastRun = null), http.get("/health/fetch-ahead").body())
        assertFalse(night.waited)
    }
}
