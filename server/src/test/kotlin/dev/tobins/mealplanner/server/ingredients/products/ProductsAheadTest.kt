package dev.tobins.mealplanner.server.ingredients.products

import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.StoreSearch
import dev.tobins.mealplanner.server.openDatabase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.time.Duration
import java.time.Instant
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The night's fetch ahead of the products of the foods in use (issue 690), on fake stores and a fake clock: which words
 * it asks, in which order, how many, and when it stops. How its calls and a person's share AH's turn is in `AhTurnTest`;
 * the foods of real accounts in `AccountsTest` and `FoodsInUseTest`.
 */
class ProductsAheadTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val db = openDatabase("jdbc:sqlite::memory:").second

    /** The time the comparison and the run go by; moved on by a test. */
    private var now: Instant = Instant.parse("2026-12-18T03:00:00Z")

    private val ah = WordStore(Store.AH)
    private val jumbo = WordStore(Store.JUMBO)

    /** The foods the accounts use, as a run reads them. */
    private var foods: List<List<String>> = emptyList()

    @AfterTest
    fun stop() = scope.cancel()

    private fun comparisons(vararg sources: ProductSource) =
        ProductComparisons(ProductSearchStore(db), sources.toList(), Duration.ofDays(7), Duration.ofDays(90), scope) { now }

    private fun ahead(comparisons: ProductComparisons, wordsPerNight: Int = 50) =
        ProductsAhead(comparisons, ProductSearchStore(db), { foods.mapNotNull(ProductsAhead::wordFor) }, wordsPerNight) { now }

    @Test
    fun theFoodsOfTwoAccountsAreFetchedOnceEachAtEachStoreByOneWordEach() = runBlocking {
        val comparisons = comparisons(ah, jumbo)
        // Alice's chicken by its catalogue name and Dutch alias, and her wraps; Bob's chicken and his own item.
        foods = listOf(listOf("Chicken fillet", "chicken breast", "kipfilet"), listOf("Wraps"), listOf("Chicken fillet", "kipfilet"), listOf("Tortilla  chips"))

        val run = ahead(comparisons).run()!!

        assertEquals(listOf("kipfilet", "tortilla chips", "wraps"), ah.asked, "one word each, never fetched before: in order of the word")
        assertEquals(ah.asked, jumbo.asked)
        assertEquals(3, run.words)
        assertEquals(listOf(AheadAtStore(Store.AH, 3, 3, 0, false), AheadAtStore(Store.JUMBO, 3, 3, 0, false)), run.stores)
        // Stored as a search's answer: a person's search is answered from it without a call.
        val answer = comparisons.compare(1L, "Kipfilet")
        assertEquals(listOf(StoreSearch(Store.AH, now.toString()), StoreSearch(Store.JUMBO, now.toString())), answer.stores)
        assertEquals(listOf("kipfilet 1", "kipfilet 2", "kipfilet 1", "kipfilet 2"), answer.products.map { it.name })
        assertEquals(3, ah.asked.size, "no call for it")
    }

    @Test
    fun aWordFreshUntilTheNextNightIsSkippedAndOneGoingStaleBeforeItIsFetched() = runBlocking {
        val comparisons = comparisons(ah)
        foods = listOf(listOf("kwark"), listOf("wraps"))
        comparisons.compare(1L, "kwark")
        now += Duration.ofDays(1)
        comparisons.compare(1L, "wraps")
        ah.asked.clear()

        // Kwark goes stale in a second, before the next night: fetched. Wraps in a day and a second, after it: not.
        now += Duration.ofDays(5).plusHours(23).plusMinutes(59).plusSeconds(59)
        val run = ahead(comparisons).run()!!

        assertEquals(listOf("kwark"), ah.asked)
        assertEquals(listOf(AheadAtStore(Store.AH, 1, 1, 0, false)), run.stores)
        assertEquals(listOf(StoreSearch(Store.AH, now.toString())), comparisons.compare(1L, "kwark").stores, "fetched again now")
    }

    @Test
    fun theNightsLimitIsKeptWordsNeverFetchedFirstThenTheOldest() = runBlocking {
        val comparisons = comparisons(ah)
        comparisons.compare(1L, "citroen")
        now += Duration.ofDays(1)
        comparisons.compare(1L, "appel")
        now += Duration.ofDays(10)
        ah.asked.clear()
        foods = listOf("appel", "banaan", "citroen", "dadel").map { listOf(it) }

        val run = ahead(comparisons, wordsPerNight = 3).run()!!

        assertEquals(listOf("banaan", "dadel", "citroen"), ah.asked, "the two never fetched, then the older of the two stored")
        assertEquals(listOf(AheadAtStore(Store.AH, 4, 3, 0, false)), run.stores)
        // The next night the one left is the oldest.
        ah.asked.clear()
        now += Duration.ofDays(1)
        ahead(comparisons, wordsPerNight = 3).run()
        assertEquals(listOf("appel"), ah.asked)
    }

    @Test
    fun aStoreFailingThreeWordsInARowIsLeftForTheNightAndTheOtherStoreGoesOn() = runBlocking {
        // AH fails "bb" and then everything from "dd" on, this night; Jumbo answers.
        var down = true
        val ah = WordStore(Store.AH) { down && (it == "bb" || it >= "dd") }
        val comparisons = comparisons(ah, jumbo)
        foods = listOf("a", "b", "c", "d", "e", "f", "g", "h").map { listOf("$it$it") }

        val run = ahead(comparisons).run()!!

        assertEquals(listOf("aa", "bb", "cc", "dd", "ee", "ff"), ah.asked, "one failure is followed by the next word; three in a row end it")
        assertEquals(8, jumbo.asked.size)
        assertEquals(listOf(AheadAtStore(Store.AH, 8, 2, 4, true), AheadAtStore(Store.JUMBO, 8, 8, 0, false)), run.stores)
        // The words it did not fetch are tried another night.
        ah.asked.clear()
        down = false
        now += Duration.ofDays(1)
        ahead(comparisons).run()
        assertEquals(listOf("bb", "dd", "ee", "ff", "gg", "hh"), ah.asked)
    }

    @Test
    fun theRunsCallsAreABackgroundRunsAndCountAgainstNoAccountsLimit() = runBlocking {
        val comparisons = comparisons(ah)
        foods = (1..ProductComparisons.NEW_WORDS_PER_MINUTE + 3).map { listOf("word $it") }

        ahead(comparisons).run()

        assertTrue(ah.background.all { it } && ah.background.size == foods.size, "every call of the run in the background: ${ah.background}")
        ah.background.clear()
        val alicesOwn = (1..ProductComparisons.NEW_WORDS_PER_MINUTE).map { comparisons.compare(1L, "new $it").stores.single().problem }
        assertEquals(List(ProductComparisons.NEW_WORDS_PER_MINUTE) { null }, alicesOwn, "the run used none of her words")
        assertFalse(ah.background.any { it }, "a person's calls are a person's")
    }

    @Test
    fun aWordAPersonIsFetchingIsLeftToThemAndCostsTheRunNothing() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val slow = object : ProductSource by ah {
            override suspend fun list(word: String): List<StoreListing> {
                if (word == "kwark") gate.await()
                return ah.list(word)
            }
        }
        val comparisons = comparisons(slow)
        val asked = async(start = CoroutineStart.UNDISPATCHED) { comparisons.compare(1L, "kwark") }
        foods = listOf(listOf("kwark"), listOf("wraps"))

        val run = ahead(comparisons).run()!!
        gate.complete(Unit)
        asked.await()

        assertEquals(listOf("wraps", "kwark"), ah.asked, "the person's kwark once, when it was let go")
        assertEquals(listOf(AheadAtStore(Store.AH, 2, 1, 0, false)), run.stores)
    }

    @Test
    fun aFreshWordTheRunIsFetchingAgainIsAnsweredAsStoredWithoutWaitingForIt() = runBlocking {
        val comparisons = comparisons(ah)
        comparisons.compare(1L, "kwark")
        val fetched = now
        now += Duration.ofDays(6).plusHours(12)
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val slow = object : ProductSource by ah {
            override suspend fun list(word: String): List<StoreListing> {
                started.complete(Unit)
                gate.await()
                return ah.list(word)
            }
        }
        val slowComparisons = comparisons(slow)
        foods = listOf(listOf("kwark"))
        val run = async(Dispatchers.Default) { ahead(slowComparisons).run() }
        started.await()

        val asked = async(start = CoroutineStart.UNDISPATCHED) { slowComparisons.compare(2L, "kwark") }

        assertTrue(asked.isCompleted, "answered at once, while the run's fetch waits")
        assertEquals(listOf(StoreSearch(Store.AH, fetched.toString())), asked.await().stores)
        gate.complete(Unit)
        assertEquals(listOf(AheadAtStore(Store.AH, 1, 1, 0, false)), run.await()!!.stores)
    }

    @Test
    fun whatARunDidIsKeptAsTimesAndCountsAndASecondRunMeanwhileDoesNothing() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val slow = object : ProductSource by ah {
            override suspend fun list(word: String): List<StoreListing> {
                started.complete(Unit)
                gate.await()
                return ah.list(word)
            }
        }
        val ahead = ahead(comparisons(slow))
        assertNull(ahead.last(), "none before the first run")
        foods = listOf(listOf("kipfilet"))

        val first = async(Dispatchers.Default) { ahead.run() }
        started.await()
        assertTrue(ahead.isRunning)
        assertNull(ahead.run(), "a second run while the first goes on returns at once")
        gate.complete(Unit)
        val run = first.await()!!

        assertFalse(ahead.isRunning)
        assertEquals(run, ahead.last())
        assertEquals(AheadRun(now.toString(), now.toString(), 1, listOf(AheadAtStore(Store.AH, 1, 1, 0, false))), run)
        val stored = db.foodQueries.selectMeta("productsAheadRun").executeAsOne()
        assertFalse("kipfilet" in stored, "no word: $stored")
    }

    @Test
    fun aFoodIsAskedByItsLastNameThatIsAWord() {
        assertEquals("kipfilet", ProductsAhead.wordFor(listOf("Chicken fillet", "chicken breast", " Kipfilet ")))
        assertEquals("chicken fillet", ProductsAhead.wordFor(listOf("Chicken  fillet", "x", " ")), "a name too short or blank is passed over")
        assertNull(ProductsAhead.wordFor(listOf("x", "y".repeat(81))))
        assertNull(ProductsAhead.wordFor(emptyList()))
    }
}
