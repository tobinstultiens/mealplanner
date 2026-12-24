package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.ShoppingAlways
import dev.tobins.mealplanner.server.ConflictException
import dev.tobins.mealplanner.server.NotFoundException
import dev.tobins.mealplanner.server.ingredients.Catalogue
import dev.tobins.mealplanner.shopping.ProbablyAtHome

/**
 * The foods the account always has at home or always buys (issue 784), on every week's list: what it set goes before the
 * rule that guesses from the amount ([ProbablyAtHome]). Kept apart from the ingredient, so that an app that saves the
 * ingredient and does not know the setting keeps it.
 *
 * An ingredient marked as a staple ([Ingredient.isStaple], which no screen sets) is always at home as long as nothing is
 * set for it: the list names it there, where the account can change that, instead of leaving it out.
 */
class AlwaysChoices(private val store: ShoppingStore, private val ingredients: Catalogue) {
    /** What is set, by food id; a value this server does not know (a later server's) counts as none. */
    fun byFood(): Map<Long, ShoppingAlways> =
        ingredients.staples().associateWith { ShoppingAlways.AT_HOME } +
            store.always().mapNotNull { (id, name) -> ShoppingAlways.entries.firstOrNull { it.name == name }?.let { id to it } }

    /**
     * Keeps [always] for food [ingredientId], also one no pick uses now, and gives whether that is a change. A food that is
     * not the account's is a 404; water a 409, as it comes from the tap and is on no list whatever is set.
     */
    fun set(ingredientId: Long, always: ShoppingAlways): Boolean = store.writing {
        if (ProbablyAtHome.isWater(food(ingredientId).name)) throw ConflictException("Water is never on the shopping list")
        val before = byFood()[ingredientId]
        store.putAlways(ingredientId, always.name)
        before != always
    }

    /**
     * Leaves food [ingredientId] to the rule again, the mark of a staple taken off too, as it would keep it at home. One
     * with nothing set stays as it is, and a food that is not the account's is a 404.
     */
    fun clear(ingredientId: Long) {
        store.writing {
            food(ingredientId)
            store.deleteAlways(ingredientId)
            ingredients.clearStaple(ingredientId)
        }
    }

    private fun food(ingredientId: Long): Ingredient = ingredients.find(ingredientId) ?: throw NotFoundException("No ingredient with id $ingredientId")
}
