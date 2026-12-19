package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.DiaryTotals
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.LabelNutrition
import dev.tobins.mealplanner.api.LogUsualInput
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.Portion
import dev.tobins.mealplanner.api.ScannedFood
import dev.tobins.mealplanner.api.UsualLogged
import dev.tobins.mealplanner.app.Strings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The diary's scanner of issue 523 without drawing it and without a camera: what a barcode opens, the sheet, the foods waiting and logging them. */
@OptIn(ExperimentalCoroutinesApi::class)
class ScannerStateTest {
    /** The design's protein bar: 360 kcal and 36.4 g protein in 100 g, a bar of 55 g and a pack of 4 bars. */
    private val bar = Ingredient(
        12, "Protein bar, caramel", null, null, null, null, null, false,
        label = LabelNutrition(FoodBasis.PER_100_G, Nutrition(360.0, 36.4, 12.0, null, 31.0, 4.0, 5.0, null)),
        portions = listOf(Portion("bar", grams = 55.0), Portion("pack", grams = 220.0)),
    )

    /** A pack of wraps of 232 g whose piece weighs 29 g, never logged. */
    private val wraps = Ingredient(
        13, "Wraps", null, 29.0, null, null, null, false,
        label = LabelNutrition(FoodBasis.PER_100_G, Nutrition(300.0, 8.0, 3.0, null, 50.0, 4.0, 7.0, null)),
        portions = listOf(Portion("pack", grams = 232.0)),
    )

    /** A skyr of 60 kcal in 100 g without a portion. */
    private val skyr = Ingredient(
        13, "Skyr", null, null, null, null, null, false,
        label = LabelNutrition(FoodBasis.PER_100_G, Nutrition(60.0, 11.0, 0.2, null, 4.0, 4.0, 0.0, null)),
    )

    /** A protein shake of 90 kcal in 100 g: a bottle of 330 g and a scoop whose weight nobody knows. */
    private val shake = Ingredient(
        14, "Protein shake", null, null, null, null, null, false,
        label = LabelNutrition(FoodBasis.PER_100_G, Nutrition(90.0, 10.0, 3.0, null, 5.0, 2.0, 0.0, null)),
        portions = listOf(Portion("bottle", grams = 330.0), Portion("scoop")),
    )

    private val barCode = "8710000123456"
    private val shakeCode = "8710000777777"
    private val wrapsCode = "8726900008244"
    private val skyrCode = "8710000654321"
    private val newCode = "8710000999999"

    /** A server that answers after 100 ms: the bar logged 6 times, last as 1 bar; the skyr never; any other barcode no food of the account. */
    private class FakeServer(val foods: Map<String, ScannedFood>) : ScannerServer {
        val asked = mutableListOf<String>()
        val logged = mutableListOf<LogUsualInput>()
        var failing: Exception? = null

        override suspend fun scannedFood(barcode: String): ScannedFood {
            asked += barcode
            delay(100)
            failing?.let { throw it }
            return foods[barcode] ?: ScannedFood()
        }

        override suspend fun logFoods(input: LogUsualInput): UsualLogged {
            delay(100)
            failing?.let { throw it }
            logged += input
            return UsualLogged(DiaryDay(input.date, null, emptyList(), emptyList(), DiaryTotals()), input.foods.indices.map { 100L + it })
        }
    }

    private class Screen(val state: ScannerState, val server: FakeServer, val said: MutableList<String>) {
        val new = mutableListOf<String>()
        val logged = mutableListOf<ScannerState.Logged>()
        val handedBack = mutableListOf<List<Pick.OfFood>>()

        fun read(digits: String) = state.read(digits) { new += it }
        fun logSheet() = state.logSheet({ logged += it }, { handedBack += it })
        fun logWaiting() = state.logWaiting({ logged += it }, { handedBack += it })
    }

    private fun TestScope.screen(place: ScannerState.Place = ScannerState.start("2026-12-09", "16:00")): Screen {
        val server = FakeServer(
            mapOf(
                barCode to ScannedFood(bar, timesLogged = 6, lastAmount = 1.0, lastUnit = "bar"),
                skyrCode to ScannedFood(skyr),
                shakeCode to ScannedFood(shake),
                wrapsCode to ScannedFood(wraps),
            ),
        )
        val said = mutableListOf<String>()
        val state = ScannerState(server, this, { Strings.English }, { said += it }, place)
        state.cameraAnswered(true)
        return Screen(state, server, said)
    }

