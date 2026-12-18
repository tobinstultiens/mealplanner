package dev.tobins.mealplanner.app.ingredients

import androidx.compose.runtime.saveable.SaverScope
import dev.tobins.mealplanner.api.ComparedProduct
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.LabelSource
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.PackSize
import dev.tobins.mealplanner.api.ProductComparison
import dev.tobins.mealplanner.api.ProductVerdict
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.StoreSearch
import dev.tobins.mealplanner.api.StoreSearchProblem
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.AppError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the comparison of the stores' products asks, lists, orders and saves, without drawing it and without a real server. */
@OptIn(ExperimentalCoroutinesApi::class)
class CompareStateTest {
    private fun values(kcal: Double, protein: Double, fibre: Double?, carbs: Double = 40.0, fat: Double = 6.0) =
        Nutrition(kcal, protein, fat, null, carbs, null, fibre, null)

    private fun product(
        store: Store, id: String, kcal: Double?, protein: Double = 8.0, fibre: Double? = 3.0, price: Double? = 1.5,
        packGrams: Double? = 400.0, pieces: Int? = null, pieceGrams: Double? = null, ean: String? = null,
    ) = ComparedProduct(
        store, id, "$store $id", null, null, price, ean = ean,
        basis = if (kcal == null) null else FoodBasis.PER_100_G,
        per100 = if (kcal == null) Nutrition(null, null, null, null, null, null, null, null) else values(kcal, protein, fibre),
        pack = packGrams?.let { PackSize(grams = it) }, pieces = pieces, piece = pieceGrams?.let { PackSize(grams = it) },
        fetchedAt = "2026-12-17T09:00:00Z",
    )

    private fun ComparedProduct.onOffer(text: String?) = copy(promotion = text)

    // AH: plain wraps (no piece), protein wraps (piece 40 g), without values (with a piece); Jumbo: low carb (piece 40 g, the
    // most fibre and fewest kcal), wholegrain (fibre not given, no pack size), and plain (piece 62 g).
    private val plain = product(Store.AH, "1", 305.0, protein = 8.1, fibre = 2.6, price = 1.19, packGrams = 496.0)
    private val protein = product(Store.AH, "2", 262.0, protein = 21.0, fibre = 9.5, price = 2.49, packGrams = 240.0, pieces = 6, pieceGrams = 40.0)
    private val noValues = product(Store.AH, "3", null, price = 1.59, packGrams = 300.0, pieces = 12, pieceGrams = 25.0)
    private val lowCarb = product(Store.JUMBO, "4", 214.0, protein = 14.0, fibre = 21.0, price = 2.29, packGrams = 160.0, pieces = 4, pieceGrams = 40.0, ean = "8718452012345")
    private val wholegrain = product(Store.JUMBO, "5", 291.0, protein = 12.0, fibre = null, price = 2.19, packGrams = null)
    private val jumboPlain = product(Store.JUMBO, "6", 312.0, protein = 7.9, fibre = 2.4, price = 1.09, packGrams = 372.0, pieces = 6, pieceGrams = 62.0)

    private val ahAnswer = ProductComparison("wraps", listOf(plain, protein, noValues), listOf(StoreSearch(Store.AH, "2026-12-17T09:00:00Z")))
    private val jumboAnswer = ProductComparison("wraps", listOf(lowCarb, wholegrain, jumboPlain), listOf(StoreSearch(Store.JUMBO, "2026-12-17T09:00:00Z")))

    /** A server whose stores answer when the test says ([answer], [fail]), and that keeps what was asked and sent. */
    private class FakeServer : CompareServer {
        val asked = mutableListOf<String>()
        val waiting = mutableMapOf<Store, CompletableDeferred<ProductComparison>>()
        val sent = mutableListOf<IngredientInput>()
        var catalogue = listOf(Ingredient(9, "JUMBO 4", null, null, null, null, null, false))

        override suspend fun compare(word: String, store: Store): ProductComparison {
            asked += "$store $word"
            return CompletableDeferred<ProductComparison>().also { waiting[store] = it }.await()
        }

