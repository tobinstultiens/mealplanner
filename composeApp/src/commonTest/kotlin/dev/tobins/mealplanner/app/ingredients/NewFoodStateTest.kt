package dev.tobins.mealplanner.app.ingredients

import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.FoundProduct
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.PackSize
import dev.tobins.mealplanner.api.ProductLookup
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.AppError
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the new-food form counts, looks up and sends, without drawing it and without asking a real source. */
@OptIn(ExperimentalCoroutinesApi::class)
class NewFoodStateTest {
    private val bar = FoundProduct(
        source = "ah:41", name = "Protein bar",
        basis = FoodBasis.PER_100_G,
        per100 = Nutrition(kcal = 360.0, proteinG = 36.0, fatG = 12.0, saturatedFatG = 5.0, carbsG = 31.0, sugarG = 4.2, fibreG = null, sodiumMg = 100.0),
        unread = listOf("fibreG"),
        pack = PackSize(grams = 55.0),
    )

    /** A server that answers after 100 ms with what it holds and remembers what it was asked. */
    private class FakeServer(var answer: ProductLookup) : NewFoodServer {
        val asked = mutableListOf<String>()
        val sent = mutableListOf<IngredientInput>()
        var failing: Exception? = null

        override suspend fun productByBarcode(barcode: String): ProductLookup {
            asked += barcode
            delay(100)
            failing?.let { throw it }
            return answer
        }

        override suspend fun createIngredient(input: IngredientInput): Ingredient {
            delay(100)
            failing?.let { throw it }
            sent += input
            return Ingredient(70, input.name, null, null, null, null, null, false)
        }
    }

    private class Screen(val state: NewFoodState, val saved: MutableList<Pair<Ingredient, Boolean>>, val said: MutableList<String>)

    private fun TestScope.screen(
        server: FakeServer = FakeServer(ProductLookup(bar)),
        source: FoodSource = FoodSource.TYPED,
        catalogue: List<Ingredient> = emptyList(),
    ): Screen {
        val saved = mutableListOf<Pair<Ingredient, Boolean>>()
        val said = mutableListOf<String>()
        val state = NewFoodState(server, this, { Strings.English }, catalogue, { made, log -> saved += made to log }, { said += it }, NewFoodState.start(source))
        return Screen(state, saved, said)
    }

    /** The form typed as the design shows it: a bar of 55 g with 360 kcal per 100 g. */
    private fun NewFoodState.typeBar() {
        setName("Protein bar, caramel")
        setValue(LabelValue.ENERGY, "360")
        setValue(LabelValue.PROTEIN, "36")
        setValue(LabelValue.CARBS, "31")
        setValue(LabelValue.FAT, "12")
        setValue(LabelValue.FIBRE, "5.5")
        setPortionName("bar")
        setPortionSize("55")
    }

    // --- What one portion counts

    @Test
    fun theNumbersOfOnePortionFollowTheTypedValuesAndItsWeight() = runTest {
        val state = screen().state

        state.typeBar()

        assertEquals(PortionNumbers(kcal = 198, proteinG = 20, carbsG = 17, fatG = 6.6, fibreG = 3.0), state.perPortion)

        state.setPortionSize("100")
        assertEquals(PortionNumbers(kcal = 360, proteinG = 36, carbsG = 31, fatG = 12.0, fibreG = 5.5), state.perPortion)

        state.setValue(LabelValue.ENERGY, "400,5")
        assertEquals(401, state.perPortion.kcal)
    }

    @Test
    fun anEmptyValueIsUnknownInThePortionAndInWhatIsSaved() = runTest {
        val server = FakeServer(ProductLookup(bar))
        val screen = screen(server)
        screen.state.setName("Bar")
        screen.state.setValue(LabelValue.ENERGY, "360")
        screen.state.setPortionName("bar")
        screen.state.setPortionSize("55")

        assertEquals(PortionNumbers(kcal = 198, proteinG = null, carbsG = null, fatG = null, fibreG = null), screen.state.perPortion)

        screen.state.save(logPortion = false)
        advanceUntilIdle()

        val label = server.sent.single().label!!
        assertEquals(Nutrition(kcal = 360.0, proteinG = null, fatG = null, saturatedFatG = null, carbsG = null, sugarG = null, fibreG = null, sodiumMg = null), label.per100)
    }