    @Test
    fun aProductOfTheAccountOpensTheSheetWithTheAmountOfLastTimeAndItsUnits() = runTest {
        val screen = screen()

        screen.read(barCode)
        assertTrue(screen.state.looking)
        assertFalse(screen.state.reading, "the camera does not read while a barcode is looked up")
        advanceUntilIdle()

        val sheet = screen.state.sheet!!
        assertEquals(bar, sheet.food)
        assertEquals("1" to "bar", sheet.text to sheet.unit)
        assertTrue(sheet.lastTime)
        assertEquals(6, screen.state.timesLogged)
        assertEquals(198, sheet.kcal)
        assertEquals(listOf("bar", "g", "pack"), sheet.units, "the first portion, grams, then the other portions, as the design orders them")
        assertEquals(barCode, screen.state.lastRead)
        assertFalse(screen.state.reading, "nor while the sheet is open")
        assertEquals(emptyList(), screen.new)
    }

    @Test
    fun aFoodNeverLoggedWithAPackAndAWeightPerPieceOpensTheSheetAtOnePiece() = runTest {
        val screen = screen()

        screen.read(wrapsCode)
        advanceUntilIdle()

        val sheet = screen.state.sheet!!
        assertEquals("1" to "piece", sheet.text to sheet.unit)
        assertFalse(sheet.lastTime)
    }

    @Test
    fun lessAndMoreGoByOneOfAPortionAndByFiveGramsAndNeverToNothing() = runTest {
        val screen = screen()
        screen.read(barCode)
        advanceUntilIdle()
        val sheet = screen.state.sheet!!

        sheet.more()
        assertEquals("2", sheet.text)
        assertEquals(396, sheet.kcal)
        sheet.less()
        sheet.less()
        assertEquals("1", sheet.text, "one bar less than one is nothing, which less does not go to")

        sheet.choose("g")
        assertEquals("55", sheet.text, "grams start at what the amount weighs")
        sheet.more()
        assertEquals("60", sheet.text)
        assertEquals(216, sheet.kcal)
        sheet.less()
        sheet.less()
        assertEquals("50", sheet.text)

        sheet.choose("pack")
        assertEquals("1", sheet.text)
        assertEquals(792, sheet.kcal)
        sheet.more()
        assertEquals("2", sheet.text)
        assertEquals(440.0, sheet.weight)
    }

    @Test
    fun aFoodNeverLoggedOpensInOneOfItsFirstPortionOrTheAmountAFoodStartsIn() = runTest {
        val screen = screen()
        screen.read(skyrCode)
        advanceUntilIdle()

        val sheet = screen.state.sheet!!
        assertFalse(sheet.lastTime)
        assertEquals(0, screen.state.timesLogged)
        assertEquals(listOf("g"), sheet.units)
        assertEquals("g", sheet.unit)
    }

    @Test
    fun logAtLogsTheSheetsFoodAloneAtTheTimeAndDayAndSaysWhatForTheBar() = runTest {
        val screen = screen()
        screen.read(barCode)
        advanceUntilIdle()
        screen.state.sheet!!.more()

        screen.logSheet()
        assertTrue(screen.state.busy)
        advanceUntilIdle()

        assertEquals(listOf(LogUsualInput("2026-12-09", "16:00", null, listOf(MealFoodInput(12, 2.0, "bar")))), screen.server.logged)
        val logged = screen.logged.single()
        assertEquals(listOf("2026-12-09", "Protein bar, caramel", 396), listOf(logged.date, logged.label, logged.kcal))
        assertEquals(listOf(100L), logged.entryIds, "the ids the server made, which Undo removes")
    }

    @Test
    fun addScanNextKeepsTheCameraReadingAndLogAtLogsEveryFoodWaitingAsOneGroup() = runTest {
        val screen = screen()
        screen.read(barCode)
        advanceUntilIdle()

        screen.state.addAndScanNext()
        assertNull(screen.state.sheet)
        assertTrue(screen.state.reading, "the camera reads the next one")
        assertEquals(listOf(ScannerState.Waiting(bar, 1.0, "bar")), screen.state.waiting.toList())
        assertEquals(198, screen.state.waitingKcal)

        // The bar is still before the camera: it is not read again at once, the skyr is.
        screen.read(barCode)
        assertEquals(listOf(barCode), screen.server.asked)
        screen.read(skyrCode)
        advanceUntilIdle()
        screen.state.sheet!!.choose("g")
        screen.logSheet()
        advanceUntilIdle()

        assertEquals(listOf(MealFoodInput(12, 1.0, "bar"), MealFoodInput(13, 100.0, "g")), screen.server.logged.single().foods)
        assertEquals(listOf("2 foods", "258"), screen.logged.single().let { listOf(it.label, it.kcal.toString()) })
        assertEquals(emptyList(), screen.state.waiting.toList())
    }