        override suspend fun ingredients() = catalogue

        override suspend fun createIngredient(input: IngredientInput): Ingredient {
            sent += input
            return Ingredient(70, input.name, null, null, null, null, null, false)
        }

        /** Each verdict sent, as `JUMBO 4 NOT_AGAIN` (`null` when taken back), and while set what the server answers it with. */
        val judged = mutableListOf<String>()
        var refuse: Exception? = null

        override suspend fun judge(store: Store, id: String, verdict: ProductVerdict?) {
            judged += "$store $id $verdict"
            refuse?.let { throw it }
        }

        fun answer(store: Store, comparison: ProductComparison) = waiting.remove(store)!!.complete(comparison)

        fun fail(store: Store, error: Exception) = waiting.remove(store)!!.completeExceptionally(error)
    }

    private class Screen(val state: CompareState, val server: FakeServer, val said: MutableList<String>)

    private fun TestScope.screen(place: CompareState.Place = CompareState.Place(), server: FakeServer = FakeServer()): Screen {
        val said = mutableListOf<String>()
        return Screen(CompareState(server, this, { Strings.English }, { said += it }, place), server, said)
    }

    /** The comparison with "wraps" asked and both stores answered. */
    private fun TestScope.answered(): Screen {
        val screen = screen()
        screen.state.type("wraps")
        screen.state.search()
        runCurrent()
        screen.server.answer(Store.AH, ahAnswer)
        screen.server.answer(Store.JUMBO, jumboAnswer)
        runCurrent()
        return screen
    }

    private fun CompareState.order(): List<String> = rows.map { it.product.id }

    @Test
    fun eachStoreIsAskedOnItsOwnAndItsProductsShowWhileTheOtherIsStillBeingAsked() = runTest {
        val screen = screen()
        screen.state.type("  Tortilla   wraps ")
        screen.state.search()
        runCurrent()
        assertEquals(listOf("AH Tortilla wraps", "JUMBO Tortilla wraps"), screen.server.asked, "the word trimmed, one space between words")
        assertEquals(listOf(StoreNote.Asking(Store.AH), StoreNote.Asking(Store.JUMBO)), screen.state.storeNotes)

        screen.server.answer(Store.JUMBO, jumboAnswer)
        runCurrent()
        assertEquals(listOf("4", "5", "6"), screen.state.order(), "Jumbo's products, ranked, while AH is asked")
        assertEquals(listOf(StoreNote.Asking(Store.AH)), screen.state.storeNotes)
        screen.state.tick("JUMBO:4")
        screen.state.sortBy(CompareSort.FIBRE)
        assertEquals(listOf("4", "6", "5"), screen.state.order(), "they can be sorted and ticked meanwhile")

        screen.server.answer(Store.AH, ahAnswer)
        runCurrent()
        assertEquals(emptyList(), screen.state.storeNotes)
        assertEquals(listOf("JUMBO:4"), screen.state.ticked)
        assertEquals(6, screen.state.rows.size)
    }

    @Test
    fun aStoreThatDidNotAnswerIsNamedAndTheOthersProductsShow() = runTest {
        val screen = screen()
        screen.state.type("wraps")
        screen.state.search()
        runCurrent()
        screen.server.fail(Store.AH, AppError("The server did not answer"))
        screen.server.answer(Store.JUMBO, jumboAnswer)
        runCurrent()
        val note = assertIs<StoreNote.Failed>(screen.state.storeNotes.single())
        assertEquals(Store.AH, note.store)
        assertEquals(listOf("4", "5", "6"), screen.state.order())

        screen.state.retry(Store.AH)
        runCurrent()
        assertEquals(listOf(StoreNote.Asking(Store.AH)), screen.state.storeNotes)
        screen.server.answer(Store.AH, ahAnswer)
        runCurrent()
        assertEquals(6, screen.state.rows.size)
    }

