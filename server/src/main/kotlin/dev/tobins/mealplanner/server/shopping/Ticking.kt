package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.ShoppingCheck
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.server.ingredients.ShoppingKey
import java.time.LocalDate

/**
 * What a tick of a row of the list of the week's picks remembers ([WeekShoppingChanges]): what the row said and what its
 * offer saved as it was ticked, or, for a tick an app sent late, what the phone showed, within bounds (`LateTick.kt`).
 */
class Ticking(
    private val store: ShoppingStore,
    /** The stores the account shops at: a late tick's saving counts only at one of them. */
    private val shops: () -> Set<Store>,
    /** Whether a store was recorded with an offer for an ingredient (by name) valid on a day of the range: the store a late tick names must have had one. */
    private val offered: (Store, String, LocalDate, LocalDate) -> Boolean,
    /** Today as the household sees it: the day a tick's saving is worked out for. */
    private val today: () -> LocalDate,
) {
    /**
     * Stores the tick of [key] with what [row] says, the weight the known part when not all could be
     * weighed, and what it saves now ([WeekShoppingView.ListedRow.savingNow]); a tick there already stays as it is. A tick
     * sent late brings what the phone [shown] of the row, which replaces those parts that are within its bounds
     * ([gramsFor], [piecesFor], [savingFor]); the row's name is always the server's. Without a row it remembers nothing.
     */
    internal fun insertTick(start: LocalDate, key: ShoppingKey, row: WeekShoppingView.ListedRow?, shown: ShoppingCheck.Shown?) {
        val item = row?.item
        val grams = item?.let { shown?.gramsFor(it) ?: it.grams ?: it.knownGrams }
        val pieces = item?.let { shown?.piecesFor(it) ?: it.pieces }
        val saving = row?.let { savingKept(it, shown) }
        store.insertCheck(start, key, item?.name, grams, pieces, saving?.euros, saving?.store)
    }

    /** The saving a tick of [row] keeps: the phone's [shown] one when it is to be believed, else what the row saves now. */
    private fun savingKept(row: WeekShoppingView.ListedRow, shown: ShoppingCheck.Shown?): Saving {
        val day = today()
        val sent = shown?.savingFor(row.item, day) ?: return row.savingNow()
        return Saving(sent, shown.storeFor(row.item, day, shops(), offered)?.takeIf { sent > 0 })
    }
}