    @Test
    fun aZeroTypedIsZeroAndAnEmptyFieldIsNot() = runTest {
        val state = screen().state
        state.typeBar()
        state.setValue(LabelValue.SUGARS, "0")

        assertEquals(0.0, state.draft.label()!!.per100.sugarG)
        assertNull(state.draft.label()!!.per100.saturatedFatG)
    }

    @Test
    fun withoutAWeightThePortionCountsNothing() = runTest {
        val state = screen().state
        state.typeBar()

        state.setPortionSize("")

        assertEquals(PortionNumbers(null, null, null, null, null), state.perPortion)
    }

    // --- What may be saved

    @Test
    fun withoutKcalSavingIsRefused() = runTest {
        val screen = screen()
        screen.state.typeBar()
        screen.state.setValue(LabelValue.ENERGY, "")

        assertFalse(screen.state.canSave)
        assertFalse(screen.state.canSaveAndLog)
        assertEquals(NumberProblem.NEEDED, screen.state.valueProblem(LabelValue.ENERGY))

        screen.state.save(logPortion = false)
        advanceUntilIdle()

        assertEquals(emptyList(), screen.saved)
    }

    @Test
    fun withoutANameSavingIsRefused() = runTest {
        val state = screen().state
        state.typeBar()
        state.setName(" ")

        assertFalse(state.canSave)
    }

    @Test
    fun aNameAnotherFoodHasIsRefusedWithoutRegardToCase() = runTest {
        val state = screen(catalogue = listOf(Ingredient(3, "Protein bar, Caramel", null, null, null, null, null, false))).state
        state.typeBar()

        assertTrue(state.nameTaken)
        assertFalse(state.canSave)
    }

    @Test
    fun aValueThatIsNoNumberRefusesSaving() = runTest {
        val state = screen().state
        state.typeBar()
        state.setValue(LabelValue.FAT, "twelve")

        assertEquals(NumberProblem.NOT_A_NUMBER, state.valueProblem(LabelValue.FAT))
        assertFalse(state.canSave)
    }

    @Test
    fun aPortionLeftEmptyIsNoPortionSoItIsSavedOnlyAndNotLogged() = runTest {
        val server = FakeServer(ProductLookup(bar))
        val screen = screen(server)
        screen.state.typeBar()
        screen.state.setPortionName("")
        screen.state.setPortionSize("")

        assertTrue(screen.state.canSave)
        assertFalse(screen.state.canSaveAndLog)

        screen.state.save(logPortion = false)
        advanceUntilIdle()

        assertEquals(emptyList(), server.sent.single().portions)
    }

    @Test
    fun aPortionWithAWeightButNoNameOrTheOtherWayRefusesSaving() = runTest {
        val state = screen().state
        state.typeBar()

        state.setPortionName("")
        assertEquals(PortionNameProblem.NEEDED, state.portionNameProblem)
        assertFalse(state.canSave)

        state.setPortionName("bar")
        state.setPortionSize("")
        assertEquals(NumberProblem.NEEDED, state.portionSizeProblem)
        assertFalse(state.canSave)
    }

    @Test
    fun savedAsTypedTheFoodHasItsValuesAndOnePortion() = runTest {
        val server = FakeServer(ProductLookup(bar))
        val screen = screen(server)
        screen.state.typeBar()

        screen.state.save(logPortion = true)
        assertTrue(screen.state.saving)
        advanceUntilIdle()

        val sent = server.sent.single()
        assertEquals("Protein bar, caramel", sent.name)
        assertEquals(360.0, sent.label?.per100?.kcal)
        assertEquals(5.5, sent.label?.per100?.fibreG)
        assertEquals(FoodBasis.PER_100_G, sent.label?.basis)
        assertEquals(listOf("bar" to 55.0), sent.portions!!.map { it.name to it.grams })
        assertEquals(listOf(true), screen.saved.map { it.second })
    }