    @Test
    fun aStoreTheServerCouldNotAskNowIsNamedWithTheAgeOfTheListItShows() = runTest {
        val screen = screen()
        screen.state.type("wraps")
        screen.state.search()
        runCurrent()
        screen.server.answer(Store.AH, ahAnswer.copy(stores = listOf(StoreSearch(Store.AH, "2026-12-01T09:00:00Z", StoreSearchProblem.FAILED))))
        screen.server.answer(Store.JUMBO, ProductComparison("wraps", stores = listOf(StoreSearch(Store.JUMBO, null, StoreSearchProblem.TOO_MANY_SEARCHES))))
        runCurrent()
        assertEquals(
            listOf(StoreNote.Old(Store.AH, StoreSearchProblem.FAILED, "2026-12-01T09:00:00Z"), StoreNote.Old(Store.JUMBO, StoreSearchProblem.TOO_MANY_SEARCHES, null)),
            screen.state.storeNotes,
        )
        assertEquals(listOf("2", "1", "3"), screen.state.order(), "the stored list is shown")
        assertFalse(screen.state.nothingFound)
    }

    @Test
    fun nothingFoundIsSaidOnceEveryStoreAnsweredWithoutProducts() = runTest {
        val screen = screen()
        screen.state.type("nothing")
        screen.state.search()
        runCurrent()
        assertFalse(screen.state.nothingFound, "not while the stores are asked")
        screen.server.answer(Store.AH, ProductComparison("nothing"))
        screen.server.answer(Store.JUMBO, ProductComparison("nothing"))
        runCurrent()
        assertTrue(screen.state.nothingFound)
    }

    @Test
    fun aWordUnderTwoLettersAsksNothing() = runTest {
        val screen = screen()
        screen.state.type(" w ")
        screen.state.search()
        runCurrent()
        assertEquals(emptyList(), screen.server.asked)
        assertEquals("", screen.state.word)
    }

    @Test
    fun eachSortHasItsOrderAndAProductWithoutValuesIsLast() = runTest {
        val screen = answered()
        val state = screen.state
        // (protein + fibre) per kcal: low carb 35/214, protein wraps 30.5/262, wholegrain 12/291 (fibre not known counts as
        // none), plain 10.7/305, Jumbo's plain 10.3/312.
        assertEquals(listOf("4", "2", "5", "1", "6", "3"), state.order())
        state.sortBy(CompareSort.PROTEIN)
        assertEquals(listOf("2", "4", "5", "1", "6", "3"), state.order())
        state.sortBy(CompareSort.CALORIES)
        assertEquals(listOf("4", "2", "5", "1", "6", "3"), state.order())
        state.sortBy(CompareSort.FIBRE)
        assertEquals(listOf("4", "2", "1", "6", "5", "3"), state.order(), "fibre not known after the known")
        state.sortBy(CompareSort.PRICE)
        // Per 100 g: plain 0.24, Jumbo's plain 0.29, protein 1.04, low carb 1.43; wholegrain has no pack size.
        assertEquals(listOf("1", "6", "2", "4", "5", "3"), state.order(), "without a pack size last, without values after")
        assertEquals(listOf(1, 2, 3, 4, 5, null), state.rows.map { it.rank })
    }

    @Test
    fun bestMixIsTheMostProteinPlusFibreAndOfTwoTheSameTheFewerCaloriesWinAndASalsaIsNotFirst() = runTest {
        val salsa = product(Store.AH, "7", 37.0, protein = 1.6, fibre = 1.0)
        val heavy = product(Store.AH, "8", 300.0, protein = 8.0, fibre = 3.0)
        val lean = product(Store.AH, "9", 220.0, protein = 9.0, fibre = 2.0)
        val rich = product(Store.AH, "10", 400.0, protein = 20.0, fibre = null)
        val screen = screen()
        screen.state.type("wraps")
        screen.state.search()
        runCurrent()
        screen.server.answer(Store.AH, ProductComparison("wraps", listOf(salsa, heavy, lean, rich, noValues), listOf(StoreSearch(Store.AH, "2026-12-17T09:00:00Z"))))
        screen.server.answer(Store.JUMBO, ProductComparison("wraps", emptyList(), listOf(StoreSearch(Store.JUMBO, "2026-12-17T09:00:00Z"))))
        runCurrent()
        // Protein plus fibre: rich 20, heavy 11 and lean 11 (lean has the fewer calories), salsa 2.6, nothing last.
        assertEquals(listOf("10", "9", "8", "7", "3"), screen.state.order())
        screen.state.showPerPiece(true)
        assertEquals(listOf("10", "9", "8", "7", "3"), screen.state.order(), "no piece known: the same")
    }

