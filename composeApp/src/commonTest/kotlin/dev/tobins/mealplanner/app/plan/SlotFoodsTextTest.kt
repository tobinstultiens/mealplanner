package dev.tobins.mealplanner.app.plan

import dev.tobins.mealplanner.api.MealFood
import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.PlannedMeal
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.recipes.PIECE
import dev.tobins.mealplanner.app.ui.macrosText
import dev.tobins.mealplanner.app.ui.unbrokenParts
import kotlin.test.Test
import kotlin.test.assertEquals

/** What a food of a slot (issue 358) and a slot of foods alone say on the Plan and Today. */
class SlotFoodsTextTest {
    private fun food(amount: Double, unit: String, kcal: Double = 108.0, counted: Boolean = true) =
        MealFood(1, 2, "Banana", amount, unit, kcal = kcal, counted = counted)

    @Test
    fun aFoodSaysItsAmountInTheUnitItWasPickedIn() {
        assertEquals(unbrokenParts("1 piece · 108 kcal"), food(1.0, PIECE).amountText(Strings.English))
        assertEquals(unbrokenParts("2 pieces · 216 kcal"), food(2.0, PIECE, kcal = 216.0).amountText(Strings.English))
        assertEquals(unbrokenParts("2 bar · 342 kcal"), food(2.0, "bar", kcal = 342.0).amountText(Strings.English))
        assertEquals(unbrokenParts("1,5 stuks · 162 kcal"), food(1.5, PIECE, kcal = 162.0).amountText(Strings.Dutch))
        assertEquals(unbrokenParts("150 g · not counted"), food(150.0, "g", counted = false).amountText(Strings.English))
    }

    /** The app words a slot of foods alone itself, in its language; the server's English title is for apps that do not know foods. */
    @Test
    fun aSlotOfFoodsAloneIsNamedByItsFoodsInTheAppsLanguage() {
        val names = listOf("Potato", "Onion", "Salmon").mapIndexed { i, name -> MealFood(i.toLong(), i.toLong(), name, 1.0, PIECE) }
        val meal = PlannedMeal(0, MealSlot.DINNER, 9, "Potato + 2 more", 1.0, 441.0, 30.0, foods = names, foodsOnly = true)
        assertEquals("Potato + 2 meer", meal.shownTitle(Strings.Dutch))
        assertEquals("Potato, Onion", meal.copy(foods = names.take(2)).shownTitle(Strings.Dutch))
        assertEquals("Stew", meal.copy(title = "Stew", foodsOnly = false).shownTitle(Strings.Dutch), "a recipe with foods next to it keeps its title")
    }

    @Test
    fun aSlotOfFoodsIsNoServingsOfARecipe() {
        val foods = PlannedMeal(0, MealSlot.SNACK, 9, "Banana, Protein bar", 1.0, 450.0, 28.0, fibreG = 6.0, foodsOnly = true)
        assertEquals(macrosText(450.0, 28.0, 6.0, Strings.English), foods.macrosText(Strings.English))
        assertEquals("${unbrokenParts("1 serving")} · ${macrosText(450.0, 28.0, 6.0, Strings.English)}", foods.copy(foodsOnly = false).macrosText(Strings.English))
    }
}
