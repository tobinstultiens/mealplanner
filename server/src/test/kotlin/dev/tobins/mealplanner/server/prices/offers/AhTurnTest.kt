package dev.tobins.mealplanner.server.prices.offers

import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.server.accounts.AccountStore
import dev.tobins.mealplanner.server.accounts.Identity
import dev.tobins.mealplanner.server.accounts.Logins
import dev.tobins.mealplanner.server.ingredients.FoodStore
import dev.tobins.mealplanner.server.ingredients.IngredientScope
import dev.tobins.mealplanner.server.ingredients.NevoFoods
import dev.tobins.mealplanner.server.ingredients.products.AheadAtStore
import dev.tobins.mealplanner.server.ingredients.products.AheadRun
import dev.tobins.mealplanner.server.ingredients.products.AhProducts
import dev.tobins.mealplanner.server.ingredients.products.ProductComparisons
import dev.tobins.mealplanner.server.ingredients.products.ProductFinder
import dev.tobins.mealplanner.server.ingredients.products.ProductScans
import dev.tobins.mealplanner.server.ingredients.products.ProductSearchStore
import dev.tobins.mealplanner.server.ingredients.products.ProductsAhead
import dev.tobins.mealplanner.server.ingredients.products.RecordedSources.Companion.recording
import dev.tobins.mealplanner.server.openDatabase
import dev.tobins.mealplanner.server.prices.AhPriceSource
import dev.tobins.mealplanner.server.prices.PriceScope
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Every call to AH waits in one turn (issue 687): the weekly price lookup, the night's fetch ahead (issue 690), a
 * comparison and a label lookup on one [AhApp], as `Application.kt` builds them, against AH's recorded answers. Each call takes [CALL] of the test's clock
 * and the pause is AH's own ([AhApp.PAUSE]), so nothing sleeps and nothing reaches AH.
 */
class AhTurnTest {
    /** A call as AH saw it: what was asked, and when it started and ended, in the test's milliseconds. */
    private data class Call(val what: String, val start: Long, val end: Long)

    private val calls = mutableListOf<Call>()
    private var inFlight = 0
    private var mostAtOnce = 0

    private val db = openDatabase("jdbc:sqlite::memory:").second
    private val foods = NevoFoods(FoodStore(db))

    /** AH as it answered (`/products`), each call [CALL] long; the token is not counted as a call of its own. */
    private fun TestScope.ah(): AhApp {
        val config = MockEngineConfig().apply {
            dispatcher = StandardTestDispatcher(testScheduler)
            addHandler { request ->
                val path = request.url.encodedPath
                if (path.endsWith("/token/anonymous")) return@addHandler respond("""{"access_token":"tok"}""", headers = JSON)
                val what = when {
                    path == "/graphql" -> "values " + Json.parseToJsonElement((request.body as TextContent).text).jsonObject
                        .getValue("variables").jsonObject.getValue("productId").jsonPrimitive.int
                    path.startsWith("/mobile-services/product/search/v1/gtin/") -> "barcode"
                    else -> "search " + request.url.parameters["query"]
                }
                val start = currentTime
                mostAtOnce = maxOf(mostAtOnce, ++inFlight)
                delay(CALL)
                inFlight--
                calls += Call(what, start, currentTime)
                val answer = when {
                    what.startsWith("values ") -> recording("ah-graphql-product-${what.removePrefix("values ")}.json") ?: recording("ah-graphql-unknown-id.json")
                    what == "barcode" -> recording("ah-gtin-$BARCODE.json")
                    else -> recording("ah-search-drinkyoghurt.json")
                }
                respond(answer!!, headers = JSON)
            }
        }
        return AhApp(HttpClient(MockEngine(config)), clock = testScheduler.timeSource)
    }

    /** The weekly price lookup of an account's [NAMES], one search each, on [ah]. */
    private fun lookupOn(ah: AhApp): suspend () -> Unit {
        val account = Logins(AccountStore(db)).resolve(Identity("a", "alice")).id
        val catalogue = IngredientScope(db, foods, account).catalogue
        NAMES.forEach { catalogue.create(IngredientInput(it)) }
        val lookup = PriceScope(db, emptyList(), AhPriceSource(ah), foods).lookup
        return { lookup.refresh(now = Instant.parse("2026-12-17T03:00:00Z")) }
    }

