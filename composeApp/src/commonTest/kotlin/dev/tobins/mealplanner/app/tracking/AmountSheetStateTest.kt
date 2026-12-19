package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.LabelNutrition
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.Portion
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The amount sheet of issue 521 without drawing it: the keys, the units and the kcal that follow them. */
class AmountSheetStateTest {
    /** 97 kcal in 100 g, and a bowl of 200 g. */
    private val yoghurt = Ingredient(
        1, "Greek yoghurt", null, null, null, null, null, false,
        label = LabelNutrition(FoodBasis.PER_100_G, Nutrition(97.0, 9.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)),
        portions = listOf(Portion("bowl", grams = 200.0)),
    )

    /** 360 kcal in 100 g, and a bar of 55 g. */
    private val bar = Ingredient(
        2, "Protein bar", null, null, null, null, null, false,
        label = LabelNutrition(FoodBasis.PER_100_G, Nutrition(360.0, 36.0, 0.0, 0.0, 0.0, 0.0, 6.0, 0.0)),
        portions = listOf(Portion("bar", grams = 55.0)),
    )

    /** 52 kcal in 100 g, a piece of 150 g. */
    private val apple = Ingredient(
        3, "Apple", null, 150.0, null, null, null, false,
        label = LabelNutrition(FoodBasis.PER_100_G, Nutrition(52.0, 0.3, 0.0, 0.0, 0.0, 0.0, 2.4, 0.0)),
    )

    private fun sheet(food: Ingredient, amount: Double, unit: String, decimal: Char = '.') =
        AmountSheetState(AmountSheetState.Place(food, amount, unit, lastTime = true), decimal)

    @Test
    fun itOpensWithTheAmountOfLastTimeSelectedAndItsKcal() {
        val sheet = sheet(yoghurt, 150.0, "g")

        assertEquals("150", sheet.text)
        assertTrue(sheet.selected)
        assertEquals(150.0, sheet.amount)
        assertEquals(146, sheet.kcal)
    }

    @Test
    fun theFirstKeyReplacesTheSelectedNumberAndALaterKeyAddsToIt() {
        val sheet = sheet(yoghurt, 150.0, "g")

        sheet.press('2')
        assertEquals("2", sheet.text)
        assertFalse(sheet.selected)
        sheet.press('0')
        sheet.press('0')
        assertEquals("200", sheet.text)
        assertEquals(194, sheet.kcal, "the kcal follow every key")
    }

    @Test
    fun eraseTakesTheLastFigureOrTheWholeSelectedNumber() {
        val sheet = sheet(yoghurt, 150.0, "g")

        sheet.erase()
        assertEquals("0", sheet.text, "nothing typed shows 0")
        assertNull(sheet.amount, "and is no amount")
        assertNull(sheet.kcal)
        sheet.press('7')
        sheet.press('5')
        sheet.erase()
        assertEquals("7", sheet.text)
    }

    @Test
    fun aDecimalSeparatorIsTypedOnceAndShownInTheLanguagesWay() {
        val sheet = sheet(bar, 1.0, "bar", decimal = ',')

        sheet.press(',')
        assertEquals("0,", sheet.text, "a separator first is after a zero")
        sheet.press('5')
        sheet.press(',')
        assertEquals("0,5", sheet.text)
        assertEquals(0.5, sheet.amount)
        assertEquals(99, sheet.kcal, "half a bar of 55 g")
    }

    @Test
    fun whatIsTypedStaysShortAndALeadingZeroIsReplaced() {
        val sheet = sheet(yoghurt, 150.0, "g")

        "012345".forEach(sheet::press)
        assertEquals("12345", sheet.text)
    }

