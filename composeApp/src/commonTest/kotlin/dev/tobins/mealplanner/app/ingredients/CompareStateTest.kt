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
        // The score: low carb 9.8, protein wraps 6.4, wholegrain 2.1 (fibre not known counts as none), plain 1.9, Jumbo's
        // plain 1.8.
        assertEquals(listOf("4", "2", "5", "1", "6", "3"), state.order())
        state.sortBy(CompareSort.PROTEIN)
        assertEquals(listOf("2", "4", "5", "1", "6", "3"), state.order())
        state.sortBy(CompareSort.CALORIES)
        assertEquals(listOf("4", "2", "5", "1", "6", "3"), state.order())
        state.sortBy(CompareSort.FIBRE)
        assertEquals(listOf("4", "2", "1", "6", "5", "3"), state.order(), "fibre not known after the known")
        state.sortBy(CompareSort.PRICE)
        // Per kg: plain 2.40, Jumbo's plain 2.93, protein 10.38, low carb 14.31; wholegrain has no pack size.
        assertEquals(listOf("1", "6", "2", "4", "5", "3"), state.order(), "without a pack size last, without values after")
        assertEquals(listOf(1, 2, 3, 4, 5, null), state.rows.map { it.rank })
    }

    /** The comparison with [ah] as AH's answer to "wraps" and nothing from Jumbo. */
    private fun TestScope.answeredWith(vararg ah: ComparedProduct): CompareState {
        val screen = screen()
        screen.state.type("wraps")
        screen.state.search()
        runCurrent()
        screen.server.answer(Store.AH, ProductComparison("wraps", ah.toList(), listOf(StoreSearch(Store.AH, "2026-12-17T09:00:00Z"))))
        screen.server.answer(Store.JUMBO, ProductComparison("wraps", emptyList(), listOf(StoreSearch(Store.JUMBO, "2026-12-17T09:00:00Z"))))
        runCurrent()
        return screen.state
    }

    @Test
    fun bestMixIsTheScoreForTheCaloriesAndTheOwnersYoghurtWithFewerCaloriesComesFirst() = runTest {
        // The owner's example (issue 734): Campina's Greek style, 70 kcal and 10 g protein per 100 g, was first by the grams;
        // Dodoni, 47 kcal and 9 g protein, gives more for its calories. Neither label gives fibre.
        val campina = product(Store.AH, "30", 70.0, protein = 10.0, fibre = null)
        val dodoni = product(Store.AH, "31", 47.0, protein = 9.0, fibre = null)
        assertEquals(7.1, campina.shownScore)
        assertEquals(9.6, dodoni.shownScore)
        val state = answeredWith(campina, dodoni)
        assertEquals(listOf("31", "30"), state.order())
        assertEquals(IngredientsMsg.COMPARE_ORDER_MIX, state.orderLine)
    }

    @Test
    fun theScoreCountsEachMarkAsTenPointsWithoutALimitAndFibreNotKnownAsNone() = runTest {
        // 7 g protein and 10 g fibre per 100 kcal: 3.5 + 6.7.
        assertEquals(10.2, product(Store.AH, "32", 100.0, protein = 7.0, fibre = 10.0).shownScore)
        assertEquals(10.2, product(Store.AH, "33", 200.0, protein = 14.0, fibre = 20.0).shownScore, "the same for the calories")
        // Past both marks it goes on: 40 g protein and 30 g fibre per 100 kcal.
        assertEquals(40.0, product(Store.AH, "34", 100.0, protein = 40.0, fibre = 30.0).shownScore)
        assertEquals(
            product(Store.AH, "35", 47.0, protein = 9.0, fibre = 0.0).score,
            product(Store.AH, "36", 47.0, protein = 9.0, fibre = null).score,
            "fibre not on the label counts as none",
        )
    }

    @Test
    fun theScoreIsTheSamePer100GramsPer100MillilitresAndPerPiece() = runTest {
        val perGram = product(Store.AH, "37", 47.0, protein = 9.0, fibre = 1.2, pieces = 4, pieceGrams = 125.0)
        val perMl = perGram.copy(id = "38", basis = FoodBasis.PER_100_ML, pack = PackSize(ml = 500.0), piece = PackSize(ml = 125.0))
        assertEquals(perGram.score, perMl.score)
        // Per piece the row shows 125 g's values, and the order and score stay as per 100 g.
        val other = product(Store.AH, "39", 70.0, protein = 10.0, fibre = null, pieces = 4, pieceGrams = 150.0)
        val state = answeredWith(other, perGram)
        state.showPerPiece(true)
        assertTrue(state.perPieceShown)
        assertEquals(listOf("37", "39"), state.order())
        // 9 g protein and 1.2 g fibre for 47 kcal: 9.6 + 1.7; a piece's values give the same.
        assertEquals(11.3, perGram.shownScore)
        val piece = state.rows.first().values!!
        assertEquals(perGram.score!!, piece.proteinG!! / piece.kcal * 100 / 2 + piece.fibreG!! / piece.kcal * 100 / 1.5, 1e-9)
    }

    @Test
    fun twoScoresTheSameToOneDecimalGoToTheFewerCalories() = runTest {
        // 5.04 and 5.00: both 5.0 as the rows show them, so the one with fewer calories comes first, though listed second.
        val more = product(Store.AH, "40", 100.0, protein = 10.08, fibre = 0.0)
        val fewer = product(Store.AH, "41", 80.0, protein = 8.0, fibre = 0.0)
        assertEquals(more.shownScore, fewer.shownScore)
        assertEquals(listOf("41", "40"), answeredWith(more, fewer).order())
    }

    @Test
    fun aProductWithoutCaloriesComesAfterTheOnesThatCanBeScored() = runTest {
        val zero = product(Store.AH, "42", 0.0, protein = 0.0, fibre = 0.0)
        val low = product(Store.AH, "43", 300.0, protein = 1.0, fibre = 0.0)
        assertNull(zero.score)
        assertNull(noValues.score)
        assertEquals(listOf("43", "42", "3"), answeredWith(noValues, zero, low).order())
    }

    @Test
    fun thePriceIsPerKgForAPackInGramsPerLitreForOneInMillilitresAndForPiecesOfAKnownWeight() = runTest {
        // 496 g for €1.19.
        assertEquals(UnitPrice(1.19 / 496 * 1000, perLitre = false), plain.unitPrice)
        // A litre for €1.89, a drink whose values are per 100 ml.
        val milk = product(Store.AH, "50", 46.0, price = 1.89, packGrams = null).copy(basis = FoodBasis.PER_100_ML, pack = PackSize(ml = 1000.0))
        assertEquals(UnitPrice(1.89, perLitre = true), milk.unitPrice)
        // Four of 40 g and no pack given: 160 g for €2.29.
        val pieces = product(Store.JUMBO, "51", 214.0, price = 2.29, packGrams = null, pieces = 4, pieceGrams = 40.0)
        assertEquals(UnitPrice(2.29 / 160 * 1000, perLitre = false), pieces.unitPrice)
        // The size not known, or no price: the pack's price alone.
        assertNull(wholegrain.unitPrice)
        assertNull(product(Store.AH, "52", 100.0, price = null).unitPrice)
        assertEquals("€14.31 per\u00A0kg", unitPriceText(pieces, Strings.English))
        assertEquals("€1,89 per\u00A0liter", unitPriceText(milk, Strings.Dutch))
    }

    @Test
    fun thePriceOrderIsByThePricePerKgOrLitreAndNotByThePack() = runTest {
        // The small pack is cheaper to buy and dearer per kg: €1.00 for 100 g is €10 a kg, €3.00 for 1 kg is €3.
        val small = product(Store.AH, "53", 100.0, price = 1.0, packGrams = 100.0)
        val big = product(Store.AH, "54", 100.0, price = 3.0, packGrams = 1000.0)
        val state = answeredWith(small, wholegrain.copy(store = Store.AH), big)
        state.sortBy(CompareSort.PRICE)
        assertEquals(listOf("54", "53", "5"), state.order(), "a pack of unknown size last")
        assertEquals(IngredientsMsg.COMPARE_ORDER_PRICE, state.orderLine)
        state.tick("AH:53")
        state.tick("AH:54")
        assertEquals(setOf(1), sideBySide(state.tickedRows).single { it.line == TableLine.PACK }.best, "the lowest per kg is the best")
    }

    @Test
    fun theLineOfThePriceOrderSaysPerLitreWhenEveryPackIsInMillilitresAndPerKgOrLitreForBoth() = runTest {
        fun drink(id: String) = product(Store.AH, id, 40.0, packGrams = null).copy(basis = FoodBasis.PER_100_ML, pack = PackSize(ml = 1000.0))
        val drinks = answeredWith(drink("20"), drink("21"))
        drinks.sortBy(CompareSort.PRICE)
        assertEquals(IngredientsMsg.COMPARE_ORDER_PRICE_LITRE, drinks.orderLine)
        drinks.sortBy(CompareSort.PROTEIN)
        assertEquals(IngredientsMsg.COMPARE_ORDER_PROTEIN, drinks.orderLine)

        val both = answeredWith(drink("22"), plain)
        both.sortBy(CompareSort.PRICE)
        assertEquals(IngredientsMsg.COMPARE_ORDER_PRICE_MIXED, both.orderLine)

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
        // The score: protein wraps 6.4, Jumbo's plain 1.8, low carb 9.8.
        assertEquals(listOf(6.4, 1.8, 9.8), table.getValue(TableLine.SCORE).numbers)
        assertEquals(setOf(2), table.getValue(TableLine.SCORE).best)
    }

    @Test
    fun theTablesScoreRowHasTheScoresToOneDecimalTheHighestMarkedAndAProductWithoutCaloriesNeitherNumberedNorMarked() = runTest {
        val state = answeredWith(plain, protein, noValues)
        state.tick("AH:1")
        state.tick("AH:2")
        state.tick("AH:3")
        val row = sideBySide(state.tickedRows).single { it.line == TableLine.SCORE }
        assertEquals(listOf(1.9, 6.4, null), row.numbers)
        assertEquals(setOf(1), row.best)
    }

    @Test
    fun twoScoresTheSameToOneDecimalAreBothMarkedInTheTable() = runTest {
        val a = product(Store.AH, "7", 100.0, protein = 7.0, fibre = 10.0)
        val b = product(Store.AH, "8", 200.0, protein = 14.0, fibre = 20.0)
        val state = answeredWith(a, b)
        state.tick("AH:7")
        state.tick("AH:8")
        assertEquals(setOf(0, 1), sideBySide(state.tickedRows).single { it.line == TableLine.SCORE }.best)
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

    /** Issue 720: a Jumbo product is saved with its own source (`jumbo:<sku>`), its sku of letters and digits, as AH's is. */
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

    private fun drink(id: String, price: Double? = 1.89, packMl: Double? = 1500.0) =
        product(Store.AH, id, 47.0, protein = 9.0, price = price, packGrams = null)
            .copy(basis = FoodBasis.PER_100_ML, pack = packMl?.let { PackSize(ml = it) })

    @Test
    fun theTablesMeasureIsPer100MlForDrinksPer100GForAMixAndPerPieceInThePieceView() = runTest {
        val drinks = answeredWith(drink("60"), drink("61"))
        drinks.tick("AH:60")
        drinks.tick("AH:61")
        assertEquals(IngredientsMsg.COMPARE_PER_100_ML, tableMeasure(drinks.tickedRows))
        // A mix is per 100 g as the list's label says, wherever the drink is in the table.
        val mix = answeredWith(drink("62"), plain)
        mix.tick("AH:62")
        mix.tick("AH:1")
        assertEquals(IngredientsMsg.COMPARE_PER_100_G, tableMeasure(mix.tickedRows))
        val pieces = answeredWith(protein, lowCarb.copy(store = Store.AH))
        pieces.showPerPiece(true)
        pieces.tick("AH:2")
        pieces.tick("AH:4")
        assertEquals(IngredientsMsg.COMPARE_PER_PIECE, tableMeasure(pieces.tickedRows))
    }

    @Test
    fun proteinForOneEuroIsWorkedOutForAPackInMillilitres() = runTest {
        // 1.5 L at 9 g per 100 ml is 135 g of protein for EUR 1.89.
        assertEquals(135.0 / 1.89, drink("63").proteinPerEuro!!, 1e-9)
        // A drink whose table is per 100 g but whose pack is in litres, and one counted in pieces of 250 ml.
        assertEquals(135.0 / 1.89, drink("64").copy(basis = FoodBasis.PER_100_G).proteinPerEuro!!, 1e-9)
        val pieces = drink("65", packMl = null).copy(pieces = 6, piece = PackSize(ml = 250.0))
        assertEquals(135.0 / 1.89, pieces.proteinPerEuro!!, 1e-9)
        assertNull(drink("66", packMl = null).proteinPerEuro, "no pack size, not known")
        assertNull(drink("67", price = null).proteinPerEuro, "no price, not known")
    }

    @Test
    fun underPriceTheProductsWithoutAPackSizeAreInTheOrderOfTheirPacksPrice() = runTest {
        val sized = product(Store.AH, "70", 100.0, price = 2.0, packGrams = 500.0)
        val dear = product(Store.AH, "71", 100.0, price = 3.0, packGrams = null)
        val cheap = product(Store.AH, "72", 100.0, price = 1.0, packGrams = null)
        val unpriced = product(Store.AH, "73", 100.0, price = null, packGrams = null)
        val state = answeredWith(unpriced, dear, sized, cheap)
        state.sortBy(CompareSort.PRICE)
        assertEquals(listOf("70", "72", "71", "73"), state.order())
    }

    // Issue 776: "entrecote" lists a Runderentrecote and a Kogelbiefstuk with the higher score, as the store's search finds both.
    private val entrecote = product(Store.AH, "10", 190.0, protein = 20.0, fibre = null).copy(name = "Runderentrecote", namesSearch = true)
    private val biefstuk = product(Store.AH, "11", 110.0, protein = 24.0, fibre = null).copy(name = "Kogelbiefstuk", namesSearch = false)

    @Test
    fun theProductsNamedWhatWasSearchedComeFirstRankedAndTheOthersFollowUnderTheirHeadingWithoutARankInEverySort() = runTest {
        val state = answeredWith(biefstuk, entrecote)
        for (sort in CompareSort.entries) {
            state.sortBy(sort)
            assertEquals(listOf("10", "11"), state.order(), "$sort")
            assertEquals(listOf(1, null), state.rows.map { it.rank }, "$sort")
            assertEquals(listOf(false, true), state.rows.map { it.apart }, "$sort: the second is under the heading")
        }
        assertEquals(Bests(kcal = 190.0, proteinG = 20.0, fibreG = null), bests(state.rows), "the best values are the named product's")
    }

    @Test
    fun aProductNamedWithOnlyOneOfTwoWordsIsUnderTheHeadingAndKeepsTheSortsOrderThere() = runTest {
        val both = product(Store.AH, "20", 300.0, protein = 8.0).copy(name = "Tortilla wraps", namesSearch = true)
        val one = product(Store.AH, "21", 250.0, protein = 9.0).copy(name = "Tortilla", namesSearch = false)
        val other = product(Store.AH, "22", 150.0, protein = 20.0).copy(name = "Wraps", namesSearch = false)
        val state = answeredWith(one, other, both)

        assertEquals(listOf("20", "22", "21"), state.order(), "best mix within the part: the score")
        assertEquals(listOf(1, null, null), state.rows.map { it.rank })
        state.sortBy(CompareSort.CALORIES)
        assertEquals(listOf("20", "22", "21"), state.order())
    }

    @Test
    fun aListWithNoNameHoldingTheWordsIsAsItWasWithoutTheHeadingAndAnOlderServerSaysNothing() = runTest {
        val none = answeredWith(biefstuk, biefstuk.copy(id = "12", namesSearch = false)).rows
        assertEquals(listOf(1, 2), none.map { it.rank })
        assertTrue(none.none { it.apart })
        val older = answeredWith(biefstuk.copy(namesSearch = null), entrecote.copy(namesSearch = null)).rows
        assertEquals(listOf("11", "10"), older.map { it.product.id }, "by the score alone")
        assertEquals(listOf(1, 2), older.map { it.rank })
        assertTrue(older.none { it.apart })
    }

    @Test
    fun aNotAgainProductWhoseNameHoldsTheWordIsStillLastAndOneWhoseNameLacksItStaysBeforeIt() = runTest {
        val named = entrecote.copy(verdict = ProductVerdict.NOT_AGAIN)
        val state = answeredWith(named, biefstuk, entrecote.copy(id = "13", namesSearch = true, per100 = entrecote.per100.copy(kcal = 400.0)))
        assertEquals(listOf("13", "11", "10"), state.order())
        assertEquals(listOf(1, null, null), state.rows.map { it.rank })
        assertEquals(listOf(false, true, false), state.rows.map { it.apart })

        val onlyDisliked = answeredWith(named, biefstuk).rows
        assertTrue(onlyDisliked.none { it.apart }, "no listed product that is not disliked holds the word: as it was")
        assertEquals(listOf("11", "10"), onlyDisliked.map { it.product.id })
    }
}