    /** The comparison of AH's products on [ah], fetched in the test's background. */
    private fun TestScope.comparisonsOn(ah: AhApp) =
        ProductComparisons(ProductSearchStore(db), listOf(AhProducts(ah)), Duration.ofDays(7), Duration.ofDays(90), backgroundScope) { NOW }

    /** The night's fetch ahead of [words] through [comparisons]: a new word is AH's search and the values of its 11 products, 12 calls. */
    private fun aheadOf(comparisons: ProductComparisons, vararg words: String) =
        ProductsAhead(comparisons, ProductSearchStore(db), { words.map { listOf(it) } }, ProductsAhead.WORDS_PER_NIGHT) { NOW }

    /** The lookup's calls: every search but the comparison's word's. */
    private fun lookupCalls() = calls.filter { it.what.startsWith("search ") && it.what != "search drinkyoghurt" }

    @Test
    fun withTheWeeklyLookupRunningAComparisonsCallsAndTheLookupsNeverOverlapAndKeepThePause() = runTest {
        val ah = ah()
        val lookup = lookupOn(ah)
        val comparisons = ProductComparisons(ProductSearchStore(db), listOf(AhProducts(ah)), Duration.ofDays(7), Duration.ofDays(90), backgroundScope) {
            Instant.parse("2026-12-17T12:00:00Z")
        }

        val run = launch { lookup() }
        delay(2_000)
        val compared = async { comparisons.compare(1L, "Drinkyoghurt", listOf(Store.AH)) }
        run.join()

        assertNull(compared.await().stores.single().problem)
        assertEquals(1, mostAtOnce, "never two calls at once")
        val pause = AhApp.PAUSE.toMillis()
        for ((before, after) in calls.zipWithNext()) {
            assertTrue(after.start >= before.end + pause, "${after.what} at ${after.start}, ${before.what} ended at ${before.end}")
        }
        assertEquals(NAMES.size, lookupCalls().size, "one search per name, as before")
        val comparison = calls.indices.filter { calls[it].what == "search drinkyoghurt" || calls[it].what.startsWith("values") }
        assertTrue(comparison.size > 2, "the search and its products' values: ${calls.map { it.what }}")
        assertEquals((comparison.first()..comparison.last()).toList(), comparison, "the comparison's calls follow each other")
        assertTrue(comparison.first() > 0 && comparison.last() < calls.size - 1, "while the lookup runs: ${calls.map { it.what }}")
    }

    @Test
    fun aLabelLookupAskedDuringTheWeeklyRunIsAnsweredAfterTheCallInFlightNotAfterTheRun() = runTest {
        val ah = ah()
        val lookup = lookupOn(ah)
        val finder = ProductFinder(AhProducts(ah), null)

        val run = launch { lookup() }
        // The lookup's fourth search is in flight from 2100 to 2300.
        delay(3 * (CALL + AhApp.PAUSE.toMillis()) + 100)
        val asked = currentTime
        val found = finder.barcode(BARCODE)
        val answered = currentTime
        run.join()

        assertEquals("Optimel Drinkyoghurt framboos", found.product?.name)
        val meanwhile = lookupCalls().filter { it.end > asked && it.start < answered }
        assertEquals(1, meanwhile.size, "only the search in flight: ${calls.map { it.what }}")
        assertEquals(100 + 2 * (AhApp.PAUSE.toMillis() + CALL), answered - asked, "the rest of that call, then the barcode and the table, each after the pause")
        assertTrue(lookupCalls().count { it.start > answered } >= NAMES.size - 5, "most of the run was still to come")
    }

