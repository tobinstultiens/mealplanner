package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.server.ingredients.Catalogue
import dev.tobins.mealplanner.server.ingredients.ShoppingKey
import dev.tobins.mealplanner.server.ingredients.products.FoodNames
import dev.tobins.mealplanner.server.ingredients.products.ProductsAhead
import dev.tobins.mealplanner.server.prices.PriceLookup
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * The foods the account uses, whose products at the stores the server fetches ahead at night (issue 690): the
 * ingredients of my recipes, and the rows of the shopping lists of this week and the next (the picks' foods and the
 * account's own items). Recipes only in the bank are not cooked from, so they do not count. What only seasons (the
 * negligible ingredients, which the list has no rows of by itself), Water and Salt are left out, as the price lookup leaves them.
 */
class FoodsInUse(
    private val week: WeekShoppingView,
    private val ingredients: Catalogue,
    /** Today as the household sees it: the week whose list counts, and the next. */
    private val today: () -> LocalDate,
) {
    /**
     * The word the night asks the stores for each food: an ingredient's ([words]); a row no ingredient is linked to, and an
     * own item, by the name the list gives it. Words alone: nothing says whose they are.
     */
    fun nightWords(): List<String> {
        val words = words(ingredients)
        val monday = today().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val rows = listOf(monday, monday.plusWeeks(1)).flatMap { week.listed(it).rows }.filterNot { it.noLongerNeeded }.map { it.item }
        val listed = rows.map { ShoppingKey.parseOrNull(it.key) to it.name }
        val ids = ingredients.usedIds() + listed.mapNotNull { (key, _) -> (key as? ShoppingKey.Ingredient)?.id }
        val unlinked = listed.filter { (key, _) -> key !is ShoppingKey.Ingredient }.map { (_, name) -> listOf(name) }
        return ids.mapNotNull { words[it] } + unlinked.filter(::fetched).mapNotNull(ProductsAhead::wordFor)
    }

    companion object {
        /** Whether the night fetches a food of [names]: not Water or Salt, which cost nothing. */
        private fun fetched(names: List<String>): Boolean = names.first() !in PriceLookup.FREE

        /**
         * The word the night's fetch asks the stores for each of the account's foods that it fetches, by ingredient id
         * ([ProductsAhead.wordsFor] over the names of all the account's ingredients, the negligible ones too, as a word
         * must not be theirs either): what "Compare" on a row of the shopping list searches (issue 683), so that it is
         * answered from what is stored. None for a food the night does not ask for.
         */
        fun words(ingredients: Catalogue): Map<Long, String> {
            val aliases = ingredients.aliasesByIngredient()
            val all = ingredients.list()
            val words = ProductsAhead.wordsFor(all.map { FoodNames(it.id, listOf(it.name) + aliases[it.id].orEmpty(), it.food?.nameNl) })
            return all.filterNot { it.negligible || !fetched(listOf(it.name) + aliases[it.id].orEmpty()) }
                .mapNotNull { ingredient -> words[ingredient.id]?.let { ingredient.id to it } }.toMap()
        }
    }
}