    @Test
    fun twoProductsWhoseSumsShowTheSamePerPieceAreOrderedByCaloriesAlsoWhenTheSumsDifferBehindTheDecimals() = runTest {
        // 0.1 + 0.2 is 0.30000000000000004: more than 0.3 as a number, the same as 0.3 as the row shows it.
        val bigger = product(Store.AH, "11", 300.0, protein = 0.1, fibre = 0.2, pieces = 2, pieceGrams = 100.0)
        val smaller = product(Store.AH, "12", 100.0, protein = 0.3, fibre = 0.0, pieces = 2, pieceGrams = 100.0)
        val screen = screen()
        screen.state.type("wraps")
        screen.state.search()
        runCurrent()
        screen.server.answer(Store.AH, ProductComparison("wraps", listOf(bigger, smaller), listOf(StoreSearch(Store.AH, "2026-12-17T09:00:00Z"))))
        screen.server.answer(Store.JUMBO, ProductComparison("wraps", emptyList(), listOf(StoreSearch(Store.JUMBO, "2026-12-17T09:00:00Z"))))
        runCurrent()
        screen.state.showPerPiece(true)
        assertTrue(screen.state.perPieceShown)
        assertEquals(listOf("12", "11"), screen.state.order())
    }

    @Test
    fun theLineOfThePriceOrderSaysPer100MlWhenEverythingListedIsADrinkAndElsePer100G() = runTest {
        fun drink(id: String) = product(Store.AH, id, 40.0, packGrams = null).copy(basis = FoodBasis.PER_100_ML, pack = PackSize(ml = 1000.0))
        val screen = screen()
        screen.state.type("cola")
        screen.state.search()
        runCurrent()
        screen.server.answer(Store.AH, ProductComparison("cola", listOf(drink("20"), drink("21")), listOf(StoreSearch(Store.AH, "2026-12-17T09:00:00Z"))))
        screen.server.answer(Store.JUMBO, ProductComparison("cola", emptyList(), listOf(StoreSearch(Store.JUMBO, "2026-12-17T09:00:00Z"))))
        runCurrent()
        val state = screen.state
        state.sortBy(CompareSort.PRICE)
        assertEquals(IngredientsMsg.COMPARE_ORDER_PRICE_ML, state.orderLine)
        state.sortBy(CompareSort.PROTEIN)
        assertEquals(IngredientsMsg.COMPARE_ORDER_PROTEIN, state.orderLine)

        val mixed = answered().state
        mixed.sortBy(CompareSort.PRICE)
        assertEquals(IngredientsMsg.COMPARE_ORDER_PRICE, mixed.orderLine)
    }

    @Test
    fun aProductOnOfferKeepsItsPromotionTextAndItsRegularPrice() = runTest {
        val offer = plain.onOffer("2e halve prijs bij aankoop van 2 verpakkingen")
        val screen = screen()
        screen.state.type("wraps")
        screen.state.search()
        runCurrent()
        screen.server.answer(Store.AH, ProductComparison("wraps", listOf(offer, protein.onOffer("  ")), listOf(StoreSearch(Store.AH, "2026-12-17T09:00:00Z"))))
        screen.server.answer(Store.JUMBO, jumboAnswer)
        runCurrent()
        val shown = screen.state.rows.map { it.product }
        assertEquals("2e halve prijs bij aankoop van 2 verpakkingen", shown.first { it.id == "1" }.promotion)
        assertEquals(1.19, shown.first { it.id == "1" }.priceEur, "the price stays the regular one")
        assertEquals(listOf("1"), shown.filter { !it.promotion.isNullOrBlank() }.map { it.id })
    }

