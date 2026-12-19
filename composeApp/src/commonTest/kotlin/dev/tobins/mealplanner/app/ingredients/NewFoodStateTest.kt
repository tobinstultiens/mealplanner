package dev.tobins.mealplanner.app.ingredients

import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.FoundProduct
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.LabelNutrition
import dev.tobins.mealplanner.api.Portion
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.PackSize
import dev.tobins.mealplanner.api.ProductLookup
import dev.tobins.mealplanner.api.ScannedFood
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.nutrition.LabelNutrient
import dev.tobins.mealplanner.nutrition.LabelReading
import dev.tobins.mealplanner.nutrition.ReadAmount
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.advanceTimeBy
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
        val changed = mutableListOf<Pair<Long, IngredientInput>>()
        var failing: Exception? = null

        /** The account's foods by barcode, as a scan of one finds them; [owners] is what the form asked about. */
        val own = mutableMapOf<String, ScannedFood>()
        val owners = mutableListOf<String>()
        var ownFailing: Exception? = null

        override suspend fun ownFood(barcode: String): ScannedFood {
            owners += barcode
            delay(100)
            ownFailing?.let { throw it }
            return own[barcode] ?: ScannedFood()
        }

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
            // The server moves a barcode to the food it is saved with.
            input.barcode?.let { own[it] = ScannedFood(Ingredient(70, input.name, null, null, null, null, null, false)) }
            return Ingredient(70, input.name, null, null, null, null, null, false)
        }

        override suspend fun updateIngredient(id: Long, input: IngredientInput): Ingredient {
            delay(100)
            failing?.let { throw it }
            changed += id to input
            return Ingredient(id, input.name, null, null, null, null, null, false, label = input.label, portions = input.portions.orEmpty())
        }
    }

    private class Screen(
        val state: NewFoodState,
        val saved: MutableList<Pair<Ingredient, Boolean>>,
        val said: MutableList<String>,
        val opened: MutableList<Ingredient> = mutableListOf(),
    )

    private fun TestScope.screen(
        server: FakeServer = FakeServer(ProductLookup(bar)),
        source: FoodSource = FoodSource.TYPED,
        catalogue: List<Ingredient> = emptyList(),
    ): Screen {
        val saved = mutableListOf<Pair<Ingredient, Boolean>>()
        val said = mutableListOf<String>()
        val opened = mutableListOf<Ingredient>()
        val state = NewFoodState(server, this, { Strings.English }, catalogue, { made, log -> saved += made to log }, { said += it }, NewFoodState.start(source), { opened += it })
        return Screen(state, saved, said, opened)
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

    // --- What counts as unsaved (issue 617)

    /** The form as Log food opens it after a scan nobody knows the barcode of: [NewFoodState.startWith] looks it up. */
    private fun TestScope.openedFromTheScanner(barcode: String, answer: ProductLookup = ProductLookup()): NewFoodState =
        openedFromTheScannerWith(FakeServer(answer), barcode)

    /** As [openedFromTheScanner], with [server] answering, to see what it is sent. */
    private fun TestScope.openedFromTheScannerWith(server: FakeServer, barcode: String): NewFoodState =
        screen(server, FoodSource.TYPED).state.also { it.startWith(barcode); advanceUntilIdle() }

    @Test
    fun onlyATypedBarcodeIsUnsavedButDoesNotSayWhatIsMissing() = runTest {
        val state = screen(source = FoodSource.BARCODE).state
        assertFalse(state.unsaved)

        state.typeBarcode("87128")

        assertTrue(state.unsaved)
        assertFalse(state.edited, "the form does not scold the empty name for a barcode alone")
    }

    @Test
    fun aFormOpenedFromTheScannerWithABarcodeNobodyKnowsIsNotUnsavedUntilAnotherIsTypedAndKeepsThatOverARecreatedActivity() = runTest {
        val state = openedFromTheScanner("8712800035626")
        assertFalse(state.unsaved)
        assertEquals("8712800035626", state.barcode)

        fun recreated(of: NewFoodState) = NewFoodState(FakeServer(ProductLookup()), this, { Strings.English }, emptyList(), { _, _ -> }, {}, of.place)
        val again = recreated(state)
        assertFalse(again.unsaved)
        again.typeBarcode("1")
        assertTrue(recreated(again).unsaved)
        again.typeBarcode("8712800035626")
        assertFalse(recreated(again).unsaved, "the barcode typed back to the one it opened with is no change")
    }

    @Test
    fun aBarcodeScannedOrLookedUpInsideTheFormAfterwardsIsAChange() = runTest {
        val state = openedFromTheScanner("8712800035626")

        state.lookUp("8712800035633")
        advanceUntilIdle()

        assertTrue(state.unsaved)
    }

    @Test
    fun anUntouchedFormHasNothingToDiscardAndATypedChangeIsUnsaved() = runTest {
        val state = screen(source = FoodSource.TYPED).state
        assertFalse(state.unsaved)

        state.setName("Bar")

        assertTrue(state.unsaved)
    }

    @Test
    fun aFormFilledByAFoundBarcodeAndNotTouchedHasNothingToDiscardEvenWhenTheBarcodeWasTypedOrScannedForIt() = runTest {
        val opened = openedFromTheScanner("8712800035626", ProductLookup(bar))
        assertTrue(opened.edited, "the filled form still differs from the empty one, which the form's hints use")
        assertFalse(opened.unsaved)

        val looked = screen(FakeServer(ProductLookup(bar)), FoodSource.BARCODE).state
        looked.lookUp("8712800035633")
        advanceUntilIdle()
        assertFalse(looked.unsaved)
    }

    @Test
    fun aChangeAfterTheLookupMakesAFilledFormUnsavedAndSoDoesAnotherBarcode() = runTest {
        val named = openedFromTheScanner("8712800035626", ProductLookup(bar))
        named.setName("Another bar")
        assertTrue(named.unsaved)

        val retyped = openedFromTheScanner("8712800035626", ProductLookup(bar))
        retyped.typeBarcode("8712800035633")
        assertTrue(retyped.unsaved)
    }

    @Test
    fun aBarcodeTypedAndClearedAgainIsNotUnsavedAndOneOnAFoodBeingEditedIsNotLookedAt() = runTest {
        val state = screen(source = FoodSource.BARCODE).state
        state.typeBarcode("87128")
        state.typeBarcode("")
        assertFalse(state.unsaved)

        val editing = editing().state
        editing.typeBarcode("87128")
        assertFalse(editing.unsaved)
    }

    // --- The barcode a food is saved with (issue 523)

    @Test
    fun aNewFoodIsSavedWithTheBarcodeItWasLookedUpBySoThatTheNextScanFindsIt() = runTest {
        val server = FakeServer(ProductLookup(bar))
        val screen = screen(server, FoodSource.BARCODE)

        screen.state.lookUp("8712800035626")
        advanceUntilIdle()
        screen.state.save(log = false)
        advanceUntilIdle()

        assertEquals("8712800035626", server.sent.single().barcode)
    }

    @Test
    fun aBarcodeTypedAndSavedWithoutALookupGoesWithTheFood() = runTest {
        val server = FakeServer(ProductLookup(bar))
        val screen = screen(server, FoodSource.BARCODE)

        screen.state.typeBar()
        screen.state.typeBarcode("8712 8000 35626")
        assertTrue(screen.state.canSave)
        screen.state.save(log = true)
        advanceUntilIdle()

        assertEquals("8712800035626", server.sent.single().barcode)
        assertEquals(emptyList(), server.asked, "no lookup was run on save")
    }

    @Test
    fun aBarcodeThatIsNoBarcodeIsSaidAndNothingIsSavedYet() = runTest {
        val server = FakeServer(ProductLookup(bar))
        val screen = screen(server, FoodSource.BARCODE)

        screen.state.typeBar()
        screen.state.typeBarcode("87128")
        assertTrue(screen.state.barcodeBad)
        assertFalse(screen.state.canSave)
        screen.state.save(log = false)
        advanceUntilIdle()
        assertEquals(emptyList(), server.sent)

        screen.state.typeBarcode("")
        assertFalse(screen.state.barcodeBad)
        screen.state.save(log = false)
        advanceUntilIdle()
        assertEquals(null, server.sent.single().barcode)
    }

    @Test
    fun aBarcodeThatIsNoBarcodeStillBlocksTheSaveOnAnotherTab() = runTest {
        val server = FakeServer(ProductLookup(bar))
        val screen = screen(server, FoodSource.BARCODE)

        screen.state.typeBar()
        screen.state.typeBarcode("87128")
        screen.state.choose(FoodSource.TYPED)
        assertTrue(screen.state.barcodeBad, "said on the tab in view")
        screen.state.save(log = false)
        advanceUntilIdle()
        assertEquals(emptyList(), server.sent)

        screen.state.typeBarcode("")
        screen.state.save(log = false)
        advanceUntilIdle()
        assertEquals(null, server.sent.single().barcode)
    }

    @Test
    fun aBarcodeAnotherFoodHasIsSentLikeOneLookedUp() = runTest {
        val typed = FakeServer(ProductLookup(bar))
        val a = screen(typed, FoodSource.BARCODE)
        a.state.typeBar()
        a.state.typeBarcode("8712800035626")
        a.state.save(log = false)
        advanceUntilIdle()

        val looked = FakeServer(ProductLookup(bar))
        val b = screen(looked, FoodSource.BARCODE)
        b.state.typeBar()
        b.state.lookUp("8712800035626")
        advanceUntilIdle()
        b.state.save(log = false)
        advanceUntilIdle()

        assertEquals(looked.sent.single().barcode, typed.sent.single().barcode)
    }

    // --- A barcode another food of the account has (issue 621)

    /** The account's oat bar, which a scan of [oatCode] finds: logged twice, the last time as 2 bars. */
    private val oatCode = "8712800035626"
    private val oatBar = ScannedFood(
        Ingredient(9, "Oat bar", null, null, null, null, null, false, portions = listOf(Portion("bar", grams = 40.0))),
        timesLogged = 2, lastAmount = 2.0, lastUnit = "bar",
    )

    /** A form with the bar typed and [oatCode] in the barcode field, on a server where the oat bar has it, pressed [log] or not. */
    private fun TestScope.savingOverTheOatBar(log: Boolean): Pair<FakeServer, Screen> {
        val server = FakeServer(ProductLookup(bar)).apply { own[oatCode] = oatBar }
        val screen = screen(server, FoodSource.BARCODE)
        screen.state.typeBar()
        screen.state.typeBarcode(oatCode)
        screen.state.save(log)
        advanceUntilIdle()
        return server to screen
    }

    @Test
    fun saveWithABarcodeAnotherFoodHasAsksWithThatFoodsNameAndSavesNothingYet() = runTest {
        val (server, screen) = savingOverTheOatBar(log = true)

        assertEquals(listOf(oatCode), server.owners)
        assertEquals("Oat bar", screen.state.barcodeTaken?.name)
        assertEquals(true, screen.state.barcodeTaken?.log)
        assertTrue(screen.state.unsaved, "with the question open the typing is not saved yet")
        assertEquals(emptyList(), server.sent)
        assertEquals(emptyList(), screen.saved)
        assertFalse(screen.state.saving)
        // A second press while the question is open asks nothing more.
        screen.state.save(log = false)
        advanceUntilIdle()
        assertEquals(listOf(oatCode), server.owners)
        assertEquals(true, screen.state.barcodeTaken?.log)
    }

    @Test
    fun moveSavesTheFoodWithTheBarcodeAndGoesOnAsItsSaveWould() = runTest {
        for (log in listOf(false, true)) {
            val (server, screen) = savingOverTheOatBar(log)
            screen.state.moveBarcode()
            advanceUntilIdle()

            assertNull(screen.state.barcodeTaken)
            assertEquals(oatCode, server.sent.single().barcode)
            assertEquals(listOf("Protein bar, caramel" to log), screen.saved.map { it.first.name to it.second })
            assertEquals(70, server.own.getValue(oatCode).food?.id, "a scan now finds the new food")
            assertEquals(emptyList(), screen.opened)
        }
    }

    @Test
    fun openingThatFoodSavesNothingAndHandsItOn() = runTest {
        val (server, screen) = savingOverTheOatBar(log = false)
        screen.state.openTaken()
        advanceUntilIdle()

        assertEquals(listOf(oatBar.food), screen.opened)
        assertNull(screen.state.barcodeTaken)
        assertEquals(emptyList(), server.sent)
        assertEquals(emptyList(), screen.saved)
        assertEquals(9, server.own.getValue(oatCode).food?.id)
    }

    @Test
    fun keepEditingSavesNothingAndLeavesTheFormAsItWas() = runTest {
        val (server, screen) = savingOverTheOatBar(log = true)
        val form = screen.state.draft
        screen.state.keepEditing()
        advanceUntilIdle()

        assertNull(screen.state.barcodeTaken)
        assertEquals(form, screen.state.draft)
        assertEquals(oatCode, screen.state.barcode)
        assertTrue(screen.state.unsaved, "the typing is still there, so back still asks")
        assertEquals(emptyList(), server.sent)
        assertEquals(emptyList(), screen.saved)
        assertEquals(emptyList(), screen.opened)
        assertTrue(screen.state.canSave, "Save can be pressed again, and asks again")
        screen.state.save(log = false)
        advanceUntilIdle()
        assertEquals(false, screen.state.barcodeTaken?.log)
    }

    @Test
    fun aBarcodeNoOtherFoodHasIsSavedWithoutAQuestion() = runTest {
        val server = FakeServer(ProductLookup(bar))
        val screen = screen(server, FoodSource.BARCODE)
        screen.state.typeBar()
        screen.state.typeBarcode(oatCode)
        screen.state.save(log = false)
        advanceUntilIdle()

        assertEquals(listOf(oatCode), server.owners)
        assertNull(screen.state.barcodeTaken)
        assertEquals(oatCode, server.sent.single().barcode)
        assertEquals(1, screen.saved.size)
    }

    @Test
    fun aBarcodeChangedWhileSaveChecksItIsNotSavedWithoutTheQuestion() = runTest {
        val freeCode = "4000000000000"
        val server = FakeServer(ProductLookup(bar)).apply { own[oatCode] = oatBar }
        val screen = screen(server, FoodSource.BARCODE)
        screen.state.typeBar()
        screen.state.typeBarcode(freeCode)
        screen.state.save(log = false)
        // The check is out; a barcode another food has arrives (typed or scanned) before it answers.
        advanceTimeBy(50)
        screen.state.typeBarcode(oatCode)
        advanceUntilIdle()

        assertEquals(listOf(freeCode), server.owners)
        assertEquals(listOf(freeCode), server.sent.map { it.barcode })
        assertEquals("Oat bar", server.own[oatCode]?.food?.name, "the oat bar keeps its barcode")
    }

    @Test
    fun aFoodWithoutABarcodeAsksNothing() = runTest {
        val server = FakeServer(ProductLookup(bar))
        val screen = screen(server)
        screen.state.typeBar()
        screen.state.save(log = false)
        advanceUntilIdle()

        assertEquals(emptyList(), server.owners)
        assertEquals(1, server.sent.size)
    }

    @Test
    fun whenTheBarcodeCannotBeCheckedNothingIsSavedAndTheFailureIsSaid() = runTest {
        val server = FakeServer(ProductLookup(bar)).apply { ownFailing = AppError("The server is down") }
        val screen = screen(server, FoodSource.BARCODE)
        screen.state.typeBar()
        screen.state.typeBarcode(oatCode)
        screen.state.save(log = false)
        advanceUntilIdle()

        assertEquals(emptyList(), server.sent)
        assertNull(screen.state.barcodeTaken)
        assertFalse(screen.state.saving)
        assertEquals(listOf("Could not save: The server is down."), screen.said)
        server.ownFailing = null
        screen.state.save(log = false)
        advanceUntilIdle()
        assertEquals(1, server.sent.size)
    }

    @Test
    fun theQuestionIsKeptInThePlace() = runTest {
        val (server, screen) = savingOverTheOatBar(log = true)
        val again = NewFoodState(server, this, { Strings.English }, emptyList(), { _, _ -> }, {}, Json.decodeFromString(NewFoodState.Place.serializer(), Json.encodeToString(NewFoodState.Place.serializer(), screen.state.place)))
        assertEquals(screen.state.barcodeTaken, again.barcodeTaken)
    }

    // --- A saved food (issue 501)

    /** The protein bar as the account has it: 360 kcal per 100 g, a bar of 55 g, and a pack of 220 g the form does not show. */
    private val savedBar = Ingredient(
        12, "Protein bar", null, null, null, null, null, false,
        label = LabelNutrition(FoodBasis.PER_100_G, Nutrition(360.0, 36.0, 12.0, null, 31.0, 4.2, 5.5, null), source = "ah:41"),
        portions = listOf(Portion("bar", grams = 55.0), Portion("pack", grams = 220.0)),
    )

    private fun TestScope.editing(server: FakeServer = FakeServer(ProductLookup(bar)), catalogue: List<Ingredient> = listOf(savedBar)): Screen {
        val saved = mutableListOf<Pair<Ingredient, Boolean>>()
        val said = mutableListOf<String>()
        val state = NewFoodState(server, this, { Strings.English }, catalogue, { made, log -> saved += made to log }, { said += it }, NewFoodState.start(savedBar, Strings.English.locale))
        return Screen(state, saved, said)
    }

    @Test
    fun aSavedFoodOpensFilledInWithItsNameValuesAndPortion() = runTest {
        val state = editing().state

        assertEquals(savedBar, state.editing)
        assertEquals("Protein bar", state.draft.name)
        assertEquals("360", state.draft.value(LabelValue.ENERGY))
        assertEquals("36", state.draft.value(LabelValue.PROTEIN))
        assertEquals("bar", state.portion.name)
        assertEquals("55", state.portion.size)
        assertEquals(PortionNumbers(kcal = 198, proteinG = 20, carbsG = 17, fatG = 6.6, fibreG = 3.0), state.perPortion)
        assertFalse(state.edited)
        assertTrue(state.canSave, "its own name is not taken by itself")
    }

    @Test
    fun aChangedValueIsSavedToTheSameFoodAndTheOtherPortionsStay() = runTest {
        val server = FakeServer(ProductLookup(bar))
        val screen = editing(server)

        screen.state.setValue(LabelValue.ENERGY, "380")
        assertTrue(screen.state.edited)
        screen.state.save(log = false)
        advanceUntilIdle()

        val (id, input) = server.changed.single()
        assertEquals(12, id)
        assertEquals(emptyList(), server.sent, "nothing is made new")
        assertEquals(380.0, input.label?.per100?.kcal)
        assertEquals(36.0, input.label?.per100?.proteinG)
        assertEquals("ah:41;changed", input.label?.source)
        assertEquals(listOf(Portion("bar", grams = 55.0), Portion("pack", grams = 220.0)), input.portions, "the pack the form does not show is kept")
        assertEquals(listOf(12L to false), screen.saved.map { it.first.id to it.second })
    }

    @Test
    fun theShownPortionIsChangedWithoutLosingTheOthers() = runTest {
        val server = FakeServer(ProductLookup(bar))
        val screen = editing(server)

        screen.state.setPortionSize("60")
        screen.state.setPortionName("stick")
        screen.state.save(log = false)
        advanceUntilIdle()

        assertEquals(listOf(Portion("stick", grams = 60.0), Portion("pack", grams = 220.0)), server.changed.single().second.portions)
    }

    @Test
    fun theFirstPortionOfASavedFoodCannotBeEmptiedAwayAndAnotherFoodsNameIsTaken() = runTest {
        val state = editing(catalogue = listOf(savedBar, Ingredient(13, "Skyr", null, null, null, null, null, false))).state

        state.setPortionName("")
        state.setPortionSize("")
        assertFalse(state.canSave)
        assertEquals(PortionNameProblem.NEEDED, state.portionNameProblem)

        state.setPortionName("bar")
        state.setPortionSize("55")
        state.setName("skyr")
        assertTrue(state.nameTaken)
        assertFalse(state.canSave)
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

        screen.state.save(log = false)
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
        assertEquals(NumberProblem.NEEDED, screen.state.valueProblem(LabelValue.ENERGY))

        screen.state.save(log = false)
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
    fun aPortionLeftEmptyIsNoPortionAndTheFoodIsSavedWithoutOne() = runTest {
        val server = FakeServer(ProductLookup(bar))
        val screen = screen(server)
        screen.state.typeBar()
        screen.state.setPortionName("")
        screen.state.setPortionSize("")

        assertTrue(screen.state.canSave)

        screen.state.save(log = false)
        advanceUntilIdle()

        assertEquals(emptyList(), server.sent.single().portions)
    }

    // --- "Save and log" (issue 525)

    @Test
    fun withANameAndKcalOnlySaveAndLogSavesTheFoodToBeLogged() = runTest {
        val server = FakeServer(ProductLookup(bar))
        val screen = screen(server)
        screen.state.setName("Oat bar")
        assertFalse(screen.state.canSave, "a name alone")
        screen.state.setValue(LabelValue.ENERGY, "400")

        assertTrue(screen.state.canSave)
        screen.state.save(log = true)
        advanceUntilIdle()

        val sent = server.sent.single()
        assertEquals("Oat bar", sent.name)
        assertEquals(400.0, sent.label?.per100?.kcal)
        assertEquals(emptyList(), sent.portions)
        assertEquals(listOf(true), screen.saved.map { it.second })
    }

    @Test
    fun aFoodReadFromABarcodeIsSavedToBeLoggedWithItsPack() = runTest {
        val server = FakeServer(ProductLookup(bar))
        val screen = screen(server, FoodSource.BARCODE)
        screen.state.lookUp("8712345678906")
        advanceUntilIdle()

        assertTrue(screen.state.canSave)
        screen.state.save(log = true)
        advanceUntilIdle()

        assertEquals(listOf(55.0), server.sent.single().portions!!.map { it.grams })
        assertEquals(listOf(true), screen.saved.map { it.second })
    }

    @Test
    fun aFoodReadFromAPhotoOfTheLabelIsSavedToBeLoggedWithoutAPortion() = runTest {
        val server = FakeServer(ProductLookup(bar))
        val screen = screen(server, FoodSource.PHOTO)
        screen.state.setName("Oat bar")
        screen.state.photoResult(PhotoResult.Reading)
        screen.state.photoResult(PhotoResult.Read(LabelReading(mapOf(LabelNutrient.ENERGY to ReadAmount(400.0)), perMl = false)))

        assertTrue(screen.state.canSave)
        screen.state.save(log = true)
        advanceUntilIdle()

        assertEquals(400.0, server.sent.single().label?.per100?.kcal)
        assertEquals(listOf(true), screen.saved.map { it.second })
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

        screen.state.save(log = true)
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

        screen.state.save(log = false)
        screen.state.save(log = false)
        advanceUntilIdle()

        assertEquals(1, server.sent.size)
        assertEquals(listOf(false), screen.saved.map { it.second })
    }

    @Test
    fun aFailedSaveIsSaidAndCanBeTriedAgain() = runTest {
        val server = FakeServer(ProductLookup(bar)).apply { failing = AppError("Could not reach the server.") }
        val screen = screen(server)
        screen.state.typeBar()

        screen.state.save(log = true)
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

        screen.state.toLabel(photo = false)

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
        screen.state.toLabel(photo = false)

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

    // --- The weight of one piece (issue 755)

    /** Jumbo's mini wraps as the barcode lookup gives them: 8 in 232 g, a piece of 29 g. */
    private val wraps = FoundProduct(
        source = "jumbo:779649ZK", name = "Jumbo Mini Tortilla Volkoren 8 Stuks", basis = FoodBasis.PER_100_G,
        per100 = Nutrition(kcal = 282.0, proteinG = 9.2, fatG = 5.4, saturatedFatG = 1.2, carbsG = 46.0, sugarG = 1.5, fibreG = 6.2, sodiumMg = 204.0),
        pack = PackSize(grams = 232.0), pieces = 8, piece = PackSize(grams = 29.0),
    )

    @Test
    fun aScannedPackOfPiecesOffersOnePieceNextToThePackAndSavesItsWeight() = runTest {
        val server = FakeServer(ProductLookup(wraps))
        val state = openedFromTheScannerWith(server, "8726900008244")

        assertEquals(listOf("pack" to "232"), state.draft.portions.map { it.name to it.size })
        assertEquals("29", state.piece!!.size)
        state.save(log = true)
        advanceUntilIdle()

        val sent = server.sent.single()
        assertEquals(29.0, sent.gramsPerPiece)
        assertEquals(listOf(Portion("pack", grams = 232.0)), sent.portions)
    }

    @Test
    fun thePieceCanBeChangedOrEmptiedBeforeSaving() = runTest {
        val server = FakeServer(ProductLookup(wraps))
        val state = openedFromTheScannerWith(server, "8726900008244")

        state.setPieceSize("abc")
        assertEquals(NumberProblem.NOT_A_NUMBER, state.pieceSizeProblem)
        assertFalse(state.canSave)
        state.setPieceSize("30")
        state.save(log = false)
        advanceUntilIdle()
        assertEquals(30.0, server.sent.last().gramsPerPiece)

        val again = FakeServer(ProductLookup(wraps))
        val emptied = openedFromTheScannerWith(again, "8726900008244")
        emptied.setPieceSize("")
        assertNull(emptied.pieceSizeProblem)
        emptied.save(log = false)
        advanceUntilIdle()
        assertNull(again.sent.single().gramsPerPiece)
    }

    @Test
    fun aPackWithoutPiecesIsFilledAsBeforeAndAnotherBarcodeTakesThePieceAway() = runTest {
        val server = FakeServer(ProductLookup(wraps))
        val screen = screen(server, FoodSource.BARCODE)
        screen.state.lookUp("8726900008244")
        advanceUntilIdle()

        server.answer = ProductLookup(bar)
        screen.state.lookUp("8712345678906")
        advanceUntilIdle()

        assertNull(screen.state.piece)
        screen.state.save(log = false)
        advanceUntilIdle()
        assertNull(server.sent.single().gramsPerPiece)
    }

    /** Another pack of pieces: 6 in 240 g, a piece of 40 g. */
    private val rolls = wraps.copy(source = "jumbo:1", name = "Jumbo Rolls 6 Stuks", pack = PackSize(grams = 240.0), pieces = 6, piece = PackSize(grams = 40.0))

    @Test
    fun aPieceRemovedIsOfferedAgainByTheNextProductWithPieces() = runTest {
        val server = FakeServer(ProductLookup(wraps))
        val screen = screen(server, FoodSource.BARCODE)
        screen.state.lookUp("8726900008244")
        advanceUntilIdle()

        screen.state.removePiece()
        assertNull(screen.state.piece)
        assertTrue(screen.state.unsaved, "removing the piece is the person's change")
        server.answer = ProductLookup(rolls)
        screen.state.lookUp("8712345678906")
        advanceUntilIdle()

        assertEquals("40", screen.state.piece!!.size)
    }

    @Test
    fun aPieceEmptiedIsOfferedAgainByTheNextProductWithPieces() = runTest {
        val server = FakeServer(ProductLookup(wraps))
        val screen = screen(server, FoodSource.BARCODE)
        screen.state.lookUp("8726900008244")
        advanceUntilIdle()

        screen.state.setPieceSize("")
        assertTrue(screen.state.unsaved, "emptying the piece is the person's change")
        server.answer = ProductLookup(rolls)
        screen.state.lookUp("8712345678906")
        advanceUntilIdle()

        assertEquals("40", screen.state.piece!!.size)
    }

    @Test
    fun aPieceTypedStaysWhenAnotherProductWithPiecesIsLookedUp() = runTest {
        val server = FakeServer(ProductLookup(wraps))
        val screen = screen(server, FoodSource.BARCODE)
        screen.state.lookUp("8726900008244")
        advanceUntilIdle()
        screen.state.setPieceSize("31")

        server.answer = ProductLookup(rolls)
        screen.state.lookUp("8712345678906")
        advanceUntilIdle()

        assertEquals("31", screen.state.piece!!.size)
    }

    @Test
    fun aPieceChangedByHandStaysWhenTheBarcodeIsForgottenAndOverARecreatedActivity() = runTest {
        val screen = screen(FakeServer(ProductLookup(wraps)), FoodSource.BARCODE)
        screen.state.lookUp("8726900008244")
        advanceUntilIdle()
        screen.state.setPieceSize("31")

        val place = Json.decodeFromString(NewFoodState.Place.serializer(), Json.encodeToString(NewFoodState.Place.serializer(), screen.state.place))
        val again = NewFoodState(FakeServer(ProductLookup()), this, { Strings.English }, emptyList(), { _, _ -> }, {}, place)
        assertEquals("31", again.piece!!.size)

        again.forgetBarcode()
        assertEquals("31", again.piece!!.size, "typed, it is the person's")
    }

    // --- A photo of the label (issue 470)

    private fun reading(perMl: Boolean? = false, vararg values: Pair<LabelNutrient, ReadAmount>) = PhotoResult.Read(LabelReading(mapOf(*values), perMl, kilojoules = 1507.0))

    private val dutchTable = arrayOf(
        LabelNutrient.ENERGY to ReadAmount(360.0),
        LabelNutrient.FAT to ReadAmount(12.0),
        LabelNutrient.SATURATED_FAT to ReadAmount(3.5),
        LabelNutrient.CARBS to ReadAmount(31.0),
        LabelNutrient.FIBRE to ReadAmount(5.5, doubt = true),
        LabelNutrient.PROTEIN to ReadAmount(36.0),
        LabelNutrient.SALT to ReadAmount(0.75),
    )

    @Test
    fun aPhotoFillsWhatItReadAndMarksWhatItReadWithDoubt() = runTest {
        val state = screen(source = FoodSource.PHOTO).state

        state.photoResult(PhotoResult.Reading)
        assertEquals(LabelPhoto.Reading, state.labelPhoto)
        state.photoResult(reading(false, *dutchTable))

        assertEquals("360", state.draft.value(LabelValue.ENERGY))
        assertEquals("12", state.draft.value(LabelValue.FAT))
        assertEquals("31", state.draft.value(LabelValue.CARBS))
        assertEquals("5.5", state.draft.value(LabelValue.FIBRE))
        assertEquals("36", state.draft.value(LabelValue.PROTEIN))
        assertEquals(setOf(LabelValue.FIBRE), state.toCheck)
        assertFalse(state.draft.basisNeeded)
        assertEquals("g", state.unit)
        assertTrue(state.edited)
    }

    @Test
    fun aValueThePhotoDidNotReadStaysEmptyAndNeverBecomesZero() = runTest {
        val state = screen(source = FoodSource.PHOTO).state

        state.photoResult(reading(false, LabelNutrient.ENERGY to ReadAmount(360.0), LabelNutrient.FAT to ReadAmount(12.0)))

        assertEquals("", state.draft.value(LabelValue.SUGARS))
        assertEquals("", state.draft.value(LabelValue.PROTEIN))
        val per100 = state.draft.label()!!.per100
        assertNull(per100.sugarG)
        assertNull(per100.proteinG)
        assertNull(per100.fibreG)
        assertNull(per100.carbsG)
        assertEquals(360.0, per100.kcal)
    }

    @Test
    fun saturatedFatAndSaltOfAPhotoAreSavedThoughTheFormDoesNotShowThem() = runTest {
        val screen = screen(source = FoodSource.PHOTO)
        screen.state.photoResult(reading(false, *dutchTable))
        screen.state.setName("Muesli")
        screen.state.save(log = false)
        advanceUntilIdle()

        val saved = (screen.state.draft.label()!!).per100
        assertEquals(3.5, saved.saturatedFatG)
        // salt is kept as sodium: 0,75 g of salt is 300 mg
        assertEquals(300.0, saved.sodiumMg)
    }

    @Test
    fun saturatedFatAndSaltReadWithDoubtAreLeftUnknownAsThePersonCannotCheckThem() = runTest {
        val state = screen(source = FoodSource.PHOTO).state

        state.photoResult(reading(false, LabelNutrient.ENERGY to ReadAmount(360.0), LabelNutrient.SATURATED_FAT to ReadAmount(35.0, doubt = true), LabelNutrient.SALT to ReadAmount(7.5, doubt = true)))

        val per100 = state.draft.label()!!.per100
        assertNull(per100.saturatedFatG)
        assertNull(per100.sodiumMg)
        assertEquals(emptySet(), state.toCheck)
    }

    @Test
    fun aPhotoPer100MlSwitchesTheBasisAndOneThatDoesNotSayAsksForIt() = runTest {
        val drink = screen(source = FoodSource.PHOTO).state
        drink.photoResult(reading(true, LabelNutrient.ENERGY to ReadAmount(40.0)))
        assertEquals("ml", drink.unit)
        assertFalse(drink.draft.basisNeeded)

        val unsure = screen(source = FoodSource.PHOTO).state
        unsure.photoResult(reading(null, LabelNutrient.ENERGY to ReadAmount(40.0)))
        assertTrue(unsure.draft.basisNeeded)
        assertFalse(unsure.canSaveWithName("Oat drink"))
        unsure.chooseBasis(ml = true)
        assertTrue(unsure.canSaveWithName("Oat drink"))
    }

    private fun NewFoodState.canSaveWithName(name: String): Boolean {
        setName(name)
        return canSave
    }

    @Test
    fun aPhotoWithNothingReadLeavesTheFormAsItWasAndSaysSo() = runTest {
        val state = screen(source = FoodSource.PHOTO).state
        state.setValue(LabelValue.PROTEIN, "9")

        state.photoResult(PhotoResult.Reading)
        state.photoResult(PhotoResult.Read(LabelReading()))

        assertEquals(LabelPhoto.Read(LabelReading()), state.labelPhoto)
        assertTrue((state.labelPhoto as LabelPhoto.Read).nothing)
        assertEquals("9", state.draft.value(LabelValue.PROTEIN))
        assertEquals("", state.draft.value(LabelValue.ENERGY))
        assertEquals(emptySet(), state.toCheck)
        assertFalse(state.draft.basisNeeded)
    }

    @Test
    fun aValueTypedOverAMarkedOneIsNoLongerMarked() = runTest {
        val state = screen(source = FoodSource.PHOTO).state
        state.photoResult(reading(false, *dutchTable))

        state.setValue(LabelValue.FIBRE, "5,2")

        assertEquals(emptySet(), state.toCheck)
    }

    @Test
    fun anotherPhotoTakesAwayWhatTheLastOneFilledInAndKeepsWhatWasTyped() = runTest {
        val state = screen(source = FoodSource.PHOTO).state
        state.setValue(LabelValue.SUGARS, "4")
        state.setName("My muesli")
        state.photoResult(PhotoResult.Reading)
        state.photoResult(reading(false, *dutchTable))
        // typed over the photo's number: it stays; the photo's own fat goes with the photo
        state.setValue(LabelValue.CARBS, "33")

        state.photoResult(PhotoResult.Reading)

        assertEquals("", state.draft.value(LabelValue.ENERGY))
        assertEquals("", state.draft.value(LabelValue.FAT))
        assertEquals("", state.draft.value(LabelValue.PROTEIN))
        assertEquals("33", state.draft.value(LabelValue.CARBS))
        assertEquals("4", state.draft.value(LabelValue.SUGARS))
        assertEquals("My muesli", state.draft.name)
        assertNull(state.draft.label()!!.per100.saturatedFatG)
        assertNull(state.draft.label()!!.per100.sodiumMg)
        assertEquals(emptySet(), state.toCheck)

        state.photoResult(reading(true, LabelNutrient.ENERGY to ReadAmount(44.0), LabelNutrient.PROTEIN to ReadAmount(0.7)))

        assertEquals("44", state.draft.value(LabelValue.ENERGY))
        assertEquals("0.7", state.draft.value(LabelValue.PROTEIN))
        assertEquals("", state.draft.value(LabelValue.FAT))
        assertEquals("ml", state.unit)
    }

    @Test
    fun aPhotoAfterAFoundBarcodeForgetsTheBarcodeAndItsValues() = runTest {
        val screen = screen(source = FoodSource.BARCODE)
        screen.state.lookUp("8712345678906")
        advanceUntilIdle()
        assertEquals("Protein bar", screen.state.draft.name)

        screen.state.choose(FoodSource.PHOTO)
        screen.state.photoResult(PhotoResult.Reading)
        screen.state.photoResult(reading(false, LabelNutrient.ENERGY to ReadAmount(100.0)))

        assertEquals(BarcodeLookup.Idle, screen.state.lookup)
        assertEquals("", screen.state.barcode)
        assertEquals("100", screen.state.draft.value(LabelValue.ENERGY))
        assertEquals("", screen.state.draft.value(LabelValue.PROTEIN))
        assertEquals("", screen.state.draft.name)
    }

    @Test
    fun aBarcodeNobodyKnowsLeadsOnToAPhotoWhereOneCanBeTaken() = runTest {
        val screen = screen(FakeServer(ProductLookup(product = null)), FoodSource.BARCODE)
        screen.state.lookUp("8712345678906")
        advanceUntilIdle()

        screen.state.toLabel(photo = true)

        assertEquals(FoodSource.PHOTO, screen.state.source)
    }

    @Test
    fun anUnknownBarcodeLeadsToThePhotoPromptNotToAnEarlierPhotosResult() = runTest {
        val screen = screen(FakeServer(ProductLookup(product = null)), FoodSource.PHOTO)
        screen.state.photoResult(PhotoResult.Reading)
        screen.state.photoResult(PhotoResult.Read(LabelReading()))
        screen.state.choose(FoodSource.BARCODE)
        screen.state.lookUp("8712345000009")
        advanceUntilIdle()

        screen.state.toLabel(photo = true)

        assertEquals(FoodSource.PHOTO, screen.state.source)
        assertEquals(LabelPhoto.Idle, screen.state.labelPhoto)
    }

    @Test
    fun aCameraThatIsRefusedOrFailsEndsTheReadingAndAFailedReadingIsKept() = runTest {
        val state = screen(source = FoodSource.PHOTO).state

        state.photoResult(PhotoResult.Reading)
        state.photoResult(PhotoResult.Refused)
        assertEquals(LabelPhoto.Idle, state.labelPhoto)

        state.photoResult(PhotoResult.Reading)
        state.photoResult(PhotoResult.Failed)
        assertEquals(LabelPhoto.Failed, state.labelPhoto)
        assertFalse(state.edited)
    }

    @Test
    fun thePlaceKeepsThePhotoAndWhatItFilledForARecreatedActivity() = runTest {
        val screen = screen(source = FoodSource.PHOTO)
        screen.state.photoResult(reading(false, *dutchTable))

        val json = Json
        val place = json.decodeFromString(NewFoodState.Place.serializer(), json.encodeToString(NewFoodState.Place.serializer(), screen.state.place))
        val again = NewFoodState(FakeServer(ProductLookup(bar)), this, { Strings.English }, emptyList(), { _, _ -> }, {}, place)

        assertEquals(screen.state.labelPhoto, again.labelPhoto)
        assertEquals(FoodSource.PHOTO, again.source)
        assertEquals("360", again.draft.value(LabelValue.ENERGY))
        assertEquals(setOf(LabelValue.FIBRE), again.toCheck)
        // the photo's values are still taken away by the next photo
        again.photoResult(PhotoResult.Reading)
        assertEquals("", again.draft.value(LabelValue.ENERGY))
    }
}