    @Test
    fun theFoodsWaitingAreLoggedFromTheBarAndAFoodScannedTwiceIsOneFood() = runTest {
        val screen = screen()
        screen.read(barCode)
        advanceUntilIdle()
        screen.state.addAndScanNext()
        advanceTimeBy(ScannerState.IGNORE_MILLIS + 1)
        screen.read(barCode)
        advanceUntilIdle()
        screen.state.sheet!!.choose("g")
        screen.state.addAndScanNext()

        assertEquals(listOf(ScannerState.Waiting(bar, 110.0, "g")), screen.state.waiting.toList(), "a bar and 55 g of it are 110 g")
        screen.logWaiting()
        advanceUntilIdle()

        assertEquals(listOf(MealFoodInput(12, 110.0, "g")), screen.server.logged.single().foods)
        assertEquals("Protein bar, caramel" to 396, screen.logged.single().let { it.label to it.kcal })
    }

    @Test
    fun aBarcodeTheAccountHasNoFoodOfGoesToTheNewFoodFormWithTheFoodsWaitingPicked() = runTest {
        val screen = screen()
        screen.read(barCode)
        advanceUntilIdle()
        screen.state.addAndScanNext()

        screen.read(newCode)
        advanceUntilIdle()

        assertEquals(listOf(newCode), screen.new)
        assertNull(screen.state.sheet)
        assertEquals(listOf(Pick.OfFood(12, 1.0, "bar")), screen.state.picks, "what the caller hands on to Log food")
    }

    @Test
    fun theTypedNumberIsLookedUpAsTheCamerasReadingIsOnceItIsABarcode() = runTest {
        val screen = screen()
        screen.state.typeNumber()
        assertTrue(screen.state.typing)
        assertFalse(screen.state.reading)

        screen.state.typed("8710", screen.new::add)
        assertTrue(screen.state.typing, "four digits are no barcode: nothing is asked")
        screen.state.typed("8 710000 123456", screen.new::add)
        advanceUntilIdle()

        assertFalse(screen.state.typing)
        assertEquals(listOf(barCode), screen.server.asked)
        assertEquals(bar, screen.state.sheet?.food)
    }

    @Test
    fun withoutTheCameraNothingIsReadButTheNumberCanBeTyped() = runTest {
        val screen = screen()
        screen.state.cameraAnswered(false)
        assertEquals(ScannerState.Camera.REFUSED, screen.state.camera)

        screen.read(barCode)
        assertEquals(emptyList(), screen.server.asked)
        screen.state.typeNumber()
        screen.state.typed(barCode, screen.new::add)
        advanceUntilIdle()
        assertEquals(bar, screen.state.sheet?.food)
    }

    @Test
    fun aFailedLookupOrLogIsSaidAndTheScannerStaysAsItWas() = runTest {
        val screen = screen()
        screen.server.failing = IOException("offline")
        screen.read(barCode)
        advanceUntilIdle()
        assertNull(screen.state.sheet)
        assertNull(screen.state.lastRead)
        assertTrue(screen.state.reading)
        assertTrue(screen.said.single().startsWith("Could not look it up"), screen.said.single())

        screen.server.failing = null
        screen.read(barCode)
        advanceUntilIdle()
        screen.server.failing = IOException("offline")
        screen.logSheet()
        advanceUntilIdle()
        assertEquals(bar, screen.state.sheet?.food, "the sheet stays to try again")
        assertFalse(screen.state.busy)
        assertEquals(emptyList(), screen.logged)
        assertTrue(screen.said.last().startsWith("Could not log"), screen.said.last())
    }

    @Test
    fun theTorchIsOfferedOnlyWhenTheCameraHasOne() = runTest {
        val screen = screen()
        screen.state.toggleTorch()
        assertFalse(screen.state.torch)
        screen.state.torchKnown(true)
        screen.state.toggleTorch()
        assertTrue(screen.state.torch)
        screen.state.torchKnown(false)
        assertFalse(screen.state.torch)
    }

    @Test
    fun theSheetAndTheFoodsWaitingAreKeptForARecreatedActivity() = runTest {
        val screen = screen()
        screen.read(barCode)
        advanceUntilIdle()
        screen.state.addAndScanNext()
        advanceTimeBy(ScannerState.IGNORE_MILLIS + 1)
        screen.read(barCode)
        advanceUntilIdle()
        screen.state.sheet!!.more()

        val saved = Json.encodeToString(ScannerState.Place.serializer(), screen.state.place)
        val again = ScannerState(screen.server, this, { Strings.English }, {}, Json.decodeFromString(ScannerState.Place.serializer(), saved))

        assertEquals(listOf(ScannerState.Waiting(bar, 1.0, "bar")), again.waiting.toList())
        assertEquals("2" to "bar", again.sheet!!.text to again.sheet!!.unit)
        assertEquals(listOf("bar", "g", "pack"), again.sheet!!.units)
        assertEquals(6, again.timesLogged)
    }