    @Test
    fun theBestValuesAreMarkedAmongTheProductsWithValues() = runTest {
        val rows = answered().state.rows
        val bests = bests(rows)
        assertEquals(Bests(kcal = 214.0, proteinG = 21.0, fibreG = 21.0), bests)
        assertEquals(listOf("4"), rows.filter { bests.kcal(it) }.map { it.product.id })
        assertEquals(listOf("2"), rows.filter { bests.protein(it) }.map { it.product.id })
        assertTrue(rows.none { it.values == null && (bests.kcal(it) || bests.protein(it) || bests.fibre(it)) })
    }

    @Test
    fun perPieceIsOfferedOnlyWhenTwoOfTheListedProductsHaveTheWeightOfAPiece() = runTest {
        val screen = answered()
        val state = screen.state
        assertTrue(state.pieceOffered, "protein wraps, low carb, Jumbo's plain (and the one without values)")
        state.showPerPiece(true)
        assertTrue(state.perPieceShown)

        state.toggle(Store.JUMBO)
        // AH's: the protein wraps and the one without values have a piece, but without values its piece has no measure.
        assertFalse(state.pieceOffered, "only one product listed has the weight of a piece")
        assertFalse(state.perPieceShown)
        assertTrue(state.rows.none { it.perPiece })

        state.toggle(Store.JUMBO)
        assertTrue(state.perPieceShown, "the choice comes back with the products")
    }

    @Test
    fun perPieceAProductWithoutThePieceIsListedAfterWithItsValuesPer100() = runTest {
        val state = answered().state
        state.showPerPiece(true)
        // Per piece: low carb 85.6 kcal, protein wraps 104.8, Jumbo's plain 193.4; then plain and wholegrain per 100 g.
        state.sortBy(CompareSort.CALORIES)
        assertEquals(listOf("4", "2", "6", "5", "1", "3"), state.order())
        val protein = state.rows.first { it.product.id == "2" }
        assertTrue(protein.perPiece)
        assertEquals(262.0 * 0.4, protein.values!!.kcal, 1e-9)
        val plain = state.rows.first { it.product.id == "1" }
        assertFalse(plain.perPiece)
        assertNull(plain.rank)
        assertEquals(305.0, plain.values!!.kcal)
    }

    @Test
    fun aStoreSwitchedOffHidesItsProductsAndOneSwitchedOnIsAsked() = runTest {
        val screen = screen()
        screen.state.toggle(Store.JUMBO)
        screen.state.type("wraps")
        screen.state.search()
        runCurrent()
        assertEquals(listOf("AH wraps"), screen.server.asked)
        screen.server.answer(Store.AH, ahAnswer)
        runCurrent()
        assertEquals(setOf(Store.AH), screen.state.rows.map { it.product.store }.toSet())

        screen.state.toggle(Store.JUMBO)
        runCurrent()
        assertEquals(listOf("AH wraps", "JUMBO wraps"), screen.server.asked)
        screen.server.answer(Store.JUMBO, jumboAnswer)
        runCurrent()
        assertEquals(6, screen.state.rows.size)
        screen.state.toggle(Store.AH)
        assertEquals(setOf(Store.JUMBO), screen.state.rows.map { it.product.store }.toSet())
        assertEquals(listOf("AH wraps", "JUMBO wraps"), screen.server.asked, "switching off asks nothing")
    }