    @Test
    fun anAmountIsReadyFromMoreThanNothingUpToWhatTheServerTakes() {
        val sheet = sheet(yoghurt, 150.0, "g")
        assertTrue(sheet.ready)

        sheet.erase()
        assertFalse(sheet.ready, "nothing")
        "5000".forEach(sheet::press)
        assertEquals(MealFoodInput.MAX_GRAMS, sheet.amount)
        assertTrue(sheet.ready, "the most a food may weigh")
        sheet.erase()
        sheet.press('1')
        assertEquals("5001", sheet.text)
        assertTrue(sheet.tooMuch)
        assertFalse(sheet.ready)

        // In a portion it is the weight that counts: 26 bowls of 200 g are 5200 g.
        sheet.choose("bowl")
        "26".forEach(sheet::press)
        assertFalse(sheet.ready)
        sheet.erase()
        assertTrue(sheet.ready)
    }

    @Test
    fun theUnitsAreGramsAndTheFoodsPortionAndAPieceWhereThereIsNoPortion() {
        assertEquals(listOf("g", "bowl"), sheet(yoghurt, 150.0, "g").units)
        assertEquals(listOf("g", "piece"), sheet(apple, 1.0, "piece").units)
        assertEquals(listOf("g", "bar"), sheet(bar, 1.0, "bar").units)
    }

    /** Jumbo's mini wraps saved from a scan (issue 755): 282 kcal in 100 g, the pack of 232 g and a piece of 29 g. */
    private val wraps = Ingredient(
        4, "Mini wraps", null, 29.0, null, null, null, false,
        label = LabelNutrition(FoodBasis.PER_100_G, Nutrition(282.0, 9.2, 5.4, 1.2, 46.0, 1.5, 6.2, 204.0)),
        portions = listOf(Portion("pack", grams = 232.0)),
    )

    @Test
    fun aFoodWithAPortionAndAPieceOffersBothAndTwoPiecesCountTheirWeight() {
        val sheet = sheet(wraps, 1.0, "pack")
        assertEquals(listOf("g", "pack", "piece"), sheet.units)

        sheet.choose("piece")
        sheet.press('2')

        assertEquals(58.0, sheet.weight)
        assertEquals(164, sheet.kcal, "282 kcal in 100 g, of 58 g")
        // The scanner's sheet has it after the portions.
        val scanned = AmountSheetState(AmountSheetState.Place(wraps, 1.0, "pack", everyPortion = true))
        assertEquals(listOf("pack", "g", "piece"), scanned.units)
    }

    @Test
    fun changingBetweenGramsAndThePortionPutsInItsUsualAmountSelectedAndKeepsTheKcalRight() {
        val sheet = sheet(bar, 1.0, "bar")
        assertEquals(198, sheet.kcal)
        assertEquals(55.0, sheet.weight)

        sheet.choose("g")
        assertEquals("g", sheet.unit)
        assertEquals("55", sheet.text, "what one bar weighs")
        assertTrue(sheet.selected)
        assertEquals(198, sheet.kcal)

        "150".forEach(sheet::press)
        assertEquals(540, sheet.kcal)

        sheet.choose("bar")
        assertEquals("1", sheet.text)
        assertTrue(sheet.selected)
        assertEquals(198, sheet.kcal)
        sheet.press('2')
        assertEquals(396, sheet.kcal)
        assertEquals(110.0, sheet.weight)
        assertEquals(55.0, sheet.weightOfOne("bar"))
    }

    @Test
    fun aUnitTheFoodDoesNotHaveIsNotChosen() {
        val sheet = sheet(yoghurt, 150.0, "g")

        sheet.choose("piece")
        assertEquals("g", sheet.unit)
        assertEquals("150", sheet.text)
    }

    @Test
    fun thePlaceKeepsWhatIsTypedAndTheUnit() {
        val sheet = sheet(bar, 1.0, "bar")
        sheet.choose("g")
        sheet.press('8')

        val json = Json.encodeToString(AmountSheetState.Place.serializer(), sheet.place)
        val again = AmountSheetState(Json.decodeFromString(AmountSheetState.Place.serializer(), json))
        assertEquals(listOf("8", "g", false, 29), listOf(again.text, again.unit, again.selected, again.kcal))
        again.press('0')
        assertEquals("80", again.text)
    }
}
