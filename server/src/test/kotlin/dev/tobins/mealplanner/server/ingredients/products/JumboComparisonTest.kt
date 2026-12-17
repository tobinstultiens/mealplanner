package dev.tobins.mealplanner.server.ingredients.products

import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.PackSize
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.StoreSearch
import dev.tobins.mealplanner.api.StoreSearchProblem
import dev.tobins.mealplanner.server.openDatabase
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.time.Duration
import java.time.Instant
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Both stores in one comparison (issue 679): AH's and Jumbo's recorded answers ([RecordedSources]) side by side, one store
 * failing, one left out, and Jumbo's list stored with its values and barcodes like AH's. No test reaches a store.
 */
class JumboComparisonTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val db = openDatabase("jdbc:sqlite::memory:").second

    private var now: Instant = Instant.parse("2026-12-17T12:00:00Z")

    private val alice = 1L

    private val recorded = RecordedSources()

    @AfterTest
    fun stop() = scope.cancel()

    private fun comparisons(vararg sources: ProductSource) = ProductComparisons(ProductSearchStore(db), sources.toList(), Duration.ofDays(7), Duration.ofDays(90), scope) { now }

    @Test
    fun oneAnswerHoldsTheProductsOfBothStoresInTheirOwnOrder() = runBlocking {
        val answer = comparisons(recorded.ah, recorded.jumbo).compare(alice, "Tortilla  wraps")

        assertEquals("tortilla wraps", answer.query)
        assertEquals(listOf(StoreSearch(Store.AH, now.toString()), StoreSearch(Store.JUMBO, now.toString())), answer.stores)
        assertEquals(11, answer.products.count { it.store == Store.AH })
        val jumbo = answer.products.filter { it.store == Store.JUMBO }
        assertEquals(listOf("778049ZK", "81319ZK", "779649ZK", "175412STK", "660969ZK", "577152ZK"), jumbo.map { it.id })
        assertEquals(Store.AH, answer.products.first().store, "AH's first, as the stores are listed")
        val wrap = jumbo.first()
        assertEquals(1.79, wrap.priceEur)
        assertEquals("8726900010537", wrap.ean)
        assertEquals(FoodBasis.PER_100_G, wrap.basis)
        assertEquals(294.0, wrap.per100.kcal)
        assertEquals(2.4, wrap.per100.fibreG)
        assertEquals(PackSize(grams = 740.0), wrap.pack)
        assertEquals(12, wrap.pieces)
        assertEquals(PackSize(grams = 61.7), wrap.piece)
        assertEquals(now.toString(), wrap.fetchedAt)
        assertEquals("Gratis bezorging · Bij 3 stuks", jumbo.last().promotion)
        assertEquals(null, jumbo.single { it.id == "660969ZK" }.basis, "listed without values")
        assertEquals(null, answer.products.single { it.id == "61758" }.ean, "AH's search gives no barcode")
    }

    @Test
    fun jumboIsOneCallPerWordAndAWordStoredIsAnsweredWithoutAnother() = runBlocking {
        val comparisons = comparisons(recorded.jumbo)

        comparisons.compare(alice, "tortilla wraps")
        comparisons.compare(alice, "tortilla wraps")

        assertEquals(1, recorded.jumboRequests.size, "no call per product, none for the stored word")
    }

    @Test
    fun jumbosNewerTableReplacesTheKeptOneWhenTheWordIsListedAgain() = runBlocking {
        val comparisons = comparisons(recorded.jumbo)
        val first = comparisons.compare(alice, "tortilla wraps").products.first()
        recorded.jumboEdit = { it.replace("294.0 kCal", "301.0 kCal") }

        now += Duration.ofDays(8)
        val again = comparisons.compare(alice, "tortilla wraps").products.first()

        assertEquals(294.0, first.per100.kcal)
        assertEquals(301.0, again.per100.kcal, "the table of the new list")
        assertEquals(now.toString(), again.fetchedAt, "with its time")
        assertEquals(2, recorded.jumboRequests.size, "still one call a word")
    }

    @Test
    fun whenJumboFailsAhsProductsStillComeAndTheFailureIsNamed() = runBlocking {
        recorded.jumboStatus = HttpStatusCode.ServiceUnavailable

        val answer = comparisons(recorded.ah, recorded.jumbo).compare(alice, "drinkyoghurt")

        assertEquals(11, answer.products.size)
        assertTrue(answer.products.all { it.store == Store.AH })
        assertEquals(listOf(StoreSearch(Store.AH, now.toString()), StoreSearch(Store.JUMBO, null, StoreSearchProblem.FAILED)), answer.stores)
    }

    @Test
    fun whenAhFailsJumbosProductsStillComeAndTheFailureIsNamed() = runBlocking {
        recorded.ahStatus = HttpStatusCode.ServiceUnavailable

        val answer = comparisons(recorded.ah, recorded.jumbo).compare(alice, "tortilla wraps")

        assertEquals(6, answer.products.size)
        assertTrue(answer.products.all { it.store == Store.JUMBO })
        assertEquals(listOf(StoreSearch(Store.AH, null, StoreSearchProblem.FAILED), StoreSearch(Store.JUMBO, now.toString())), answer.stores)
    }

    @Test
    fun aStoreLeftOutIsNotCalledAndNotAnswered() = runBlocking {
        val comparisons = comparisons(recorded.ah, recorded.jumbo)

        val jumbo = comparisons.compare(alice, "tortilla wraps", listOf(Store.JUMBO))

        assertEquals(listOf(StoreSearch(Store.JUMBO, now.toString())), jumbo.stores)
        assertTrue(jumbo.products.all { it.store == Store.JUMBO })
        assertEquals(listOf("www.jumbo.com /api/graphql"), recorded.requests, "AH was not asked, not even for its token")

        recorded.requests.clear()
        val ah = comparisons.compare(alice, "drinkyoghurt", listOf(Store.AH))
        assertEquals(listOf(StoreSearch(Store.AH, now.toString())), ah.stores)
        assertTrue(recorded.requests.none { it.startsWith("www.jumbo.com") })
    }

    @Test
    fun aStoreNoneOrNoSourceIsRefused() = runBlocking {
        val comparisons = comparisons(recorded.jumbo)

        assertFailsWith<IllegalArgumentException> { comparisons.compare(alice, "tortilla wraps", listOf(Store.AH)) }
        assertFailsWith<IllegalArgumentException> { comparisons.compare(alice, "tortilla wraps", emptyList()) }
        assertEquals(emptyList(), recorded.requests)
    }

    @Test
    fun theStoresAreFetchedSideBySideNotOneAfterTheOther() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val ah = GatedSource(Store.AH, gate)
        val jumbo = GatedSource(Store.JUMBO, gate)
        val answer = async(Dispatchers.Default) { comparisons(ah, jumbo).compare(alice, "wraps") }

        // Both have been asked while neither has answered: the second was not waiting for the first.
        withTimeout(10_000) { while (!(ah.asked && jumbo.asked)) kotlinx.coroutines.yield() }
        gate.complete(Unit)

        assertEquals(listOf(Store.AH, Store.JUMBO), answer.await().products.map { it.store })
    }

    /** A store that lists one product for any word once [gate] opens. */
    private class GatedSource(override val store: Store, private val gate: CompletableDeferred<Unit>) : ProductSource {
        override val pause: Duration = Duration.ZERO

        @Volatile
        var asked = false

        override suspend fun list(word: String): List<StoreListing> {
            asked = true
            gate.await()
            return listOf(StoreListing("$store-1", "$word of $store", values = ProductValues.NONE))
        }

        override suspend fun values(listing: StoreListing): ProductValues = ProductValues.NONE
    }
}