    @Test
    fun aFourthTickReplacesTheOldestAndTheTableMarksTheBestOfEachLine() = runTest {
        val state = answered().state
        state.tick("AH:1")
        state.tick("AH:2")
        assertTrue(state.canCompare)
        state.tick("JUMBO:4")
        state.tick("JUMBO:6")
        assertEquals(listOf("AH:2", "JUMBO:4", "JUMBO:6"), state.ticked)
        state.tick("JUMBO:4")
        assertEquals(listOf("AH:2", "JUMBO:6"), state.ticked, "a second tap takes the tick away")
        state.tick("JUMBO:4")

        state.openSideBySide()
        assertEquals(CompareSheet.SideBySide, state.sheet)
        val table = sideBySide(state.tickedRows).associateBy { it.line }
        // Protein wraps, Jumbo's plain, low carb.
        assertEquals(setOf(2), table.getValue(TableLine.KCAL).best)
        assertEquals(setOf(0), table.getValue(TableLine.PROTEIN).best)
        assertEquals(setOf(2), table.getValue(TableLine.FIBRE).best)
        assertEquals(emptySet(), table.getValue(TableLine.CARBS).best)
        assertEquals(setOf(1), table.getValue(TableLine.PACK).best)
        // Protein for a euro: 21 * 2.4 / 2.49 = 20.2; 7.9 * 3.72 / 1.09 = 27.0; 14 * 1.6 / 2.29 = 9.8.
        assertEquals(setOf(1), table.getValue(TableLine.PROTEIN_PER_EURO).best)
    }

    @Test
    fun aNewWordEmptiesTheTicksAndTheSheet() = runTest {
        val screen = answered()
        screen.state.tick("AH:1")
        screen.state.open("AH:1")
        screen.state.type("yoghurt")
        screen.state.search()
        assertEquals(emptyList(), screen.state.ticked)
        assertNull(screen.state.sheet)
        assertEquals(emptyList(), screen.state.rows, "the last word's products go")
        runCurrent()
        screen.server.answer(Store.AH, ProductComparison("yoghurt"))
        screen.server.answer(Store.JUMBO, ProductComparison("yoghurt"))
    }

    @Test
    fun saveToMyFoodsSendsTheProductWithItsBarcodeValuesPackAndPiece() = runTest {
        val screen = answered()
        screen.state.open("JUMBO:4")
        val row = screen.state.openRow!!
        assertTrue(screen.state.canSave(row.product))
        screen.state.save(row.product)
        advanceUntilIdle()

        val sent = screen.server.sent.single()
        assertEquals("JUMBO 4 (2)", sent.name, "named as no other food is")
        assertEquals("8718452012345", sent.barcode)
        assertEquals(214.0, sent.label!!.per100.kcal)
        assertEquals(FoodBasis.PER_100_G, sent.label!!.basis)
        assertEquals("jumbo:4", sent.label!!.source, "the product, so that a later comparison knows the food also without a barcode")
        assertEquals(listOf("pack" to 160.0), sent.portions!!.map { it.name to it.grams })
        assertEquals(40.0, sent.gramsPerPiece)
        assertEquals(mapOf("JUMBO:4" to 70L), screen.state.saved)
        assertEquals(listOf("Saved to your foods: JUMBO 4 (2)"), screen.said)

        screen.state.save(row.product)
        advanceUntilIdle()
        assertEquals(1, screen.server.sent.size, "saved once")
    }

    /**
     * Issue 715: a product the server says is one of the account's foods already ([ComparedProduct.ingredientId]) is that food
     * from the start, as one saved here is: it is not saved again, and one without values can still be used as that food.
     */
    @Test
    fun aProductThatIsAFoodAlreadyIsThatFoodAndIsNotSavedAgain() = runTest {
        val screen = screen()
        screen.state.type("wraps")
        screen.state.search()
        runCurrent()
        screen.server.answer(Store.AH, ahAnswer.copy(products = listOf(plain, protein, noValues.copy(ingredientId = 12))))
        screen.server.answer(Store.JUMBO, jumboAnswer.copy(products = listOf(lowCarb.copy(ingredientId = 9), wholegrain, jumboPlain)))
        runCurrent()
        val listed = screen.state.listed.associateBy { it.key }

        assertEquals(9L, screen.state.foodOf(listed.getValue("JUMBO:4")))
        assertNull(screen.state.foodOf(listed.getValue("AH:1")))
        screen.state.save(listed.getValue("JUMBO:4"))
        advanceUntilIdle()
        assertEquals(emptyList(), screen.server.sent, "no second food")
        assertEquals(emptyList(), screen.said)

        val withoutValues = listed.getValue("AH:3")
        assertFalse(screen.state.canSave(withoutValues))
        assertTrue(screen.state.counted(withoutValues), "it is a food of the account, which a recipe can count")
        assertFalse(screen.state.counted(listed.getValue("AH:1").copy(basis = null)))

        // Saved here, the food it became is the one this visit knows.
        screen.state.save(listed.getValue("AH:1"))
        advanceUntilIdle()
        assertEquals(70L, screen.state.foodOf(listed.getValue("AH:1")))
    }

