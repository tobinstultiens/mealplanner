package dev.tobins.mealplanner.server.ingredients.products

import app.cash.sqldelight.db.QueryResult
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.StoreSearch
import dev.tobins.mealplanner.server.openDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.time.Duration
import java.time.Instant
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The comparison without the products of another kind (issue 744): both stores answer every word with their answers of
 * 18 December 2026 for "tortilla wraps" (`ah-search-shelves-tortilla-wraps.json`, `jumbo-search-shelves-tortilla-wraps.json`)
 * through their own sources and readers, stored and answered as any word; lists stored before the shelves were kept,
 * an answer without them, and the scan. No test reaches a store.
 */
class SameKindComparisonTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val opened = openDatabase("jdbc:sqlite::memory:")
    private val searches = ProductSearchStore(opened.second)

    private var now: Instant = Instant.parse("2026-12-18T12:00:00Z")

    private val alice = 1L

    private val salsa = "179008STK"
    private val mealKit = "626918DS"

    private val ahAnswer = RecordedSources.recording("ah-search-shelves-tortilla-wraps.json")!!
    private val jumboAnswer = RecordedSources.recording("jumbo-search-shelves-tortilla-wraps.json")!!

    /** Jumbo's answer as it would be without the field `categories`, which its own site does not ask for. */
    private val jumboWithoutShelves = jumboAnswer.replace(Regex(""", "categories": \[[^\]]*]"""), "")

    /** AH's search is answered with its recorded list; its calls for a product's values with what AH says of an id it has not got. */
    private val recorded = RecordedSources().apply {
        ahEdit = { if ("webshopId" in it) ahAnswer else it }
        jumboEdit = { jumboAnswer }
    }

    @AfterTest
    fun stop() = scope.cancel()

    private val comparisons = ProductComparisons(searches, listOf(recorded.ah, recorded.jumbo), Duration.ofDays(7), Duration.ofDays(90), scope) { now }

    private fun compare(word: String = "tortilla wraps") = runBlocking { comparisons.compare(alice, word) }

    private fun ids(store: Store, word: String = "tortilla wraps") = compare(word).products.filter { it.store == store }.map { it.id }

    private fun sql(statement: String) = opened.first.execute(null, statement, 0)

    private fun count(sql: String): Long =
        opened.first.executeQuery(null, sql, { row -> row.next(); QueryResult.Value(row.getLong(0)!!) }, 0).value

    @Test
    fun theSalsaAndTheMealKitAreLeftOutAndEveryWrapAndTortillaStaysInTheStoresOrder() {
        val answer = compare()

        val jumbo = answer.products.filter { it.store == Store.JUMBO }.map { it.id }
        assertEquals(JumboProductReader.listings(jumboAnswer).map { it.productId } - setOf(salsa, mealKit), jumbo)
        assertEquals(22, jumbo.size)
        assertEquals(AhProductReader.listings(ahAnswer).map { it.productId }, answer.products.filter { it.store == Store.AH }.map { it.id })
        assertEquals(15, answer.products.count { it.store == Store.AH })
        assertEquals(listOf(StoreSearch(Store.AH, now.toString()), StoreSearch(Store.JUMBO, now.toString())), answer.stores)
        assertEquals(2L, count("SELECT count(*) FROM searchedProduct WHERE productId IN ('$salsa', '$mealKit')"), "they stay stored")
    }

    /** A list as a server before issue 744 stored it: no product has a shelf. It loses nothing until it is fetched again. */
    @Test
    fun aListStoredWithoutShelvesLosesNothingAndGetsItsShelvesWhenFetchedAgain() {
        compare()
        sql("UPDATE searchedProduct SET shelf = NULL")

        assertEquals(24, ids(Store.JUMBO).size)
        assertEquals(15, ids(Store.AH).size)
        assertEquals(1, recorded.jumboRequests.size, "answered as stored within the week")

        now += Duration.ofDays(8)
        assertEquals(22, ids(Store.JUMBO).size)
        assertEquals(2, recorded.jumboRequests.size)
        assertEquals(0L, count("SELECT count(*) FROM searchedProduct WHERE shelf IS NULL"), "AH's products with their values kept get their shelf too")
    }

    @Test
    fun anAnswerWithoutShelvesLeavesNothingOutAndKeepsTheShelvesStoredBefore() {
        recorded.jumboEdit = { jumboWithoutShelves }
        val answer = compare()
        assertEquals(24, answer.products.count { it.store == Store.JUMBO })
        assertTrue(answer.stores.all { it.problem == null }, "no failure")

        recorded.jumboEdit = { jumboAnswer }
        now += Duration.ofDays(8)
        assertEquals(22, ids(Store.JUMBO).size)

        recorded.jumboEdit = { jumboWithoutShelves }
        recorded.ahEdit = { if ("webshopId" in it) ahAnswer.replace(Regex(""", "(main|sub)Category": "[^"]*""""), "") else it }
        now += Duration.ofDays(8)
        assertEquals(22, ids(Store.JUMBO).size, "the shelves stored stay")
        assertEquals(3, recorded.jumboRequests.size)
        assertEquals(0L, count("SELECT count(*) FROM searchedProduct WHERE shelf IS NULL"), "at both stores: Jumbo's products replaced, AH's listings updated")
        assertEquals("[\"Wereldkeukens, kruiden, pasta en rijst\",\"Mexicaanse keuken\",\"Salsa, sauzen en pepers\",\"Salsa en sauzen\"]",
            opened.first.executeQuery(null, "SELECT shelf FROM searchedProduct WHERE productId = '$salsa'", { row -> row.next(); QueryResult.Value(row.getString(0)) }, 0).value)
    }

    /** The scan's own product is what the barcode is, never a list's: the salsa scanned is the salsa, its list without it. */
    @Test
    fun aScannedProductIsNeverLeftOutAndItsAlternativesAreTheComparisons() = runBlocking {
        val scans = ProductScans(searches, listOf(recorded.ah, recorded.jumbo), recorded.finder(withOff = false), Duration.ofDays(90), scope) { now }

        val scan = scans.scan(alice, "7311312001474")

        assertEquals(listOf(salsa), scan.products.map { it.id })
        assertTrue(salsa !in ids(Store.JUMBO))
        assertEquals(listOf(salsa), scans.scan(alice, "7311312001474").products.map { it.id }, "stored with its shelf, and still the product scanned")
    }

    /** Issue 750: AH's "yoghurt" answer through the comparison, a two-word search of it, and a scanned product without the word. */
    @Test
    fun aOneWordSearchLeavesOutProductsWithoutTheWordInTheirTitleButAScannedProductStays() = runBlocking {
        val yoghurt = RecordedSources.recording("ah-search-shelves-yoghurt.json")!!
        recorded.ahEdit = { if ("webshopId" in it) yoghurt else it }
        val listed = AhProductReader.listings(yoghurt)
        val kwarks = listed.filter { it.name in setOf("Arla Lactofree magere kwark 4-pack", "Melkunie Breaker zero perzik 4-pack") }.map { it.productId }

        assertEquals(2, kwarks.size)
        assertEquals(listed.map { it.productId } - kwarks.toSet(), ids(Store.AH, "yoghurt"))
        assertEquals(2L, count("SELECT count(*) FROM searchedProduct WHERE productId IN ('${kwarks[0]}', '${kwarks[1]}')"), "they stay stored")
        assertEquals(listed.map { it.productId }, ids(Store.AH, "yoghurt kwark"), "a search of two words is not touched")

        val scans = ProductScans(searches, listOf(recorded.ah, recorded.jumbo), recorded.finder(withOff = false), Duration.ofDays(90), scope) { now }
        assertEquals(listOf(salsa), scans.scan(alice, "7311312001474").products.map { it.id }, "the scanned salsa has no 'yoghurt' in its title")
    }

    /** Issue 776: each product says whether its name holds every word of the search, whichever products the rules left out. */
    @Test
    fun eachProductSaysWhetherItsNameHoldsEveryWordOfTheSearch() {
        val answer = compare()

        assertTrue(answer.products.all { it.namesSearch != null })
        assertTrue(answer.products.any { it.namesSearch == true } && answer.products.any { it.namesSearch == false })
        assertTrue(answer.products.all { (it.namesSearch == true) == namesEvery("tortilla wraps", it.name) })
        assertTrue(compare("ab").products.all { it.namesSearch == true }, "a search without a word of three letters is held by every name")
    }
}
