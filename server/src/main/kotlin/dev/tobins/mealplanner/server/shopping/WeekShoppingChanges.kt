package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.ShoppingCheck
import dev.tobins.mealplanner.api.ShoppingExtraInput
import dev.tobins.mealplanner.api.ShoppingRowKey
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.server.ConflictException
import dev.tobins.mealplanner.server.NotFoundException
import dev.tobins.mealplanner.server.ingredients.ShoppingKey
import dev.tobins.mealplanner.server.recipes.parseWeek
import java.time.LocalDate

/**
 * The changes of the list of the week's picks (issue 474), each answering it ([WeekShoppingView]): ticking a row off and
 * on, ticking one again for what the picks need now, and adding and deleting own items. They go by the rules of the list
 * of the plan's days, whose classes store them ([Ticking.insertTick], [OwnItems]): both lists keep the same ticks and own
 * items, so a tick an app sends late is bounded alike, and a row ticked on one is ticked on the other.
 */
class WeekShoppingChanges(
    private val store: ShoppingStore,
    private val view: WeekShoppingView,
    private val ticking: Ticking,
    private val ownItems: OwnItems,
) {
    /**
     * Ticks a row off, or back on. A row of what the picks need remembers what it says as it is ticked and what its offer
     * saves then, or what the app [ShoppingCheck.shown] for a tick it sent late, within bounds; an own item is bought in
     * this week ([OwnItems.setBought]). A key that names no row of the list (an app's list from before a pick changed) is
     * ticked all the same and remembers nothing; the keys of the advice of the plan's list are refused (400), as this
     * list has none.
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
            // The row as the list has it as the tick is stored, as for the list of the plan's days: one read before could
            // be under a key that a text linked by another request just then has left.
            if (check.checked) remember(start, key, view.neededRow(start, key), check.shown) else store.deleteCheck(start, key)
        }
        return view.get(start)
    }

    /**
     * Ticks a ticked row of what the picks need again, so that it remembers what the row says and saves now: a pick came
     * to need more since it was bought. In one step, as on the list of the plan's days. Own items are refused (400); a key
     * the account has no tick of in that week is a 404, which keeps another account's ticks out of reach; one no pick
     * needs any more a 409, as ticking it again would forget what was bought of it.
     */
    fun tickAgain(weekStart: String, input: ShoppingRowKey): WeekShopping {
        val start = parseWeek(weekStart)
        val key = ShoppingKey.parse(input.key)
        require(key is ShoppingKey.Ingredient || key is ShoppingKey.Text) { "Only rows of what the picks need are ticked again, not ${input.key}" }
        store.writing {
            if (store.deleteCheck(start, key) == 0L) throw NotFoundException("No tick of ${input.key} in the week of $start")
            val row = view.neededRow(start, key) ?: throw ConflictException("No pick of the week of $start needs ${input.key} any more")
            remember(start, key, row, shown = null)
        }
        return view.get(start)
    }

    /** Puts an own item on the lists from the week starting [weekStart] on ([OwnItems.addExtra]). */
    fun addOwnItem(weekStart: String, input: ShoppingExtraInput): WeekShopping {
        val start = parseWeek(weekStart)
        ownItems.add(start, input)
        return view.get(start)
    }

    /** Takes own item [id] off every list ([OwnItems.deleteExtra]); a bad week deletes nothing. */
    fun deleteOwnItem(weekStart: String, id: Long): WeekShopping {
        val start = parseWeek(weekStart)
        ownItems.delete(id)
        return view.get(start)
    }

    /** Stores the tick of [key] with what [row] says and saves now ([WeekShoppingView.ListedRow.savingNow]); without a row it remembers nothing. */
    private fun remember(start: LocalDate, key: ShoppingKey, row: WeekShoppingView.ListedRow?, shown: ShoppingCheck.Shown?) {
        if (row == null) ticking.insertTick(start, key, null, shown) else ticking.insertTick(start, key, row.item, shown) { row.savingNow() }
    }
}