    @Test
    fun aComparisonAskedDuringTheNightsFetchIsAnsweredAfterTheCallInFlightNotAfterTheRunsWord() = runTest {
        val comparisons = comparisonsOn(ah())
        val run = launch { aheadOf(comparisons, "kipfilet", "rijst", "wraps").run() }
        // The run's first word: its fourth call (a product's values) is in flight from 2100 to 2300, and eight more follow.
        delay(3 * (CALL + PAUSE) + 100)
        val asked = currentTime
        val answer = comparisons.compare(1L, "Kwark", listOf(Store.AH))
        val answered = currentTime
        run.join()

        assertNull(answer.stores.single().problem)
        assertEquals(11, answer.products.size)
        val meanwhile = calls.filter { it.end > asked && it.start < answered }
        assertEquals(1, meanwhile.count { it.start < asked }, "of the run's calls only the one in flight: ${calls.map { it.what }}")
        assertEquals(12, meanwhile.count { it.start >= asked }, "then the search and its products' values, all the person's")
        assertEquals(100 + 12 * (PAUSE + CALL), answered - asked, "the rest of that call, then twelve calls, each after the pause")
        assertEquals(1, mostAtOnce, "never two calls at once")
        assertEquals(3, calls.count { it.what in setOf("search kipfilet", "search rijst", "search wraps") }, "the run went on after it")
    }

    @Test
    fun aScanAskedDuringTheNightsFetchIsAnsweredAfterTheCallInFlightNotAfterTheRunsWord() = runTest {
        val ah = ah()
        val comparisons = comparisonsOn(ah)
        val scans = ProductScans(ProductSearchStore(db), listOf(AhProducts(ah)), ProductFinder(AhProducts(ah), null), Duration.ofDays(90), backgroundScope) { NOW }
        val run = launch { aheadOf(comparisons, "kipfilet", "rijst", "wraps").run() }
        // The run's first word: its fourth call (a product's values) is in flight from 2100 to 2300, and eight more follow.
        delay(3 * (CALL + PAUSE) + 100)
        val asked = currentTime
        val answer = scans.scan(1L, BARCODE)
        val answered = currentTime
        run.join()

        assertEquals(listOf(Store.AH), answer.products.map { it.store })
        assertEquals("Optimel Drinkyoghurt framboos", answer.products.single().name)
        val meanwhile = calls.filter { it.end > asked && it.start < answered }
        assertEquals(1, meanwhile.count { it.start < asked }, "of the run's calls only the one in flight: ${calls.map { it.what }}")
        assertEquals(listOf("barcode", "values"), meanwhile.filter { it.start >= asked }.map { it.what.substringBefore(' ') }, "the barcode and its values, both the person's")
        assertEquals(100 + 2 * (PAUSE + CALL), answered - asked, "the rest of that call, then two calls, each after the pause")
        assertEquals(1, mostAtOnce, "never two calls at once")
        assertEquals(3, calls.count { it.what in setOf("search kipfilet", "search rijst", "search wraps") }, "the run went on after it")
    }

    @Test
    fun aPersonWhoAsksTheWordTheNightIsFetchingHasItsCallsMadeAsAPersonsFromThenOn() = runTest {
        val comparisons = comparisonsOn(ah())
        var night: AheadRun? = null
        val run = launch { night = aheadOf(comparisons, "kipfilet").run() }
        // The run's fourth call is in flight; Bob asks a new word of twelve calls, and Alice the word the run is fetching.
        delay(3 * (CALL + PAUSE) + 100)
        val bob = async { comparisons.compare(2L, "kwark", listOf(Store.AH)).also { assertNull(it.stores.single().problem) }; currentTime }
        val alice = async { comparisons.compare(1L, "kipfilet", listOf(Store.AH)).also { assertEquals(11, it.products.size) }; currentTime }
        run.join()

        // As a background run's, the run's eight calls left would wait for all of Bob's; as a person's they take turns with his.
        assertTrue(alice.await() < bob.await(), "Alice answered at ${alice.await()}, Bob at ${bob.await()}: ${calls.map { it.what }}")
        assertEquals(listOf(AheadAtStore(Store.AH, 1, 1, 0, false)), night?.stores, "the run's word, fetched once for both")
        assertEquals(1, calls.count { it.what == "search kipfilet" })
        assertEquals(1, mostAtOnce)
    }

    private companion object {
        val NOW: Instant = Instant.parse("2026-12-18T03:00:00Z")
        val PAUSE = AhApp.PAUSE.toMillis()
        const val CALL = 200L
        const val BARCODE = "8712800035626"
        val NAMES = listOf("Kipfilet", "Uien", "Tofu", "Kwark", "Melk", "Wraps", "Rijst", "Pasta", "Tomaten", "Paprika", "Spinazie", "Eieren")
        val JSON = headersOf(HttpHeaders.ContentType, "application/json")
    }
}