    /** Issue 715: a Jumbo product is saved with its own source (`jumbo:<sku>`), its sku of letters and digits, as AH's is. */
    @Test
    fun aJumboProductKeepsItsSkuAsItsSource() = runTest {
        val input = comparedFood(lowCarb.copy(id = "778049ZK"), emptyList(), Strings.English)!!
        assertEquals(LabelSource(LabelSource.Origin.JUMBO, "778049ZK").toString(), input.label!!.source)
        assertEquals("Jumbo", sourceName(input.label!!.source))
        assertEquals("Values from Jumbo, changed by hand", sourceLine("jumbo:778049ZK;changed", Strings.English))
    }

    @Test
    fun anAhProductKeepsItsSourceAndOneWithoutValuesCannotBeSaved() = runTest {
        val input = comparedFood(protein, emptyList(), Strings.English)!!
        assertEquals(LabelSource(LabelSource.Origin.AH, "2").toString(), input.label!!.source)
        assertNull(input.barcode, "AH's search gives none")
        assertNull(comparedFood(noValues, emptyList(), Strings.English))
        val state = answered().state
        assertFalse(state.canSave(noValues))
    }

    @Test
    fun theWordTheSortThePieceTheTicksAndTheSheetAreKeptOverARecreatedActivity() = runTest {
        val screen = answered()
        val state = screen.state
        state.sortBy(CompareSort.FIBRE)
        state.showPerPiece(true)
        state.tick("AH:2")
        state.tick("JUMBO:4")
        state.openSideBySide()
        val saver = CompareState.saver { place -> CompareState(screen.server, this, { Strings.English }, {}, place) }
        val saved = with(saver) { SaverScope { true }.save(state) }!!
        val back = saver.restore(saved)!!
        assertEquals(state.place, back.place)

        back.ask()
        runCurrent()
        screen.server.answer(Store.AH, ahAnswer)
        screen.server.answer(Store.JUMBO, jumboAnswer)
        runCurrent()
        assertTrue(back.perPieceShown)
        assertEquals(2, back.tickedRows.size)
        assertTrue(back.canCompare)
    }

    @Test
    fun notAgainMovesTheProductLastUnrankedAndOutOfTheTicksAndTakenBackItComesBackToItsPlace() = runTest {
        val screen = answered()
        val state = screen.state
        val before = state.rows
        state.tick("AH:2")
        state.tick("JUMBO:4")

        state.judge("JUMBO:4", ProductVerdict.NOT_AGAIN)
        // Shown at once, before the server answers.
        assertEquals(listOf("2", "5", "1", "6", "3", "4"), state.order(), "the low carb, first by best mix, last")
        assertEquals(listOf(1, 2, 3, 4, null, null), state.rows.map { it.rank })
        assertEquals(listOf("AH:2"), state.ticked)
        assertEquals(Bests(kcal = 262.0, proteinG = 21.0, fibreG = 9.5), bests(state.rows), "its values are no best of the list")
        runCurrent()
        assertEquals(listOf("JUMBO 4 NOT_AGAIN"), screen.server.judged)

        state.judge("JUMBO:4", ProductVerdict.NOT_AGAIN)
        runCurrent()
        assertEquals(listOf("JUMBO 4 NOT_AGAIN", "JUMBO 4 null"), screen.server.judged, "pressed again it is taken back")
        assertEquals(before, state.rows, "back in its place, with its rank")
        assertEquals(listOf("AH:2"), state.ticked, "its tick is not given back: it was taken away by a choice that held")
        assertEquals(emptyList(), screen.said)
    }

