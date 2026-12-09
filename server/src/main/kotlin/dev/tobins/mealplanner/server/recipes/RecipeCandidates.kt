package dev.tobins.mealplanner.server.recipes

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.recipes.IngredientLine
import dev.tobins.mealplanner.server.ingredients.Catalogue

/** A recipe's base yield and its lines, each with the ingredient it means (null when unknown). */
data class RecipeLines(val servings: Int, val lines: List<Pair<IngredientLine, Ingredient?>>)

/** The recipes as the shopping list of the week's picks reads them: their lines with the ingredient each one means. */
class RecipeCandidates(
    private val store: RecipeStore,
    /** The catalogue the recipes' lines mean ingredients of. */
    private val ingredients: Catalogue,
) {
    /**
     * Each recipe's base yield and its lines with the ingredient each one means, by recipe id; recipes
     * that are gone are left out. One lookup of the catalogue serves them all.
     */
    fun linesWithIngredients(recipeIds: Collection<Long>): Map<Long, RecipeLines> {
        val resolve = ingredients.resolver()
        return recipeIds.distinct().mapNotNull { id ->
            val row = store.byId(id) ?: return@mapNotNull null
            id to RecipeLines(row.servings?.toInt() ?: 1, store.linesOf(id).map { it to resolve(it) })
        }.toMap()
    }
}
