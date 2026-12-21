package dev.tobins.mealplanner.app.ingredients

import androidx.compose.runtime.saveable.SaverScope
import dev.tobins.mealplanner.api.ComparedProduct
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.PackSize
import dev.tobins.mealplanner.api.ProductComparison
import dev.tobins.mealplanner.api.ProductScan
import dev.tobins.mealplanner.api.ProductVerdict
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.StoreSearch
import dev.tobins.mealplanner.api.StoreSearchProblem
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.ui.Load
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What the scan in the shop (issue 709) asks, which products it holds against the scanned one and how, without drawing it
 * and without a real server: the barcode first, then the word of each store on its own, as the comparison asks it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ScanAlternativesStateTest {
    private fun product(
        store: Store?, id: String, kcal: Double?, protein: Double? = 8.0, fibre: Double? = 3.0, price: Double? = 1.5,
        packGrams: Double? = 400.0, ean: String? = null,
    ) = ComparedProduct(
        store, id, "$store $id", null, null, price, ean = ean,
        basis = if (kcal == null) null else FoodBasis.PER_100_G,
        per100 = if (kcal == null) Nutrition(null, null, null, null, null, null, null, null) else Nutrition(kcal, protein, 6.0, null, 40.0, null, fibre, null),
        pack = packGrams?.let { PackSize(grams = it) },
        fetchedAt = "2026-12-17T09:00:00Z",
    )

    // The scanned product: Jumbo's plain wraps, 312 kcal, 7.9 g protein, 2.4 g fibre (a score of 1.8), €2.93 per kg.
    private val scannedWraps = product(Store.JUMBO, "6", 312.0, protein = 7.9, fibre = 2.4, price = 1.09, packGrams = 372.0, ean = "8718452012352")

    // AH: plain (1.9, €2.40 per kg), protein wraps (6.4), one without values, and AH's own listing of the
    // scanned barcode (AH's search gives no barcode; the scan answer names it as the same product).
    private val plain = product(Store.AH, "1", 305.0, protein = 8.1, fibre = 2.6, price = 1.19, packGrams = 496.0)
    private val proteinWraps = product(Store.AH, "2", 262.0, protein = 21.0, fibre = 9.5, price = 2.49, packGrams = 240.0)
    private val noValues = product(Store.AH, "3", null, price = 0.59, packGrams = 300.0)

    // Jumbo: low carb (9.8), wholegrain without its fibre (2.1, fibre not known) and without a pack size, and the scanned one.
    private val lowCarb = product(Store.JUMBO, "4", 214.0, protein = 14.0, fibre = 21.0, price = 2.29, packGrams = 160.0)
    private val wholegrain = product(Store.JUMBO, "5", 291.0, protein = 12.0, fibre = null, price = 2.19, packGrams = null)

    private val ahAnswer = ProductComparison("tortilla wraps", listOf(plain, proteinWraps, noValues), listOf(StoreSearch(Store.AH, "2026-12-17T09:00:00Z")))
    private val jumboAnswer = ProductComparison("tortilla wraps", listOf(lowCarb, wholegrain, scannedWraps), listOf(StoreSearch(Store.JUMBO, "2026-12-17T09:00:00Z")))

    private val bothStoresAnswered = listOf(StoreSearch(Store.AH, "2026-12-17T09:00:00Z"), StoreSearch(Store.JUMBO, "2026-12-17T09:00:00Z"))
    private val wrapsScan = ProductScan("8718452012352", listOf(scannedWraps), "tortilla wraps", bothStoresAnswered)

    /** A server whose barcode and stores answer when the test says, and that keeps what was asked. */
    private class FakeServer : ScanServer {
        val asked = mutableListOf<String>()
        val waiting = mutableMapOf<Store, CompletableDeferred<ProductComparison>>()
        var scanAnswer = CompletableDeferred<ProductScan>()
        val created = mutableListOf<IngredientInput>()

        override suspend fun scan(digits: String): ProductScan {
            asked += "scan $digits"
            return scanAnswer.await()
        }

        override suspend fun compare(word: String, store: Store): ProductComparison {
            asked += "$store $word"
            return CompletableDeferred<ProductComparison>().also { waiting[store] = it }.await()
        }

        override suspend fun ingredients() = emptyList<Ingredient>()

        override suspend fun createIngredient(input: IngredientInput): Ingredient {
            created += input
            return Ingredient(70, input.name, null, null, null, null, null, false)
        }

        override suspend fun judge(store: Store, id: String, verdict: ProductVerdict?) = Unit

        fun answer(store: Store, comparison: ProductComparison) = waiting.remove(store)!!.complete(comparison)

        fun fail(store: Store, error: Exception) = waiting.remove(store)!!.completeExceptionally(error)
    }

    private class Screen(val state: ScanAlternativesState, val server: FakeServer)

    /** Both stores answer the word asked, so that no call is left open when the test ends. */
    private fun TestScope.answerBoth(screen: Screen) {
        screen.server.answer(Store.AH, ahAnswer)
        screen.server.answer(Store.JUMBO, jumboAnswer)
        runCurrent()
    }

    private fun TestScope.screen(place: ScanAlternativesState.Place = ScanAlternativesState.Place(), server: FakeServer = FakeServer()) =
        Screen(ScanAlternativesState(server, this, { Strings.English }, { }, place), server)

    /** The plain Jumbo wraps typed in on the camera, the barcode answered, and both stores answered with [ah] and [jumbo]. */
    private fun TestScope.scanned(ah: ProductComparison = ahAnswer, jumbo: ProductComparison = jumboAnswer): Screen {
        val screen = screen()
        screen.state.typedBarcode("8718 4520 1235 2")
        runCurrent()
        screen.server.scanAnswer.complete(wrapsScan)
        runCurrent()
        screen.server.answer(Store.AH, ah)
        screen.server.answer(Store.JUMBO, jumbo)
        runCurrent()
        return screen
    }

    private fun List<CompareRow>.ids() = map { it.product.id }

    @Test
    fun theBarcodeIsAskedFirstAndThenEachStoreForItsWordAndTheCameraCloses() = runTest {
        val screen = screen()
        assertTrue(screen.state.camera != null, "the camera opens first")
        screen.state.typedBarcode("12")
        assertTrue(screen.state.camera != null, "not a barcode: nothing is asked")
        screen.state.typedBarcode("8718 4520 1235 2")
        runCurrent()
        assertNull(screen.state.camera)
        assertEquals(Load.Loading, screen.state.scan)
        assertEquals(listOf("scan 8718452012352"), screen.server.asked)

        screen.server.scanAnswer.complete(wrapsScan)
        runCurrent()
        assertEquals(scannedWraps, screen.state.scanned)
        assertEquals("tortilla wraps", screen.state.compare.word)
        assertEquals(listOf("scan 8718452012352", "AH tortilla wraps", "JUMBO tortilla wraps"), screen.server.asked)
        assertFalse(screen.state.wordFieldOpen)
        answerBoth(screen)
    }

    @Test
    fun oneStoresProductsShowWhileTheOtherIsStillAskedAndAStoreThatDidNotAnswerIsNamed() = runTest {
        val screen = screen()
        screen.state.typedBarcode("8718452012352")
        runCurrent()
        screen.server.scanAnswer.complete(wrapsScan)
        runCurrent()
        assertEquals(listOf(StoreNote.Asking(Store.AH), StoreNote.Asking(Store.JUMBO)), screen.state.compare.storeNotes)

        screen.server.answer(Store.JUMBO, jumboAnswer)
        runCurrent()
        assertEquals(listOf("4", "5"), screen.state.groups!!.better.ids(), "Jumbo's like products, while AH is asked")
        assertEquals(listOf(StoreNote.Asking(Store.AH)), screen.state.compare.storeNotes)

        screen.server.fail(Store.AH, AppError("The server did not answer"))
        runCurrent()
        val note = assertIs<StoreNote.Failed>(screen.state.compare.storeNotes.single())
        assertEquals(Store.AH, note.store)
        assertFalse(screen.state.nothingFound)

        screen.state.compare.retry(Store.AH)
        runCurrent()
        screen.server.answer(Store.AH, ahAnswer)
        runCurrent()
        assertEquals(listOf("4", "2", "5", "1"), screen.state.groups!!.better.ids())
        assertEquals(emptyList(), screen.state.compare.storeNotes)
    }

    @Test
    fun theScannedProductIsNotListedAgainNeitherAsTheSameStoresProductNorByItsBarcode() = runTest {
        // AH lists the same barcode under its own number (as Jumbo does, with the barcode given).
        val atAh = product(Store.AH, "9", 312.0, protein = 7.9, fibre = 2.4, ean = "08718452012352")
        val screen = scanned(ah = ahAnswer.copy(products = ahAnswer.products + atAh))
        val listed = screen.state.rows.ids()
        assertFalse("6" in listed, "the scanned product itself")
        assertFalse("9" in listed, "the same barcode at the other store")
        assertEquals(setOf("1", "2", "3", "4", "5"), listed.toSet())
    }

    @Test
    fun theTwoGroupsFollowTheSortBestFirstAndAValueNotKnownIsNeverBetter() = runTest {
        val screen = scanned()
        val state = screen.state
        fun groups(sort: CompareSort): Pair<List<String>, List<String>> {
            state.compare.sortBy(sort)
            val groups = state.groups!!
            return groups.better.ids() to groups.rest.ids()
        }
        // Best mix: the score, fibre not known counting as none (the wholegrain's 2.1 beats 1.8), as the comparison ranks.
        assertEquals(listOf("4", "2", "5", "1") to listOf("3"), groups(CompareSort.MIX))
        assertEquals(IngredientsMsg.SCAN_BETTER_MIX, state.betterLine)
        assertEquals(listOf("2", "4", "5", "1") to listOf("3"), groups(CompareSort.PROTEIN))
        assertEquals(listOf("4", "2", "5", "1") to listOf("3"), groups(CompareSort.CALORIES))
        // The wholegrain's fibre is not known: never better on fibre, whatever it may hold.
        assertEquals(listOf("4", "2", "1") to listOf("5", "3"), groups(CompareSort.FIBRE))
        // Only the AH plain wraps are cheaper per kg; the wholegrain has no pack size, so no price per kg; the one
        // without values is cheaper still, but the comparison ranks it under every product with values.
        assertEquals(listOf("1") to listOf("2", "4", "5", "3"), groups(CompareSort.PRICE))
        assertEquals(IngredientsMsg.SCAN_BETTER_PRICE, state.betterLine)
    }

    @Test
    fun eachRowSaysHowItsValuesDifferFromTheScannedOnesInWhatTheyShow() = runTest {
        val state = scanned().state
        val rows = state.rows.associateBy { it.product.id }
        assertEquals(
            listOf(
                Difference(ValueChange.LESS, 98.0, better = true),
                Difference(ValueChange.MORE, 6.1, better = true),
                Difference(ValueChange.MORE, 18.6, better = true),
            ),
            state.differences(rows.getValue("4")),
        )
        assertEquals(Difference(ValueChange.NOT_KNOWN, null, better = false), state.differences(rows.getValue("5"))[2], "fibre not on its label")
        assertEquals(Difference(ValueChange.LESS, 7.0, better = true), state.differences(rows.getValue("1"))[0])
        assertEquals(List(3) { Difference(ValueChange.NOT_KNOWN, null, better = false) }, state.differences(rows.getValue("3")))
        // More calories is not better; what rounds to nothing at one decimal is the same.
        assertEquals(Difference(ValueChange.MORE, 10.0, better = false), difference(322.0, 312.0, lowerIsBetter = true, whole = true))
        assertEquals(Difference(ValueChange.SAME, null, better = false), difference(7.94, 7.9, lowerIsBetter = false, whole = false))
    }

    @Test
    fun bestMixHasTheComparisonsRoundingAndTieRuleAndNotAgainIsNeverBetter() = runTest {
        // 1.8 as the scanned to one decimal: fewer calories breaks the tie, as in the comparison's order; the same calories do not.
        val tieFewer = product(Store.AH, "7", 300.0, protein = 8.25, fibre = 2.04)
        val tieSame = product(Store.AH, "8", 312.0, protein = 8.3, fibre = 2.0)
        val disliked = lowCarb.copy(id = "10", verdict = ProductVerdict.NOT_AGAIN)
        val state = scanned(ah = ProductComparison("tortilla wraps", listOf(tieFewer, tieSame)), jumbo = ProductComparison("tortilla wraps", listOf(disliked))).state
        val groups = state.groups!!
        assertEquals(listOf("7"), groups.better.ids())
        assertEquals(listOf("8", "10"), groups.rest.ids(), "the one said \"Not again\" of comes last, as in the comparison")
    }

    @Test
    fun betterThanYoursUnderBestMixIsByTheScoreAndEachRowSaysHowMuchHigherItsScoreIs() = runTest {
        // More protein and fibre in grams but far more calories: 12 + 2 g for 600 kcal is 1.2, under the scanned 1.8.
        val heavy = product(Store.AH, "11", 600.0, protein = 12.0, fibre = 2.0)
        // Fewer grams but few calories: 3 + 1 g for 100 kcal is 2.2.
        val light = product(Store.AH, "12", 100.0, protein = 3.0, fibre = 1.0)
        val state = scanned(ah = ProductComparison("tortilla wraps", listOf(heavy, light)), jumbo = ProductComparison("tortilla wraps", listOf(lowCarb))).state
        val groups = state.groups!!
        assertEquals(listOf("4", "12"), groups.better.ids())
        assertEquals(listOf("11"), groups.rest.ids())
        assertEquals(IngredientsMsg.SCAN_BETTER_MIX, state.betterLine)
        val rows = state.rows.associateBy { it.product.id }
        assertEquals(Difference(ValueChange.MORE, 8.0, better = true), state.scoreDifference(rows.getValue("4")))
        assertEquals(Difference(ValueChange.MORE, 0.4, better = true), state.scoreDifference(rows.getValue("12")))
        assertEquals(Difference(ValueChange.LESS, 0.6, better = false), state.scoreDifference(rows.getValue("11")))
    }

    @Test
    fun aLowerPriceIsPerLitreForAScannedPackInMillilitres() = runTest {
        val screen = screen()
        screen.state.typedBarcode("8718452012352")
        runCurrent()
        val drink = scannedWraps.copy(basis = FoodBasis.PER_100_ML, pack = PackSize(ml = 1000.0))
        screen.server.scanAnswer.complete(wrapsScan.copy(products = listOf(drink)))
        runCurrent()
        answerBoth(screen)
        screen.state.compare.sortBy(CompareSort.PRICE)
        assertEquals(IngredientsMsg.SCAN_BETTER_PRICE_LITRE, screen.state.betterLine)
    }

    @Test
    fun changeAsksTheStoresForTheNewWordAndBackClosesTheFieldFirst() = runTest {
        val screen = scanned()
        val state = screen.state
        state.change()
        assertTrue(state.wordFieldOpen)
        assertEquals("tortilla wraps", state.compare.typed)
        assertTrue(state.back(), "back closes the field")
        assertFalse(state.wordFieldOpen)
        assertEquals("tortilla wraps", state.compare.word)

        state.change()
        state.typeWord("  low   carb wraps ")
        state.searchWord()
        runCurrent()
        assertFalse(state.wordFieldOpen)
        assertEquals("low carb wraps", state.compare.word)
        assertTrue(screen.server.asked.containsAll(listOf("AH low carb wraps", "JUMBO low carb wraps")))
        assertEquals(emptyList(), state.rows, "the old word's products are gone")
        answerBoth(screen)

        state.compare.open("JUMBO:4")
        assertTrue(state.back(), "a sheet is closed first")
        assertNull(state.compare.sheet)
        assertFalse(state.back(), "then the screen goes")
    }

    @Test
    fun aBarcodeNobodyKnowsAsksNothingUntilAWordIsTypedAndListsThemWithoutGroups() = runTest {
        val screen = screen()
        val state = screen.state
        state.scanned("4006381333931")
        assertTrue(state.camera != null, "the camera reads only once it is allowed")
        state.camera!!.cameraAnswered(true)
        state.scanned("4006381333931")
        runCurrent()
        screen.server.scanAnswer.complete(ProductScan("4006381333931", stores = bothStoresAnswered))
        runCurrent()
        assertTrue(state.unknown)
        assertTrue(state.wordFieldOpen)
        assertEquals("", state.compare.typed)
        assertEquals(listOf("scan 4006381333931"), screen.server.asked, "nothing is searched")
        assertEquals(emptyList(), state.scanNotes)
        assertFalse(state.back(), "back leaves: there is nothing to go back to")

        state.typeWord("w")
        state.searchWord()
        assertEquals(listOf("scan 4006381333931"), screen.server.asked, "one letter asks nothing")
        state.typeWord("wraps")
        state.searchWord()
        runCurrent()
        assertEquals(listOf("scan 4006381333931", "AH wraps", "JUMBO wraps"), screen.server.asked)
        screen.server.answer(Store.AH, ahAnswer)
        screen.server.answer(Store.JUMBO, jumboAnswer)
        runCurrent()
        assertNull(state.groups, "nothing to hold them against")
        assertEquals(listOf("4", "2", "5", "1", "6", "3"), state.rows.ids(), "the comparison's order")
    }

    @Test
    fun aBarcodeNotFoundWhileAStoreDidNotAnswerNamesTheStoreAndCanBeAskedAgain() = runTest {
        val screen = screen()
        val state = screen.state
        state.typedBarcode("8718452012352")
        runCurrent()
        screen.server.scanAnswer.complete(
            ProductScan("8718452012352", stores = listOf(StoreSearch(Store.AH, "2026-12-17T09:00:00Z"), StoreSearch(Store.JUMBO, null, StoreSearchProblem.TOO_MANY_SEARCHES))),
        )
        runCurrent()
        assertEquals(listOf(StoreNote.Old(Store.JUMBO, StoreSearchProblem.TOO_MANY_SEARCHES, null)), state.scanNotes)

        screen.server.scanAnswer = CompletableDeferred()
        state.retryScan()
        runCurrent()
        screen.server.scanAnswer.complete(wrapsScan)
        runCurrent()
        assertEquals(scannedWraps, state.scanned)
        assertEquals("tortilla wraps", state.compare.word, "the word now known is asked")
        assertEquals(emptyList(), state.scanNotes)
        answerBoth(screen)
    }

    /**
     * "Save to my foods" on the scanned card saves the product as the comparison does (issue 720): a Jumbo product with its
     * sku as the label's source, so that a later comparison or scan knows the food is that product, also without a barcode.
     */
    @Test
    fun theScannedJumboProductIsSavedWithItsSkuAsItsSource() = runTest {
        val screen = scanned()
        screen.state.compare.save(screen.state.scanned!!)
        runCurrent()
        val sent = screen.server.created.single()
        assertEquals(listOf("jumbo:6", "8718452012352"), listOf(sent.label?.source, sent.barcode))
        assertEquals(70L, screen.state.compare.foodOf(scannedWraps))
    }

    @Test
    fun aFailedLookupIsKeptToBeAskedAgain() = runTest {
        val screen = screen()
        screen.state.typedBarcode("8718452012352")
        runCurrent()
        screen.server.scanAnswer.completeExceptionally(AppError("The server did not answer"))
        runCurrent()
        assertIs<Load.Failed>(screen.state.scan)
        assertFalse(screen.state.wordFieldOpen, "nothing is asked of the person while the barcode is not answered")
    }

    @Test
    fun thePlaceIsKeptOverARecreatedActivityAndTheBarcodeAndWordAreAskedAgain() = runTest {
        val first = scanned()
        first.state.compare.sortBy(CompareSort.FIBRE)
        first.state.compare.open("JUMBO:4")
        val scope = SaverScope { true }
        val saver = ScanAlternativesState.saver { place -> ScanAlternativesState(FakeServer(), this, { Strings.English }, { }, place) }
        val again = saver.restore(with(saver) { scope.save(first.state) }!!)!!
        assertNull(again.camera)
        assertEquals("8718452012352", again.barcode)
        assertEquals(CompareSort.FIBRE, again.compare.sort)
        assertEquals(CompareSheet.Product("JUMBO:4"), again.compare.sheet)
        assertEquals("tortilla wraps", again.compare.word)
    }

    @Test
    fun theAlternativesKeepTheSortsOrderWhateverTheNamesSayOfTheWord() = runTest {
        fun order(ah: ProductComparison) = scanned(ah = ah).state.rows.ids()
        val plainOrder = order(ahAnswer)
        val named = ahAnswer.copy(products = listOf(plain.copy(namesSearch = true), proteinWraps.copy(namesSearch = false), noValues.copy(namesSearch = false)))

        assertEquals(plainOrder, order(named))
        assertTrue(scanned(ah = named).state.rows.none { it.apart })
    }
}
