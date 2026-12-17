package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.Food
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.app.Strings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the recipe editor's numbers card, rows, heading, slim bar and footer show of a recipe being built (issue 638), without drawing. */
class RecipeNumbersTest {
    private fun food(code: Int, name: String, kcal: Double, protein: Double, fat: Double, carbs: Double, fibre: Double) =
        Food(code, name, name, null, "g", FoodBasis.PER_100_G, Nutrition(kcal, protein, fat, 0.0, carbs, 0.0, fibre, 0.0))

    private val chicken = Ingredient(1, "Chicken thigh fillet", food(1, "Chicken thigh", 180.0, 19.0, 11.5, 0.0, 0.0), null, null, null, null, false)
    private val spinach = Ingredient(2, "Spinach", food(2, "Spinach", 23.0, 2.9, 0.4, 1.4, 2.2), null, null, null, null, false)
    private val catalogue = listOf(chicken, spinach).associateBy { it.id }

    /** 700 g chicken and 300 g spinach for [servings]: 1260 and 69 kcal, 1329 kcal in all. */
    private fun curry(servings: Int = 2, chickenGrams: String = "700") = RecipeDraft(
        title = "Curry",
        servings = servings.toString(),
        rows = listOf(
            DraftRow(0, chickenGrams, "g", "chicken thigh fillet", chicken.id, null),
            DraftRow(1, "300", "g", "spinach", spinach.id, null),
        ),
        nextKey = 2,
    )

    private val t = Strings.English

    @Test
    fun theCardShowsOneServingAndAfterWholeRecipeTheWholeRecipe() {
        val numbers = RecipeNumbers(curry(servings = 2), catalogue)

        val one = numbers.shown(wholeRecipe = false)
        assertEquals(664.5, one.kcal, 1e-9)
        assertEquals((133 + 8.7) / 2, one.proteinG, 1e-9)
        assertEquals(4.2 / 2, one.carbsG, 1e-9)
        assertEquals((80.5 + 1.2) / 2, one.fatG, 1e-9)
        assertEquals(6.6 / 2, one.fibreG, 1e-9)

        val whole = numbers.shown(wholeRecipe = true)
        assertEquals(1329.0, whole.kcal, 1e-9)
        assertEquals(133 + 8.7, whole.proteinG, 1e-9)
        assertEquals(6.6, whole.fibreG, 1e-9)
        assertEquals("1329", numbers.kcalText(whole.kcal))
    }

    @Test
    fun theNumbersChangeWithTheServingsAndWithAnAmount() {
        val three = RecipeNumbers(curry(servings = 3), catalogue)
        assertEquals(443.0, three.shown(wholeRecipe = false).kcal, 1e-9)
        assertEquals(1329.0, three.shown(wholeRecipe = true).kcal, 1e-9, "the whole recipe is the same pan")
        assertEquals(3, three.servings)

        val lessChicken = RecipeNumbers(curry(servings = 3, chickenGrams = "350"), catalogue)
        assertEquals((630.0 + 69) / 3, lessChicken.shown(wholeRecipe = false).kcal, 1e-9)
        assertEquals(699.0, lessChicken.shown(wholeRecipe = true).kcal, 1e-9)
    }

    @Test
    fun aRowShowsItsCaloriesAndItsShareOfTheRecipe() {
        val numbers = RecipeNumbers(curry(), catalogue)

        assertEquals(1260.0, numbers.rowKcal[0]!!, 1e-9)
        assertEquals(69.0, numbers.rowKcal[1]!!, 1e-9)
        assertEquals(95, percent(numbers.share(0)!!))
        assertEquals(5, percent(numbers.share(1)!!))
        assertEquals("2 foods · 1329 kcal", headingText(numbers, t))
        assertEquals("665 kcal a serving", footerText(numbers, t))
    }

    @Test
    fun aRowThatIsNotCountedHasNoShareAndTheHeadingSaysHowManyCount() {
        val draft = curry().let { it.copy(rows = it.rows + DraftRow(2, "1", null, "coriander", null, null), nextKey = 3) }
        val numbers = RecipeNumbers(draft, catalogue)

        assertNull(numbers.share(2), "coriander means no food yet")
        assertEquals(1, numbers.notCounted)
        assertEquals(1329.0, numbers.whole.kcal, 1e-9, "the counted rows are the recipe's numbers")
        assertEquals("2 of 3 counted · 1329 kcal", headingText(numbers, t))
        assertEquals(95, percent(numbers.share(0)!!))
    }

    @Test
    fun withoutRowsTheCardCountsNothingAndSaysSo() {
        val numbers = RecipeNumbers(RecipeDraft(), catalogue)

        assertFalse(numbers.counted)
        assertEquals(0.0, numbers.shown(wholeRecipe = true).kcal)
        assertEquals("None yet", headingText(numbers, t))
        assertEquals("No ingredients yet", footerText(numbers, t))
        assertEquals("Shown against your 2100 kcal a day", dayText(numbers, 2100, t))
    }

    @Test
    fun theLineOfTheDaySetsOneServingAgainstTheTargetAndThereIsNoneWithoutATarget() {
        val numbers = RecipeNumbers(curry(servings = 2), catalogue)

        assertEquals("One serving is 32% of your 2100 kcal a day", dayText(numbers, 2100, t))
        assertEquals(664.5 / 2100, numbers.dayShare(2100), 1e-9)
        assertEquals("Eén portie is 32% van je 2100 kcal per dag", dayText(numbers, 2100, Strings.Dutch))
        assertNull(dayText(numbers, null, t), "an account without a target has no line")
        assertNull(dayText(numbers, 0, t))
    }

    @Test
    fun theSlimBarSaysOneServingsMacrosAndWhichServingOfHowManyFoods() {
        val (macros, servings) = slimTexts(RecipeNumbers(curry(servings = 3), catalogue), t)
        assertEquals("47 g protein · 1 g carbs · 27 g fat", macros)
        assertEquals("One of 3 servings · 2 foods", servings)
        assertEquals("1 serving · 2 foods", slimTexts(RecipeNumbers(curry(servings = 1), catalogue), t).second)
    }

    @Test
    fun numbersCountedWithAnAssumedDensityAreRoughlyKnown() {
        val oil = Ingredient(3, "Oil", food(3, "Oil", 884.0, 0.0, 100.0, 0.0, 0.0), null, null, null, null, false)
        val draft = RecipeDraft(servings = "1", rows = listOf(DraftRow(0, "10", "ml", "oil", oil.id, null)), nextKey = 1)
        val numbers = RecipeNumbers(draft, mapOf(oil.id to oil))

        assertTrue(numbers.approximate)
        assertEquals("~88 kcal a serving", footerText(numbers, t))
    }
}