    @Test
    fun savedOnlyIsNotLoggedAndASecondTapWhileSavingSendsNothingMore() = runTest {
        val server = FakeServer(ProductLookup(bar))
        val screen = screen(server)
        screen.state.typeBar()

        screen.state.save(logPortion = false)
        screen.state.save(logPortion = false)
        advanceUntilIdle()

        assertEquals(1, server.sent.size)
        assertEquals(listOf(false), screen.saved.map { it.second })
    }

    @Test
    fun aFailedSaveIsSaidAndCanBeTriedAgain() = runTest {
        val server = FakeServer(ProductLookup(bar)).apply { failing = AppError("Could not reach the server.") }
        val screen = screen(server)
        screen.state.typeBar()

        screen.state.save(logPortion = true)
        advanceUntilIdle()

        assertEquals(emptyList(), screen.saved)
        assertEquals(1, screen.said.size)
        assertFalse(screen.state.saving)
        assertTrue(screen.state.canSave)
    }

    // --- The barcode

    @Test
    fun aBarcodeLookupFillsTheForm() = runTest {
        val server = FakeServer(ProductLookup(bar))
        val screen = screen(server, FoodSource.BARCODE)

        screen.state.lookUp("8 712345 678906")
        assertEquals(BarcodeLookup.Busy, screen.state.lookup)
        advanceUntilIdle()

        assertEquals(listOf("8712345678906"), server.asked)
        val draft = screen.state.draft
        assertEquals("Protein bar", draft.name)
        assertEquals("360", draft.value(LabelValue.ENERGY))
        assertEquals("36", draft.value(LabelValue.PROTEIN))
        assertEquals("", draft.value(LabelValue.FIBRE))
        assertEquals("pack", screen.state.portion.name)
        assertEquals(55.0, screen.state.portion.sizeValue)
        assertEquals("AH", screen.state.foundAt)
        assertFalse(screen.state.offersLabel)
        assertEquals(PortionNumbers(kcal = 198, proteinG = 20, carbsG = 17, fatG = 6.6, fibreG = null), screen.state.perPortion)
    }

    @Test
    fun whatTheSourceCouldNotReadIsMarkedToCheckUntilItIsTypedOver() = runTest {
        val screen = screen(source = FoodSource.BARCODE)
        screen.state.lookUp("8712345678906")
        advanceUntilIdle()

        assertEquals(setOf(LabelValue.FIBRE), screen.state.toCheck)

        screen.state.setValue(LabelValue.FIBRE, "5.5")

        assertEquals(emptySet(), screen.state.toCheck)
    }

    @Test
    fun aBarcodeNeitherSourceKnowsOffersTheLabelAndLeadsOnToIt() = runTest {
        val server = FakeServer(ProductLookup(product = null))
        val screen = screen(server, FoodSource.BARCODE)

        screen.state.lookUp("8712345678906")
        advanceUntilIdle()

        assertTrue(screen.state.offersLabel)
        assertNull(screen.state.foundAt)
        assertEquals("", screen.state.draft.name)

        screen.state.toLabel()

        assertEquals(FoodSource.TYPED, screen.state.source)
    }

    @Test
    fun aProductWithoutAnyValueOffersTheLabelToo() = runTest {
        val screen = screen(FakeServer(ProductLookup(FoundProduct(source = "ah:9", name = "Bundle"))), FoodSource.BARCODE)

        screen.state.lookUp("8712345678906")
        advanceUntilIdle()

        assertTrue(screen.state.offersLabel)
        assertEquals("Bundle", screen.state.draft.name)
        assertEquals(emptySet(), screen.state.toCheck)
    }

