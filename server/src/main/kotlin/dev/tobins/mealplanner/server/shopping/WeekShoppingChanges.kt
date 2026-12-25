package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.ShoppingAlways
import dev.tobins.mealplanner.api.ShoppingAlwaysInput
import dev.tobins.mealplanner.api.ShoppingCheck
import dev.tobins.mealplanner.api.ShoppingExtraInput
import dev.tobins.mealplanner.api.ShoppingProductInput
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.api.ShoppingRowKey
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.server.ConflictException
import dev.tobins.mealplanner.server.NotFoundException
import dev.tobins.mealplanner.server.ingredients.Catalogue
import dev.tobins.mealplanner.server.ingredients.ShoppingKey
import dev.tobins.mealplanner.server.recipes.parseWeek

/**
 * The changes of the list of the week's picks (issue 474), each answering it ([WeekShoppingView]): ticking a row off and
 * on, ticking one again for what the picks need now, and adding and deleting own items ([Ticking.insertTick] stores what a
 * tick remembers, [OwnItems] the own items). And putting a suggestion to stock up on the list, or dismissing it for the
 * week ([EatenOften], issue 475), putting a food that is probably at home on the list as to buy, and back (issue 782),
 * choosing or clearing the product taken for a food ([ChosenProducts], issue 711), and setting that a food is always at home
 * or always to buy, or leaving it to the rule again ([AlwaysChoices], issue 784).
 */
