package dev.tobins.mealplanner.server.ingredients.products

import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.PackSize
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.StoreSearch
import dev.tobins.mealplanner.api.StoreSearchProblem
import dev.tobins.mealplanner.nutrition.Salt
import app.cash.sqldelight.db.QueryResult
import dev.tobins.mealplanner.server.openDatabase
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.time.Duration
import java.time.Instant
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The stores' products for a word with their values (issue 678): read from AH's recorded answers ([RecordedSources]),
 * stored, answered again without a call within the time, and fetched with the store's politeness, on a fake clock and
 * fake stores. No test reaches a store.
 */
class ProductComparisonsTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val opened = openDatabase("jdbc:sqlite::memory:")
    private val db = opened.second

    /** Runs [sql] as the sqlite3 shell would: without foreign keys, so that no deletion cascades. */
    private fun withoutForeignKeys(sql: String) {
        val driver = opened.first
        driver.execute(null, "PRAGMA foreign_keys = OFF", 0)
        try {
            driver.execute(null, sql, 0)
        } finally {
            driver.execute(null, "PRAGMA foreign_keys = ON", 0)
        }
    }

    /** How many hits of [word] the table has, whether or not their list and products are there. */
    private fun hitCount(word: String): Long = opened.first.executeQuery(
        null, "SELECT count(*) FROM productSearchHit WHERE word = '$word'", { row -> row.next(); QueryResult.Value(row.getLong(0)!!) }, 0,
    ).value

    /** The time the comparison goes by; moved on by a test. */
    private var now: Instant = Instant.parse("2026-12-17T12:00:00Z")

    private val alice = 1L
    private val bob = 2L

    @AfterTest
    fun stop() = scope.cancel()

    private fun comparisons(vararg sources: ProductSource) = ProductComparisons(ProductSearchStore(db), sources.toList(), Duration.ofDays(7), Duration.ofDays(90), scope) { now }

    /** AH as it answered for "drinkyoghurt", with the price and picture its search gives (the recording left them out). */
    private val recorded = RecordedSources().apply {
        ahEdit = {
            it.replace(
                "\"webshopId\": 61758,",
                "\"webshopId\": 61758, \"priceBeforeBonus\": 1.29, \"images\": [{\"width\": 200, \"height\": 200, " +
                    "\"url\": \"https://static.ah.nl/dam/product/AHI_61758?rendition=200x200_JPG\"}],",
            )
        }
    }

    /** The calls to AH but the token's, as `path`. */
    private fun ahCalls() = recorded.requests.map { it.substringAfter(' ') }.filterNot { it.endsWith("/token/anonymous") }

    @Test
    fun aWordGivesAhsProductsWithTheirValuesAndPrices() = runBlocking {
        val answer = comparisons(recorded.ah).compare(alice, "drinkyoghurt")

        assertEquals("drinkyoghurt", answer.query)
        assertEquals(listOf(StoreSearch(Store.AH, now.toString())), answer.stores)
        // AH's order, every product of its search; the 4-pack by its own number.
        assertEquals(
            listOf("61758", "129244", "141708", "456324", "609144", "440374", "456336", "194067", "608524", "593114", "447765"),
            answer.products.map { it.id },
        )
        assertTrue(answer.products.all { it.store == Store.AH && it.fetchedAt == now.toString() })
        val framboos = answer.products.first()
        assertEquals("Optimel Drinkyoghurt framboos", framboos.name)
        assertEquals("Optimel", framboos.brand)
        assertEquals("1 l", framboos.packSize)
        assertEquals(1.29, framboos.priceEur)
        assertEquals("https://static.ah.nl/dam/product/AHI_61758?rendition=200x200_JPG", framboos.imageUrl)
        assertEquals(FoodBasis.PER_100_ML, framboos.basis)
        assertEquals(Nutrition(31.0, 3.1, 0.0, 0.0, 3.8, 3.2, null, Salt.sodiumMg(0.08)), framboos.per100)
        assertEquals(PackSize(ml = 1000.0), framboos.pack)
        // One search, then one call for the table of each product (of the 4-pack, that of one of its items).
        assertEquals(listOf("/mobile-services/product/search/v2") + List(11) { "/graphql" }, ahCalls())
    }

    @Test
    fun aMultiPackGivesTheValuesOfOneItemAndEachItemIsAPiece() = runBlocking {
        val pack = comparisons(recorded.ah).compare(alice, "drinkyoghurt").products.single { it.id == "609144" }

        assertEquals("Optimel Proteine extra framboos aardbei 4-pack", pack.name)
        assertEquals("4 stuks", pack.packSize)
        assertEquals(55.0, pack.per100.kcal)
        assertEquals(1.6, pack.per100.fibreG)
        assertEquals(4, pack.pieces)
        assertEquals(PackSize(ml = 330.0), pack.piece)
        assertEquals(PackSize(ml = 1320.0), pack.pack)
    }

    @Test
    fun aPackThatCountsNoPiecesGivesNoPiece() = runBlocking {
        val bottle = comparisons(recorded.ah).compare(alice, "drinkyoghurt").products.first()

        assertEquals(PackSize(ml = 1000.0), bottle.pack)
        assertNull(bottle.pieces)
        assertNull(bottle.piece)
    }

    @Test
    fun aProductWithoutATableIsListedWithoutValues() = runBlocking {
        // The 4-pack listed as a product of its own, whose recorded answer has no table (`tradeItem: null`).
        val edit = recorded.ahEdit
        recorded.ahEdit = { edit(it).replace("\"isVirtualBundle\": true,", "\"isVirtualBundle\": false,") }

        val pack = comparisons(recorded.ah).compare(alice, "drinkyoghurt").products.single { it.id == "609144" }

        assertEquals("Optimel Proteine extra framboos aardbei 4-pack", pack.name)
        assertNull(pack.basis)
        assertEquals(Nutrition(null, null, null, null, null, null, null, null), pack.per100)
        assertNull(pack.pack)
        // A product AH does not have an answer for is listed so too.
        assertNull(comparisons(recorded.ah).compare(alice, "drinkyoghurt").products.single { it.id == "129244" }.basis)
    }

    @Test
    fun aWordAskedAgainWithinTheTimeMakesNoCallAndAfterItIsFetchedAgain() = runBlocking {
        val comparisons = comparisons(recorded.ah)
        val first = comparisons.compare(alice, "Drinkyoghurt")
        val calls = ahCalls().size

        now += Duration.ofDays(7).minusSeconds(1)
        assertEquals(first, comparisons.compare(bob, "  drinkYOGHURT "), "the same word, from the store, for any account")
        assertEquals(calls, ahCalls().size, "no call within the time")

        now += Duration.ofSeconds(1)
        val again = comparisons.compare(alice, "drinkyoghurt")
        assertEquals(listOf("/mobile-services/product/search/v2"), ahCalls().drop(calls), "the search again, and no call per product: their values are kept")
        assertEquals(listOf(StoreSearch(Store.AH, now.toString())), again.stores)
        assertEquals(first.products.map { it.fetchedAt }, again.products.map { it.fetchedAt }, "the values as stored")
    }

    @Test
    fun aWordAskedAgainEightDaysLaterFetchesNoValuesAndTakesTheNewPrice() = runBlocking {
        val comparisons = comparisons(recorded.ah)
        comparisons.compare(alice, "drinkyoghurt")
        recorded.requests.clear()
        recorded.ahEdit = { it.replace("\"webshopId\": 61758,", "\"webshopId\": 61758, \"priceBeforeBonus\": 1.49,") }

        now += Duration.ofDays(8)
        val again = comparisons.compare(alice, "drinkyoghurt")

        assertEquals(listOf("/mobile-services/product/search/v2"), ahCalls())
        assertEquals(1.49, again.products.first().priceEur)
    }

    @Test
    fun afterNinetyOneDaysTheProductsValuesAreFetchedAgain() = runBlocking {
        val comparisons = comparisons(recorded.ah)
        comparisons.compare(alice, "drinkyoghurt")
        val calls = ahCalls().size

        now += Duration.ofDays(89)
        comparisons.compare(alice, "drinkyoghurt")
        assertEquals(calls + 1, ahCalls().size, "within the 90 days: the search only")

        now += Duration.ofDays(8)
        val again = comparisons.compare(alice, "drinkyoghurt")
        assertEquals(calls + 1 + calls, ahCalls().size, "the search and every product's values")
        assertTrue(again.products.all { it.fetchedAt == now.toString() })
    }

    @Test
    fun aFailedFetchOfValuesGivesTheKeptOnesWithTheNewListAndNoFailure() = runBlocking {
        val comparisons = comparisons(recorded.ah)
        val stored = comparisons.compare(alice, "drinkyoghurt")
        val fetched = now
        now += Duration.ofDays(91)
        recorded.ahEdit = { it.replace("\"webshopId\": 61758,", "\"webshopId\": 61758, \"priceBeforeBonus\": 1.49,") }
        recorded.ahGraphqlStatus = HttpStatusCode.ServiceUnavailable

        val answer = comparisons.compare(alice, "drinkyoghurt")

        assertEquals(listOf(StoreSearch(Store.AH, now.toString())), answer.stores, "the list is fresh and complete: not failed")
        assertEquals(stored.products.map { it.per100 }, answer.products.map { it.per100 }, "the kept values")
        assertTrue(answer.products.all { it.fetchedAt == fetched.toString() }, "and their own age")
        assertEquals(1.49, answer.products.first().priceEur, "the new list's price")
        // Asked again within the week it is answered as stored, and the values are tried again at the next list after it.
        recorded.requests.clear()
        recorded.ahGraphqlStatus = null
        now += Duration.ofDays(8)
        comparisons.compare(alice, "drinkyoghurt")
        assertEquals(12, ahCalls().size, "the search and the values the failed fetch did not ask for")
    }

    @Test
    fun aFailedFetchOfValuesOfAProductWithNoneStoredFailsTheWord() = runBlocking {
        val store = FakeSource()
        val comparisons = comparisons(store)
        store.failingValues = true

        val answer = comparisons.compare(alice, "wraps")

        assertEquals(listOf(StoreSearch(Store.AH, null, StoreSearchProblem.FAILED)), answer.stores)
        assertEquals(emptyList(), answer.products)
    }

    @Test
    fun aProductAnotherWordListedWithinTheTimeIsNotAskedForAgain() = runBlocking {
        val comparisons = comparisons(recorded.ah)
        comparisons.compare(alice, "drinkyoghurt")
        val fetched = now
        recorded.requests.clear()
        recorded.ahEdit = { it }

        now += Duration.ofDays(1)
        val other = comparisons.compare(alice, "yoghurtdrank")

        assertEquals(listOf("/mobile-services/product/search/v2"), ahCalls(), "the search only")
        assertEquals(listOf(StoreSearch(Store.AH, now.toString())), other.stores)
        val framboos = other.products.first()
        assertEquals(31.0, framboos.per100.kcal, "the values as stored")
        assertEquals(fetched.toString(), framboos.fetchedAt)
        assertNull(framboos.priceEur, "what the search says is as it says now")
    }

    @Test
    fun aStoreThatFailsGivesTheStoredListAndSaysSo() = runBlocking {
        val comparisons = comparisons(recorded.ah)
        val stored = comparisons.compare(alice, "drinkyoghurt")
        val fetched = now
        recorded.ahStatus = HttpStatusCode.ServiceUnavailable

        now += Duration.ofDays(8)
        val answer = comparisons.compare(alice, "drinkyoghurt")

        assertEquals(stored.products, answer.products)
        assertEquals(listOf(StoreSearch(Store.AH, fetched.toString(), StoreSearchProblem.FAILED)), answer.stores, "its age and the failure")
        val none = comparisons.compare(alice, "kwark")
        assertEquals(emptyList(), none.products)
        assertEquals(listOf(StoreSearch(Store.AH, null, StoreSearchProblem.FAILED)), none.stores, "nothing stored: only the failure")
    }

    @Test
    fun anAccountsNewWordsAboveTheLimitAreRefusedAndAStoredWordIsStillAnswered() = runBlocking {
        val store = FakeSource()
        val comparisons = comparisons(store)
        repeat(ProductComparisons.NEW_WORDS_PER_MINUTE) { comparisons.compare(alice, "word $it") }

        val refused = comparisons.compare(alice, "one more")
        assertEquals(listOf(StoreSearch(Store.AH, null, StoreSearchProblem.TOO_MANY_SEARCHES)), refused.stores)
        assertEquals(emptyList(), refused.products)
        assertEquals(ProductComparisons.NEW_WORDS_PER_MINUTE, store.lists.size, "no call for it")
        val stored = comparisons.compare(alice, "word 0")
        assertEquals(listOf(StoreSearch(Store.AH, now.toString())), stored.stores)
        assertEquals(listOf("word 0-1", "word 0-2"), stored.products.map { it.id })

        assertEquals(listOf(StoreSearch(Store.AH, now.toString())), comparisons.compare(bob, "one more").stores, "another account's limit is its own")
        now += Duration.ofMinutes(1)
        assertEquals(listOf(StoreSearch(Store.AH, now.toString())), comparisons.compare(alice, "two more").stores, "a minute later")
    }

    @Test
    fun aStaleWordAboveTheLimitGivesTheStoredListAndSaysItWasRefused() = runBlocking {
        val comparisons = comparisons(FakeSource())
        comparisons.compare(alice, "wraps")
        val fetched = now
        now += Duration.ofDays(8)
        repeat(ProductComparisons.NEW_WORDS_PER_MINUTE) { comparisons.compare(alice, "word $it") }

        val answer = comparisons.compare(alice, "wraps")

        assertEquals(listOf(StoreSearch(Store.AH, fetched.toString(), StoreSearchProblem.TOO_MANY_SEARCHES)), answer.stores)
        assertEquals(listOf("wraps-1", "wraps-2"), answer.products.map { it.id })
    }

    @Test
    fun aNewWordAskedOfEachStoreInARequestOfItsOwnCountsOnce() = runBlocking {
        val comparisons = comparisons(FakeSource(), FakeSource(Store.JUMBO))
        repeat(ProductComparisons.NEW_WORDS_PER_MINUTE) {
            assertNull(comparisons.compare(alice, "word $it", listOf(Store.AH)).stores.single().problem)
            assertNull(comparisons.compare(alice, "word $it", listOf(Store.JUMBO)).stores.single().problem, "the second request of word $it")
        }
        val third = comparisons.compare(alice, "word 0", listOf(Store.AH, Store.JUMBO))
        assertEquals(listOf(null, null), third.stores.map { it.problem }, "a third request for the word costs nothing")

        val sixth = comparisons.compare(alice, "word 5", listOf(Store.AH))
        assertEquals(StoreSearchProblem.TOO_MANY_SEARCHES, sixth.stores.single().problem, "five words used the five")
        assertEquals(StoreSearchProblem.TOO_MANY_SEARCHES, comparisons.compare(alice, "word 5", listOf(Store.JUMBO)).stores.single().problem)
    }

    @Test
    fun aNewWordTwoAccountsAskAtOnceIsFetchedOnce() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val store = FakeSource(gate = gate)
        val comparisons = comparisons(store)

        // Each runs until it waits for the fetch: the first starts it, the second finds it running.
        val asked = listOf(alice to "Tortilla wrap", bob to "tortilla  wrap").map { (account, text) ->
            async(start = CoroutineStart.UNDISPATCHED) { comparisons.compare(account, text) }
        }
        gate.complete(Unit)
        val (first, second) = asked.awaitAll()

        assertEquals(listOf("tortilla wrap"), store.lists, "one call, of the word as stored")
        assertEquals(first, second)
        assertEquals(listOf("Product of tortilla wrap", "Another product of tortilla wrap"), first.products.map { it.name })
        val bobsOwn = (0 until ProductComparisons.NEW_WORDS_PER_MINUTE).map { comparisons.compare(bob, "word $it").stores.single().problem }
        assertEquals(List(ProductComparisons.NEW_WORDS_PER_MINUTE) { null }, bobsOwn, "joining a fetch costs nothing of the limit")
    }

    @Test
    fun aStoreIsAskedOneCallAtATimeWithItsPauseBetweenCalls() = runBlocking {
        val pause = Duration.ofMillis(40)
        val store = FakeSource(pause = pause)
        val comparisons = comparisons(store)

        // Two words at once, each a list and two products' values: six calls in a row.
        listOf("wraps", "kwark").map { async(Dispatchers.Default) { comparisons.compare(alice, it) } }.awaitAll()

        val calls = store.calls.sortedBy { it.first }
        assertEquals(6, calls.size)
        for ((before, after) in calls.zipWithNext()) {
            assertTrue(after.first - before.second >= pause.toNanos(), "a pause of $pause after each call: ${(after.first - before.second) / 1_000_000} ms")
        }
    }

    @Test
    fun listsNotFetchedForAMonthAfterTheTimeGoButTheirProductsStayWhileTheirValuesAreKept() = runBlocking {
        val store = FakeSource()
        val comparisons = comparisons(store)
        comparisons.compare(alice, "wraps")
        comparisons.compare(alice, "kwark")
        now += Duration.ofDays(7 + 30).plusSeconds(1)

        comparisons.compare(alice, "kwark")

        // Asked again without a fetch of its own: only the stores' lists say what is kept.
        store.failing = true
        val gone = comparisons.compare(alice, "wraps")
        assertEquals(listOf(StoreSearch(Store.AH, null, StoreSearchProblem.FAILED)), gone.stores)
        assertEquals(emptyList(), gone.products)
        assertEquals(2, db.productSearchQueries.selectValuesFetchedAt("AH", listOf("wraps-1", "wraps-2")).executeAsList().size, "its products stay: their values are younger than 90 days")
        assertEquals(2, db.productSearchQueries.selectListed("AH", "kwark").executeAsList().size)
    }

    @Test
    fun theCleaningUpKeepsAnUnlistedProductWhoseValuesAreYoungAndRemovesAnOlderOne() = runBlocking {
        val comparisons = comparisons(FakeSource())
        comparisons.compare(alice, "wraps")
        now += Duration.ofDays(60)
        comparisons.compare(alice, "kwark")
        val ids = listOf("wraps-1", "wraps-2")
        assertEquals(0, db.productSearchQueries.selectListed("AH", "wraps").executeAsList().size, "no list names the products any more")
        assertEquals(ids, db.productSearchQueries.selectValuesFetchedAt("AH", ids).executeAsList().map { it.productId }, "values of 60 days: kept")

        now += Duration.ofDays(31)
        comparisons.compare(alice, "melk")

        assertEquals(emptyList(), db.productSearchQueries.selectValuesFetchedAt("AH", ids).executeAsList(), "values of 91 days and on no list: removed")
        assertEquals(2, db.productSearchQueries.selectValuesFetchedAt("AH", listOf("kwark-1", "kwark-2")).executeAsList().size)
    }

    /**
     * The tables emptied as the sqlite3 shell does without foreign keys: the lists and products go, their hits stay. The
     * word asked again is fetched and stored as new, and the hits of a word nobody asks again go with the old lists.
     */
    @Test
    fun hitsLeftWithoutTheirListBreakNoWordAndGoWithTheOldLists() = runBlocking {
        val store = FakeSource()
        val comparisons = comparisons(store)
        comparisons.compare(alice, "wraps")
        comparisons.compare(alice, "kwark")
        withoutForeignKeys("DELETE FROM productSearch")
        withoutForeignKeys("DELETE FROM searchedProduct")
        assertEquals(2L, hitCount("wraps"), "the hits stay without their list")

        now += Duration.ofMinutes(1)
        val again = comparisons.compare(alice, "wraps")

        assertEquals(listOf(StoreSearch(Store.AH, now.toString())), again.stores)
        assertEquals(listOf("wraps-1", "wraps-2"), again.products.map { it.id })
        assertEquals(2L, hitCount("wraps"), "the new hits alone")
        assertEquals(0L, hitCount("kwark"), "the old lists' removal takes the hits of no list too")
    }

    @Test
    fun aWordIsTwoToEightyCharactersOnceTrimmed() = runBlocking {
        val store = FakeSource()
        val comparisons = comparisons(store)
        for (text in listOf(null, "", " a ", "x".repeat(81))) {
            assertFailsWith<IllegalArgumentException>(text) { comparisons.compare(alice, text) }
        }
        assertEquals("ab", comparisons.compare(alice, " AB ").query)
        assertEquals(listOf("ab"), store.lists)
    }

    /**
     * A store that lists two products for any word, `<word>-1` and `<word>-2`, whose values take a call each. [lists] has
     * the words it was asked for, [calls] when each call started and ended (nanoseconds); with [gate] a list waits for it.
     */
    private class FakeSource(
        override val store: Store = Store.AH,
        override val pause: Duration = Duration.ZERO,
        private val gate: CompletableDeferred<Unit>? = null,
    ) : ProductSource {
        val lists: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())
        val calls: MutableList<Pair<Long, Long>> = java.util.Collections.synchronizedList(mutableListOf())

        @Volatile
        var failing = false

        @Volatile
        var failingValues = false

        override suspend fun list(word: String): List<StoreListing> = timed {
            lists += word
            gate?.await()
            check(!failing) { "The store does not answer" }
            listOf(StoreListing("$word-1", "Product of $word"), StoreListing("$word-2", "Another product of $word"))
        }

        override suspend fun values(listing: StoreListing): ProductValues = timed {
            check(!failingValues) { "The store does not answer" }
            ProductValues(FoodBasis.PER_100_G, Nutrition(250.0, 8.0, 5.0, 1.0, 40.0, 2.0, 3.0, 400.0), Pieces(PackSize(grams = 320.0), 8, PackSize(grams = 40.0)))
        }

        private suspend fun <T> timed(call: suspend () -> T): T {
            val start = System.nanoTime()
            try {
                return call()
            } finally {
                calls += start to System.nanoTime()
            }
        }
    }
}