    @Test
    fun aRefusedCameraIsKeptForARecreatedActivityAndAnAnsweredOneIsAskedAgain() = runTest {
        val refused = screen()
        refused.state.cameraAnswered(false)
        val again = ScannerState(refused.server, this, { Strings.English }, {}, Json.decodeFromString(ScannerState.Place.serializer(), Json.encodeToString(ScannerState.Place.serializer(), refused.state.place)))
        assertEquals(ScannerState.Camera.REFUSED, again.camera)

        val allowed = screen()
        allowed.state.cameraAnswered(true)
        assertEquals(ScannerState.Camera.ASKING, ScannerState(allowed.server, this, { Strings.English }, {}, allowed.state.place).camera)
    }

    // --- Opened from Log food

    /** The scanner opened from Log food with a skyr of 200 g picked there, and a combo of 276 kcal that stays there. */
    private fun TestScope.fromLogFood() =
        screen(ScannerState.fromLogFood("2026-12-09", "09:00", listOf(ScannerState.Waiting(skyr, 200.0, "g")), ScannerState.OnLogFood(1, 276)))

    @Test
    fun fromLogFoodWhatIsPickedThereIsCountedWithTheFoodsWaiting() = runTest {
        val screen = fromLogFood()

        assertEquals(2, screen.state.waitingCount)
        assertEquals(120 + 276, screen.state.waitingKcal)
        assertEquals("09:00", screen.state.time, "it logs at Log food's time")
    }

    @Test
    fun fromLogFoodLogAtOnTheSheetHandsEveryFoodBackToLogFoodAndLogsNothingItself() = runTest {
        val screen = fromLogFood()
        screen.read(barCode)
        advanceUntilIdle()

        screen.logSheet()
        advanceUntilIdle()

        assertEquals(listOf(listOf(Pick.OfFood(13, 200.0, "g"), Pick.OfFood(12, 1.0, "bar"))), screen.handedBack)
        assertEquals(emptyList(), screen.server.logged, "Log food logs them, with its combo")
        assertEquals(emptyList(), screen.logged)
        assertNull(screen.state.sheet)
        screen.logWaiting()
        assertEquals(1, screen.handedBack.size, "handed back once: nothing is logged twice")
    }

    @Test
    fun fromLogFoodAddScanNextAndLogAtHandTheFoodsWaitingBackAndAFoodPickedThereIsMergedWithItsScan() = runTest {
        val screen = screen(
            ScannerState.fromLogFood("2026-12-09", "09:00", listOf(ScannerState.Waiting(bar, 1.0, "bar")), ScannerState.OnLogFood()),
        )
        screen.read(barCode)
        advanceUntilIdle()
        screen.state.addAndScanNext()
        assertEquals(listOf(Pick.OfFood(12, 2.0, "bar")), screen.state.picks, "what closing would give Log food back")

        screen.logWaiting()

        assertEquals(listOf(listOf(Pick.OfFood(12, 2.0, "bar"))), screen.handedBack)
        assertEquals(emptyList(), screen.server.logged)
    }

    /** Scans the shake, which opens in a bottle, and adds it in [unit] with [more] steps more than the unit starts at; then waits for the camera to read again. */
    private suspend fun TestScope.addShake(screen: Screen, unit: String, more: Int = 0) {
        screen.read(shakeCode)
        advanceUntilIdle()
        screen.state.sheet!!.choose(unit)
        repeat(more) { screen.state.sheet!!.more() }
        screen.state.addAndScanNext()
        advanceTimeBy(ScannerState.IGNORE_MILLIS + 1)
    }

    @Test
    fun aFoodScannedInTwoUnitsThatCannotBeAddedKeepsBothAmountsAndHandsBothBackToLogFood() = runTest {
        val screen = fromLogFood()
        addShake(screen, "bottle")
        addShake(screen, "scoop", more = 1)
        addShake(screen, "scoop")

        assertEquals(
            listOf(ScannerState.Waiting(skyr, 200.0, "g"), ScannerState.Waiting(shake, 1.0, "bottle"), ScannerState.Waiting(shake, 3.0, "scoop")),
            screen.state.waiting.toList(),
            "the scoops add up with the scoops; the bottle stays beside them",
        )
        assertEquals(120 + 276 + 297, screen.state.waitingKcal)

        screen.logWaiting()

        val expected = listOf(Pick.OfFood(13, 200.0, "g"), Pick.OfFood(14, 1.0, "bottle"), Pick.OfFood(14, 3.0, "scoop"))
        assertEquals(listOf(expected), screen.handedBack)
        assertEquals(expected, screen.state.picks)
    }

    @Test
    fun aFoodScannedInTwoUnitsThatCanBeAddedIsOneAmountInItsBaseUnit() = runTest {
        val screen = fromLogFood()
        addShake(screen, "bottle")
        addShake(screen, "g")

        assertEquals(listOf(Pick.OfFood(13, 200.0, "g"), Pick.OfFood(14, 660.0, "g")), screen.state.picks, "a bottle and 330 g are 660 g")
    }
}