class WeekShoppingChanges(
    private val store: ShoppingStore,
    private val view: WeekShoppingView,
    private val ticking: Ticking,
    private val ownItems: OwnItems,
    private val ingredients: Catalogue,
    private val products: ChosenProducts,
    private val always: AlwaysChoices,
) {
    /**
     * Ticks a row off, or back on. A row of what the picks need remembers what it says as it is ticked and what its offer
     * saves then, or what the app [ShoppingCheck.shown] of it, within bounds; an own item is bought in
     * this week ([OwnItems.setBought]). A key that names no row of the list (an app's list from before a pick changed) is
     * ticked all the same and remembers nothing; any other kind of key is refused (400).
     */
    fun setChecked(weekStart: String, check: ShoppingCheck): WeekShopping {
        val start = parseWeek(weekStart)
        val key = ShoppingKey.parse(check.key)
        if (key is ShoppingKey.Extra) {
            ownItems.setBought(start, key.id, check.checked)
            return view.get(start)
        }
        require(key is ShoppingKey.Ingredient || key is ShoppingKey.Text) { "The list of the picks has no row ${check.key}" }
        store.writing {
            // The row as the list has it as the tick is stored: one read before could be under a key that a text linked by
            // another request just then has left.
            if (check.checked) ticking.insertTick(start, key, view.neededRow(start, key), check.shown) else store.deleteCheck(start, key)
        }
        return view.get(start)
    }

    /**
     * Ticks a ticked row of what the picks need again, so that it remembers what the row says now: a pick came to need more
     * since it was bought, and the rest is bought too ([ShoppingRow.stillToBuy]). It keeps what the first tick saved, with what
     * the rest saves now. What the app showed ([ShoppingRowKey.shown]) counts as in [setChecked]. In one step, so that no failed request can leave the row un-ticked with what was
     * bought forgotten, as un-ticking and ticking it could. Own items are refused (400); a key
     * the account has no tick of in that week is a 404, which keeps another account's ticks out of reach; one no pick
     * needs any more a 409, as ticking it again would forget what was bought of it.
     */
    fun tickAgain(weekStart: String, input: ShoppingRowKey): WeekShopping {
        val start = parseWeek(weekStart)
        val key = ShoppingKey.parse(input.key)
        require(key is ShoppingKey.Ingredient || key is ShoppingKey.Text) { "Only rows of what the picks need are ticked again, not ${input.key}" }
        store.writing {
            // The row as it is with its tick, which says what was bought before.
            val row = view.neededRow(start, key)
            if (store.deleteCheck(start, key) == 0L) throw NotFoundException("No tick of ${input.key} in the week of $start")
            if (row == null) throw ConflictException("No pick of the week of $start needs ${input.key} any more")
            ticking.insertTick(start, key, row, input.shown, again = true)
        }
        return view.get(start)
    }

    /** Puts an own item on the lists from the week starting [weekStart] on ([OwnItems.add]). */
    fun addOwnItem(weekStart: String, input: ShoppingExtraInput): WeekShopping {
        val start = parseWeek(weekStart)
        ownItems.add(start, input)
        return view.get(start)
    }

    /** Takes own item [id] off every list ([OwnItems.delete]); a bad week deletes nothing. */
    fun deleteOwnItem(weekStart: String, id: Long): WeekShopping {
        val start = parseWeek(weekStart)
        ownItems.delete(id)
        return view.get(start)
    }

    /**
     * Puts the suggestion to stock up on ingredient [ingredientId] on the list of the week starting [weekStart], as an own
     * item of its name ([EatenOften.ownItemName], [OwnItems.add]): a row of the list, with the offer, until it is ticked
     * off. One with a row on the list already changes nothing, so a request sent twice adds it once; any other the list
     * does not suggest (dismissed, not eaten often, without an offer) is a 409, and an ingredient that is not the
     * account's a 404. Checked and added in one transaction, so two requests at once add one own item.
     */
    fun putStockUpOnList(weekStart: String, ingredientId: Long): WeekShopping {
        val start = parseWeek(weekStart)
        store.writing {
            val ingredient = ingredients.find(ingredientId) ?: throw NotFoundException("No ingredient with id $ingredientId")
            val listed = view.listed(start)
            if (listed.has(ingredient)) return@writing
            if (listed.stockUp.none { it.ingredientId == ingredientId }) {
                throw ConflictException("${ingredient.name} is not suggested to stock up on in the week of $start")
            }
            ownItems.add(start, ShoppingExtraInput(EatenOften.ownItemName(ingredient.name)))
        }
        return view.get(start)
    }

    /**
     * Dismisses the suggestion to stock up on ingredient [ingredientId] for the week starting [weekStart]: kept with the
     * week's ticks ([ShoppingKey.StockUpDismissed]), so it is back the next week. Dismissing it again, or one not
     * suggested, changes nothing more; an ingredient that is not the account's is a 404.
     */
    fun dismissStockUp(weekStart: String, ingredientId: Long): WeekShopping {
        val start = parseWeek(weekStart)
        store.writing {
            ingredients.find(ingredientId) ?: throw NotFoundException("No ingredient with id $ingredientId")
            store.insertCheck(start, ShoppingKey.StockUpDismissed(ingredientId), null, null, null, null, null)
        }
        return view.get(start)
    }

    /**
     * Puts ingredient [ingredientId], probably at home, on the list of the week starting [weekStart] as to buy (issue 782):
     * a row as any other, that week only, as it is kept with the week's ticks ([ShoppingKey.ToBuy]). Once more changes
     * nothing. An ingredient that is not the account's is a 404; one that is neither a row of what the picks need nor among
     * the foods that only season (no pick uses it, or it is water) a 409, as there is nothing to make a row of.
     */
    fun putToBuy(weekStart: String, ingredientId: Long): WeekShopping {
        val start = parseWeek(weekStart)
        store.writing {
            val ingredient = ingredients.find(ingredientId) ?: throw NotFoundException("No ingredient with id $ingredientId")
            if (!view.listed(start).picksUse(ingredient)) {
                throw ConflictException("The list of the week of $start has no ${ingredient.name} to buy")
            }
            store.insertCheck(start, ShoppingKey.ToBuy(ingredientId), null, null, null, null, null)
        }
        return view.get(start)
    }

    /**
     * Undoes [putToBuy]: the food is at home again when it always is or the picks still need as little of it. One not put on the
     * list changes nothing, also when no pick uses it any more; an ingredient that is not the account's is a 404.
     */
    fun undoToBuy(weekStart: String, ingredientId: Long): WeekShopping {
        val start = parseWeek(weekStart)
        store.writing {
            ingredients.find(ingredientId) ?: throw NotFoundException("No ingredient with id $ingredientId")
            store.deleteCheck(start, ShoppingKey.ToBuy(ingredientId))
        }
        return view.get(start)
    }

    /**
     * Takes [input]'s product for food [ingredientId] from now on, every week, in place of one chosen before
     * ([ChosenProducts.choose]); answers the list of the week starting [weekStart], which a bad week (400) is checked first.
     */
    fun chooseProduct(weekStart: String, ingredientId: Long, input: ShoppingProductInput): WeekShopping {
        val start = parseWeek(weekStart)
        products.choose(ingredientId, input)
        return view.get(start)
    }

    /** Clears the product taken for food [ingredientId] ([ChosenProducts.clear]); answers the list of the week starting [weekStart]. */
    fun clearProduct(weekStart: String, ingredientId: Long): WeekShopping {
        val start = parseWeek(weekStart)
        products.clear(ingredientId)
        return view.get(start)
    }

    /**
     * Sets food [ingredientId] to [input]'s always at home or always to buy from now on, every week ([AlwaysChoices.set]).
     * Set to always at home, it is no longer to buy in the week starting [weekStart] either ([putToBuy]): who sets it on a
     * row put there sees it go home at once, and can put it back. Only as the setting changes, so a request sent twice does
     * not undo what was put on the list in between.
     */
    fun setAlways(weekStart: String, ingredientId: Long, input: ShoppingAlwaysInput): WeekShopping {
        val start = parseWeek(weekStart)
        store.writing {
            val changed = always.set(ingredientId, input.always)
            if (changed && input.always == ShoppingAlways.AT_HOME) store.deleteCheck(start, ShoppingKey.ToBuy(ingredientId))
        }
        return view.get(start)
    }

    /** Leaves food [ingredientId] to the rule again ([AlwaysChoices.clear]); answers the list of the week starting [weekStart]. */
    fun clearAlways(weekStart: String, ingredientId: Long): WeekShopping {
        val start = parseWeek(weekStart)
        always.clear(ingredientId)
        return view.get(start)
    }
}
