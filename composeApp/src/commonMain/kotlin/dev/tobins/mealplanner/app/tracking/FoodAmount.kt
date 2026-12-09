package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.RecipeLineInput
import dev.tobins.mealplanner.nutrition.NutritionCalculator
import dev.tobins.mealplanner.recipes.toIngredientLine

/**
 * What an amount of a food weighs and gives, counted as the server counts a food when it is logged (from the food's values
 * of now), so that a row says what logging it will keep. A number that cannot be counted (no values, a piece without a weight)
 * is null, not 0.
 */
internal data class FoodAmount(val grams: Double?, val kcal: Double?, val proteinG: Double?, val fibreG: Double?)

/** What [amount] of [unit] of [ingredient] weighs and gives. */
internal fun amountOf(ingredient: Ingredient, amount: Double, unit: String): FoodAmount {
    val input = RecipeLineInput(amount, unit, ingredient.name, ingredient.id)
    val grams = input.toIngredientLine()?.let { NutritionCalculator.quantityOf(it, ingredient)?.grams }
    val counted = NutritionCalculator.ofLines(listOf(input to ingredient), servings = 1)?.takeIf { it.complete }?.perServing
    return FoodAmount(grams, counted?.kcal, counted?.proteinG, counted?.fibreG)
}
