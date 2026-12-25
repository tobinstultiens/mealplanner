package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.nutrition.values

/**
 * Whether this food of the dairy section is poured, so that the list asks for it in millilitres where the recipes measure
 * it so: butter, cheese and flour measured in spoons or cups are not. Its values per 100 ml say it is. NEVO gives milk and
 * yoghurt per 100 g, so else the density tells: a millilitre of what pours weighs a gram or more, of butter, flour or
 * grated cheese less. Without a density, what NEVO counts as milk and milk products pours; of any other food nothing is
 * known and the weight stays.
 */
internal fun Ingredient.pours(): Boolean {
    if (values?.basis == FoodBasis.PER_100_ML) return true
    return gramsPerMl?.let { it >= WATER_GRAMS_PER_ML } ?: (food?.groupEn == MILK_GROUP)
}

private const val WATER_GRAMS_PER_ML = 1.0

private const val MILK_GROUP = "Milk and milk products"
