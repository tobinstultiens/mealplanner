package dev.tobins.mealplanner.server.ingredients.products

import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.LookupProblem
import dev.tobins.mealplanner.api.PackSize
import dev.tobins.mealplanner.api.ProductScan
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.StoreSearch
import dev.tobins.mealplanner.api.StoreSearchProblem
import dev.tobins.mealplanner.server.openDatabase
import io.ktor.http.HttpStatusCode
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
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What a scanned barcode is (issue 708): AH's and Jumbo's recorded answers ([RecordedSources]) for a barcode known at one
 * store, at both, among the stored products only and at none, what is stored and not asked again, a store that fails,
 * Open Food Facts, and the account's limit, on a fake clock; and Jumbo's product for the label lookup (issue 747), found
 * the same way. No test reaches a store.
 */
class ProductScansTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val db = openDatabase("jdbc:sqlite::memory:").second
    private val searches = ProductSearchStore(db)

    private var now: Instant = Instant.parse("2026-12-17T12:00:00Z")

    private val alice = 1L

    private val recorded = RecordedSources()

    @AfterTest
    fun stop() = scope.cancel()

    private fun scansOf(finder: ProductFinder = recorded.finder(withOff = false), vararg sources: BarcodeSource = arrayOf(recorded.ah, recorded.jumbo)) =
        ProductScans(searches, sources.toList(), finder, Duration.ofDays(90), scope) { now }

    private var scans = scansOf()

    /** The calls to AH but the token's, as `path`. */
    private fun ahCalls() = recorded.requests.filterNot { it.startsWith("www.jumbo.com") || it.startsWith("world.openfoodfacts.org") }
        .map { it.substringAfter(' ') }.filterNot { it.endsWith("/token/anonymous") }

    private fun scan(code: String?, account: Long = alice): ProductScan = runBlocking { scans.scan(account, code) }

    @Test
    fun aBarcodeKnownAtJumboOnlyGivesJumbosProductAndTheWordOfItsName() {
        val answer = scan("8726900010537")

        assertEquals("8726900010537", answer.barcode)
        val product = answer.products.single()
        assertEquals(Store.JUMBO, product.store)
        assertEquals("778049ZK", product.id)
        assertEquals("8726900010537", product.ean)
        assertEquals("Jumbo Large Tortilla Naturel 12 Stuks", product.name)
        assertEquals("tortilla naturel", answer.word)
        // AH answered 404: it does not have it, which is no problem.
        assertEquals(listOf(StoreSearch(Store.AH, now.toString()), StoreSearch(Store.JUMBO, now.toString())), answer.stores)
        assertEquals(listOf("/mobile-services/product/search/v1/gtin/8726900010537"), ahCalls())
        assertEquals(1, recorded.jumboRequests.size)
    }

    @Test
    fun aBarcodeKnownAtAhOnlyGivesAhsProductWithTheScannedBarcodeAndItsValuesCall() {
        val answer = scan("5000112646719")

        val product = answer.products.single()
        assertEquals(Store.AH, product.store)
        assertEquals("137739", product.id)
        assertEquals("5000112646719", product.ean, "AH's route does not list the barcode: it is the scanned one")
        assertEquals("1,5 l", product.packSize)
        assertEquals("zero sugar", answer.word)
        assertEquals(listOf(StoreSearch(Store.AH, now.toString()), StoreSearch(Store.JUMBO, now.toString())), answer.stores)
        assertEquals(listOf("/mobile-services/product/search/v1/gtin/5000112646719", "/graphql"), ahCalls())
    }

    @Test
    fun aBarcodeKnownAtBothGivesBothTheOneWithValuesFirst() {
        val answer = scan("7311310331276")

        assertEquals(listOf(Store.JUMBO, Store.AH), answer.products.map { it.store }, "AH's table is not recorded: Jumbo's has values")
        val jumbo = answer.products.first()
        assertEquals(FoodBasis.PER_100_G, jumbo.basis)
        assertEquals(297.0, jumbo.per100.kcal)
        assertEquals(2.65, jumbo.priceEur)
        assertNull(answer.products.last().basis)
        assertEquals("7311310331276", answer.products.last().ean)
        assertEquals("tortilla wraps", answer.word, "from the first product, Jumbo's title without its brand")
        assertTrue(answer.stores.all { it.problem == null })
    }

    @Test
    fun aProductOnlyAWordStoredGivesIsAnsweredWithoutACallToThatStore() = runBlocking {
        val comparisons = ProductComparisons(searches, listOf(recorded.jumbo), Duration.ofDays(7), Duration.ofDays(90), scope) { now }
        comparisons.compare(alice, "tortilla wraps")
        assertEquals(1, recorded.jumboRequests.size)

        val answer = scans.scan(alice, "8726900010537")

        val product = answer.products.single()
        assertEquals("778049ZK", product.id)
        assertEquals(FoodBasis.PER_100_G, product.basis, "the word's list stored its values")
        assertEquals(294.0, product.per100.kcal)
        assertEquals(1, recorded.jumboRequests.size, "Jumbo is not asked for what is stored")
        assertEquals(1, ahCalls().size, "AH, which had nothing stored, is")
    }

    @Test
    fun aBarcodeNoStoreKnowsIsOkWithNoProductAndNoWordAndOpenFoodFactsIsAskedOnlyWithAContact() {
        val answer = scan("12345670")
        assertEquals(ProductScan("12345670", emptyList(), null, listOf(StoreSearch(Store.AH, now.toString()), StoreSearch(Store.JUMBO, now.toString()))), answer)
        assertTrue(recorded.requests.none { it.startsWith("world.openfoodfacts.org") }, "no contact: not asked")

        scans = scansOf(recorded.finder(withOff = true))
        val again = scan("12345679")
        assertTrue(again.products.isEmpty() && again.word == null)
        assertEquals(1, recorded.requests.count { it.startsWith("world.openfoodfacts.org") })
    }

    @Test
    fun aBarcodeOnlyOpenFoodFactsKnowsGivesItsProductWithoutAStore() {
        recorded.unknownAtAh += "8712800035626"
        scans = scansOf(recorded.finder(withOff = true))

        val answer = scan("8712800035626")

        val product = answer.products.single()
        assertNull(product.store)
        assertEquals("8712800035626", product.id)
        assertEquals("8712800035626", product.ean)
        assertEquals(now.toString(), product.fetchedAt)
        assertEquals(answer.word, likeWord(product.name, product.brand.orEmpty()))
        assertTrue(answer.word != null)
        assertTrue(answer.stores.all { it.problem == null })
    }

    @Test
    fun openFoodFactsIsNotAskedWhileAStoreKnowsTheBarcode() {
        scans = scansOf(recorded.finder(withOff = true))
        scan("7311310331276")
        assertTrue(recorded.requests.none { it.startsWith("world.openfoodfacts.org") })
    }

    @Test
    fun aSecondScanOfAnyBarcodeFromAnotherAccountMakesNoCallWhileWhatIsStoredIsKept() {
        val codes = listOf("8726900010537", "5000112646719", "7311310331276", "12345670")
        val first = codes.map(::scan)
        val calls = recorded.requests.size

        assertEquals(first, codes.map { scan(it, account = 2L) })
        assertEquals(calls, recorded.requests.size)
    }

    @Test
    fun whatIsNotKnownIsAskedAgainAfterADayAndTheValuesAfterTheirTime() {
        scan("5000112646719")
        assertEquals(2, ahCalls().size)
        assertEquals(1, recorded.jumboRequests.size)

        now += Duration.ofHours(23)
        scan("5000112646719")
        assertEquals(2, ahCalls().size)
        assertEquals(1, recorded.jumboRequests.size, "Jumbo's \"not known\" is remembered for a day")

        now += Duration.ofHours(2)
        scan("5000112646719")
        assertEquals(2, ahCalls().size, "AH's product is kept")
        assertEquals(2, recorded.jumboRequests.size)

        now += Duration.ofDays(91)
        scan("5000112646719")
        assertEquals(4, ahCalls().size, "the product and its values again")
    }

    @Test
    fun aStoreThatFailsIsNamedTheOtherAnswersAndTheFailureIsNotRemembered() {
        recorded.jumboStatus = HttpStatusCode.InternalServerError
        val answer = scan("7311310331276")

        assertEquals(listOf(Store.AH), answer.products.map { it.store })
        assertEquals(listOf(StoreSearch(Store.AH, now.toString()), StoreSearch(Store.JUMBO, problem = StoreSearchProblem.FAILED)), answer.stores)
        assertEquals("tortilla wraps", answer.word)

        recorded.jumboStatus = null
        val later = scan("7311310331276")
        assertEquals(listOf(Store.JUMBO, Store.AH), later.products.map { it.store })
        assertEquals(2, recorded.jumboRequests.size, "Jumbo is asked again, AH is not")
        assertEquals(2, ahCalls().size)
    }

    @Test
    fun ahFailingIsNamedAndJumboAnswers() {
        recorded.ahStatus = HttpStatusCode.ServiceUnavailable
        val answer = scan("7311310331276")

        assertEquals(listOf(Store.JUMBO), answer.products.map { it.store })
        assertEquals(StoreSearchProblem.FAILED, answer.stores.single { it.store == Store.AH }.problem)
        assertNull(answer.stores.single { it.store == Store.JUMBO }.problem)
    }

    @Test
    fun aStoreThatDoesNotListTheBarcodeItselfIsNotTakenForTheProduct() {
        // Jumbo's search found a product, but with another barcode: no product of that barcode.
        recorded.jumboEdit = { it.replace("7311310331276", "7311310331277") }
        val answer = scan("7311310331276")

        assertEquals(listOf(Store.AH), answer.products.map { it.store })
    }

    @Test
    fun aBarcodeThatIsNoBarcodeIsRefusedWithoutACallToAStore() {
        for (code in listOf(null, "", "1234567", "123456789", "1234567890", "12345678901", "123456789012345", "7311310abc276", "7311 3103 3127")) {
            assertFailsWith<IllegalArgumentException>(code.toString()) { scan(code) }
        }
        assertEquals(emptyList(), recorded.requests)
    }

    @Test
    fun aTwelveDigitAndAFourteenDigitCodeAreTheThirteenDigitOnesOfTheSameProduct() {
        assertEquals("0073113103312", scan("073113103312").barcode)
        val answer = scan("07311310331276")
        assertEquals("7311310331276", answer.barcode)
        assertEquals(listOf(Store.JUMBO, Store.AH), answer.products.map { it.store })
    }

    @Test
    fun anAccountScansTenBarcodesAMinuteThatAskAStoreAndTheNextIsToldToWaitButStoredOnesStillAnswer() {
        val codes = (0 until ProductScans.SCANS_PER_MINUTE).map { "1234567$it" }
        codes.forEach { assertTrue(scan(it).stores.all { s -> s.problem == null }) }
        scan("5000112646719", 2L)
        val calls = recorded.requests.size

        val over = scan("7311310331276")
        assertEquals(listOf(StoreSearchProblem.TOO_MANY_SEARCHES, StoreSearchProblem.TOO_MANY_SEARCHES), over.stores.map { it.problem })
        assertTrue(over.products.isEmpty() && over.word == null)
        assertEquals(calls, recorded.requests.size, "no call beyond the limit")
        assertEquals("zero sugar", scan("5000112646719").word, "what is stored costs nothing and answers")
        assertEquals(calls, recorded.requests.size)

        now += Duration.ofMinutes(1)
        assertTrue(scan("7311310331276").stores.all { it.problem == null })
    }

    @Test
    fun aValuesCallIsNotRepeatedForAProductAWordStoredWithItsValuesAndTheScanLeavesTheBarcodeOnIt() = runBlocking {
        var valuesCalls = 0
        val source = object : BarcodeSource {
            override val store = Store.AH
            override suspend fun list(word: String) = listOf(StoreListing("p1", "Wraps naturel 8 stuks"))
            override suspend fun listing(barcode: String) = StoreListing("p1", "Wraps naturel 8 stuks", ean = barcode)
            override suspend fun values(listing: StoreListing): ProductValues = ProductValues.NONE.also { valuesCalls++ }
        }
        val comparisons = ProductComparisons(searches, listOf(source), Duration.ofDays(7), Duration.ofDays(90), scope) { now }
        val scanning = scansOf(recorded.finder(false), source)

        assertEquals("p1", scanning.scan(alice, "12345670").products.single().id)
        val listed = comparisons.compare(alice, "wraps").products.single()

        assertEquals(1, valuesCalls, "the word's list does not ask for the values again")
        assertEquals("12345670", listed.ean, "the list gives none, the product keeps the scanned one")
        assertEquals("p1", scanning.scan(alice, "12345670").products.single().id)
        assertEquals(1, valuesCalls)
    }

    private fun jumboProduct(code: String, account: Long = alice) = runBlocking { scans.jumboProduct(account, code) }

    @Test
    fun theLabelLookupGetsJumbosProductAsTheScanFindsItAndAsksOnlyJumbo() {
        val (product, problem) = jumboProduct("7311310331276")

        assertNull(problem)
        assertEquals("jumbo:81319ZK", product!!.source)
        assertEquals("Santa Maria Tortilla Wraps Medium 8 Stuks 320 g", product.name)
        assertEquals("Santa Maria", product.brand)
        assertEquals(FoodBasis.PER_100_G, product.basis)
        assertEquals(297.0, product.per100.kcal)
        assertEquals(PackSize(grams = 320.0), product.pack)
        assertEquals(emptyList(), ahCalls(), "AH is the lookup's own to ask")
        assertEquals(1, recorded.jumboRequests.size)

        assertEquals("81319ZK", scan("7311310331276", account = 2L).products.single { it.store == Store.JUMBO }.id)
        assertEquals(1, recorded.jumboRequests.size, "the scan finds what the lookup stored, and the other way round")
        assertEquals(product to null, jumboProduct("7311310331276", account = 2L))
        assertEquals(1, recorded.jumboRequests.size)
    }

    @Test
    fun theLabelLookupIsToldWhatKeptJumboFromAnsweringAndANotKnownIsRemembered() {
        recorded.jumboStatus = HttpStatusCode.InternalServerError
        assertEquals(null to LookupProblem.JUMBO_FAILED, jumboProduct("8726900010537"))

        recorded.jumboStatus = null
        assertEquals(null to null, jumboProduct("12345670"))
        assertEquals(null to null, jumboProduct("12345670"))
        assertEquals(2, recorded.jumboRequests.size, "the failure is asked again, the barcode Jumbo has not got is not")
    }

    @Test
    fun theLabelLookupCountsAgainstTheAccountsScansAndBeyondThemJumboIsNotAsked() {
        val codes = (0 until ProductScans.SCANS_PER_MINUTE - 1).map { "1234567$it" }
        codes.forEach { scan(it) }
        assertEquals(null to null, jumboProduct("87654325"))
        val calls = recorded.requests.size

        assertEquals(null to LookupProblem.JUMBO_BUSY, jumboProduct("8726900010537"))
        assertEquals(StoreSearchProblem.TOO_MANY_SEARCHES, scan("7311310331276").stores.first().problem)
        assertEquals(calls, recorded.requests.size, "no call beyond the limit")
        assertNull(jumboProduct("8726900010537", account = 2L).second, "another account has its own")
    }

    @Test
    fun aBarcodeTheScanRefusesOrAServerWithoutJumboAsksNothing() {
        assertEquals(null to null, jumboProduct("1234567890"))
        scans = scansOf(recorded.finder(withOff = false), recorded.ah)
        assertEquals(null to null, jumboProduct("8726900010537"))
        assertEquals(emptyList(), recorded.requests)
    }
}