    @Test
    fun aProductSaidNotAgainOfIsLastAndUnrankedInEverySortAndPerPiece() = runTest {
        val state = answered().state
        state.judge("AH:2", ProductVerdict.NOT_AGAIN)
        for (perPiece in listOf(false, true)) {
            state.showPerPiece(perPiece)
            for (sort in CompareSort.entries) {
                state.sortBy(sort)
                assertEquals("2", state.order().last(), "$sort, per piece $perPiece")
                assertNull(state.rows.last().rank, "$sort, per piece $perPiece")
                assertEquals((1..state.rows.count { it.rank != null }).toList(), state.rows.mapNotNull { it.rank }, "the others ranked from 1")
            }
        }
        state.sortBy(CompareSort.CALORIES)
        // Per piece: low carb, Jumbo's plain; then per 100 g wholegrain and plain; the one without values; the protein wraps.
        assertEquals(listOf("4", "6", "5", "1", "3", "2"), state.order())
        assertTrue(state.rows.last().perPiece, "its values still in the list's measure")
    }

    @Test
    fun goodAndFineAreKeptOnTheProductAndChangedAndAPressOnTheSetOneTakesItBack() = runTest {
        val screen = answered()
        val state = screen.state
        state.judge("AH:1", ProductVerdict.GOOD)
        assertEquals(ProductVerdict.GOOD, state.rows.first { it.product.id == "1" }.product.verdict)
        state.judge("AH:1", ProductVerdict.FINE)
        assertEquals(ProductVerdict.FINE, state.rows.first { it.product.id == "1" }.product.verdict)
        state.judge("AH:1", ProductVerdict.FINE)
        assertNull(state.rows.first { it.product.id == "1" }.product.verdict)
        runCurrent()
        assertEquals(listOf("AH 1 GOOD", "AH 1 FINE", "AH 1 null"), screen.server.judged, "sent one at a time, in the order pressed")
        assertEquals(listOf("4", "2", "5", "1", "6", "3"), state.order(), "Good and Fine keep the order")
    }

    @Test
    fun aVerdictTheServerRefusesIsPutBackWithItsTickAndSaid() = runTest {
        val screen = answered()
        val state = screen.state
        state.judge("JUMBO:4", ProductVerdict.GOOD)
        runCurrent()
        state.tick("JUMBO:4")
        screen.server.refuse = AppError("The server did not answer")

        state.judge("JUMBO:4", ProductVerdict.NOT_AGAIN)
        assertEquals("4", state.order().last())
        assertEquals(emptyList(), state.ticked)
        runCurrent()
        assertEquals(ProductVerdict.GOOD, state.rows.first { it.product.id == "4" }.product.verdict, "the verdict the server has")
        assertEquals("4", state.order().first())
        assertEquals(listOf("JUMBO:4"), state.ticked)
        assertEquals(listOf("Could not save: The server did not answer."), screen.said)
    }

    @Test
    fun theVerdictsComeWithTheAnswersAndAreNotKeptInThePlace() = runTest {
        val screen = screen()
        screen.state.type("wraps")
        screen.state.search()
        runCurrent()
        screen.server.answer(Store.AH, ahAnswer)
        screen.server.answer(Store.JUMBO, jumboAnswer.copy(products = listOf(lowCarb.copy(verdict = ProductVerdict.NOT_AGAIN), wholegrain, jumboPlain)))
        runCurrent()
        assertEquals("4", screen.state.order().last(), "the server's verdict, given on another device")
        assertEquals(CompareState.Place(typed = "wraps", word = "wraps"), screen.state.place)
    }
}