    @Test
    fun aTextThatIsNoBarcodeAsksNothing() = runTest {
        val server = FakeServer(ProductLookup(bar))
        val screen = screen(server, FoodSource.BARCODE)

        screen.state.lookUp("12345")

        assertEquals(BarcodeLookup.NotABarcode, screen.state.lookup)
        assertEquals(emptyList(), server.asked)
    }

    @Test
    fun aLookupThatFailsIsShownAndCanBeAskedAgain() = runTest {
        val server = FakeServer(ProductLookup(bar)).apply { failing = AppError("Could not reach the server.") }
        val screen = screen(server, FoodSource.BARCODE)

        screen.state.lookUp("8712345678906")
        advanceUntilIdle()
        assertTrue(screen.state.lookup is BarcodeLookup.Failed)

        server.failing = null
        screen.state.lookUp()
        advanceUntilIdle()
        assertTrue(screen.state.lookup is BarcodeLookup.Answered)
    }

    @Test
    fun aSecondLookupWhileOneRunsIsIgnored() = runTest {
        val server = FakeServer(ProductLookup(bar))
        val screen = screen(server, FoodSource.BARCODE)

        screen.state.lookUp("8712345678906")
        runCurrent()
        screen.state.lookUp("8712345678999")
        advanceUntilIdle()

        assertEquals(listOf("8712345678906"), server.asked)
    }

    @Test
    fun aLookupKeepsThePortionThatWasTypedAndAnotherBarcodeTakesTheValuesAway() = runTest {
        val screen = screen(source = FoodSource.BARCODE)
        screen.state.setPortionName("half")
        screen.state.setPortionSize("27,5")

        screen.state.lookUp("8712345678906")
        advanceUntilIdle()
        assertEquals(1, screen.state.draft.portions.size)
        assertEquals("half", screen.state.portion.name)

        screen.state.forgetBarcode()
        assertEquals(BarcodeLookup.Idle, screen.state.lookup)
        assertEquals("", screen.state.draft.value(LabelValue.ENERGY))
        assertEquals("half", screen.state.portion.name)
    }

    @Test
    fun valuesWithoutABasisWaitForTheChoiceOfOne() = runTest {
        val screen = screen(FakeServer(ProductLookup(bar.copy(basis = null))), FoodSource.BARCODE)
        screen.state.lookUp("8712345678906")
        advanceUntilIdle()

        assertTrue(screen.state.draft.basisNeeded)
        assertFalse(screen.state.canSave)

        screen.state.chooseBasis(ml = true)

        assertTrue(screen.state.canSave)
        assertEquals("ml", screen.state.unit)
    }

    // --- What a re-created activity keeps

    @Test
    fun thePlaceKeepsTheSourceTheBarcodeItsAnswerAndTheForm() = runTest {
        val screen = screen(source = FoodSource.BARCODE)
        screen.state.lookUp("8712345678906")
        advanceUntilIdle()
        screen.state.setName("Mine")

        val json = Json
        val place = json.decodeFromString(NewFoodState.Place.serializer(), json.encodeToString(NewFoodState.Place.serializer(), screen.state.place))
        val again = NewFoodState(FakeServer(ProductLookup(bar)), this, { Strings.English }, emptyList(), { _, _ -> }, {}, place)

        assertEquals(screen.state.place, again.place)
        assertEquals("Mine", again.draft.name)
        assertEquals(setOf(LabelValue.FIBRE), again.toCheck)
        assertEquals("AH", again.foundAt)
        assertTrue(again.edited)
    }

    @Test
    fun aFormNothingWasTypedInIsNotEdited() = runTest {
        assertFalse(screen().state.edited)
    }

    @Test
    fun aSourceThatReadsWithDoubtMarksValuesToCheck() = runTest {
        val state = screen().state

        state.check(setOf(LabelValue.SUGARS))

        assertEquals(setOf(LabelValue.SUGARS), state.toCheck)
    }

    // --- Another barcode takes away what the lookup filled

    private val other = FoundProduct(
        source = "off:5", name = "Crisps", basis = FoodBasis.PER_100_G,
        per100 = Nutrition(kcal = 520.0, proteinG = 6.0, fatG = 30.0, saturatedFatG = 3.0, carbsG = 50.0, sugarG = 1.0, fibreG = 4.0, sodiumMg = 400.0),
        pack = PackSize(grams = 40.0),
    )

    @Test
    fun aBarcodeNobodyKnowsAfterAFoundOneLeavesNothingOfTheFirst() = runTest {
        val server = FakeServer(ProductLookup(bar))
        val screen = screen(server, FoodSource.BARCODE)
        screen.state.lookUp("8712345678906")
        advanceUntilIdle()

        screen.state.forgetBarcode()
        server.answer = ProductLookup(product = null)
        screen.state.lookUp("8712345000009")
        advanceUntilIdle()
        screen.state.toLabel()

        val draft = screen.state.draft
        assertEquals("", draft.name)
        LabelValue.entries.forEach { assertEquals("", draft.value(it), "$it") }
        assertEquals(emptyList(), draft.portions)
        assertNull(draft.label())
        assertNull(draft.source)
        assertFalse(draft.basisNeeded)
        assertEquals(emptySet(), screen.state.toCheck)
    }

    @Test
    fun anotherFoundBarcodeReplacesTheFirstAndKeepsNoValueOfIt() = runTest {
        val server = FakeServer(ProductLookup(bar))
        val screen = screen(server, FoodSource.BARCODE)
        screen.state.lookUp("8712345678906")
        advanceUntilIdle()

        server.answer = ProductLookup(other.copy(source = "off:5", per100 = other.per100.copy(fibreG = null, saturatedFatG = null, sodiumMg = null)))
        screen.state.lookUp("5000000000001")
        advanceUntilIdle()

        val label = screen.state.draft.label()!!
        assertEquals("Crisps", screen.state.draft.name)
        assertEquals(Nutrition(520.0, 6.0, 30.0, null, 50.0, 1.0, null, null), label.per100)
        assertEquals("off:5", label.source)
        assertEquals(1, screen.state.draft.portions.size)
        assertEquals(40.0, screen.state.portion.sizeValue)
        assertEquals(emptySet(), screen.state.toCheck)
    }

    @Test
    fun whatWasTypedOverAfterALookupStaysWhenAnotherBarcodeIsAsked() = runTest {
        val server = FakeServer(ProductLookup(bar))
        val screen = screen(server, FoodSource.BARCODE)
        screen.state.lookUp("8712345678906")
        advanceUntilIdle()
        screen.state.setValue(LabelValue.FIBRE, "5.5")
        screen.state.setName("My bar")

        screen.state.forgetBarcode()

        val draft = screen.state.draft
        assertEquals("My bar", draft.name)
        assertEquals("5.5", draft.value(LabelValue.FIBRE))
        assertEquals("", draft.value(LabelValue.ENERGY))
        assertEquals("", draft.value(LabelValue.PROTEIN))
        assertNull(draft.label()!!.per100.saturatedFatG)
        assertNull(draft.label()!!.per100.sodiumMg)
        assertNull(draft.source)
        assertEquals(emptyList(), draft.portions)
    }

    @Test
    fun valuesTypedBeforeALookupComeBackWhenItIsForgotten() = runTest {
        val screen = screen(source = FoodSource.BARCODE)
        screen.state.setValue(LabelValue.CARBS, "10")
        screen.state.lookUp("8712345678906")
        advanceUntilIdle()
        assertEquals("31", screen.state.draft.value(LabelValue.CARBS))

        screen.state.forgetBarcode()

        assertEquals("10", screen.state.draft.value(LabelValue.CARBS))
    }
}
