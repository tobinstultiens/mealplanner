package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.ShoppingCheck
import dev.tobins.mealplanner.api.ShoppingItem
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.server.ingredients.ShoppingKey
import java.time.LocalDate

/**
 * What a tick of a row of the list of the week's picks remembers ([WeekShoppingChanges]): what the row said and what its
 * offer saved as it was ticked, or what the phone showed of it, within bounds (`LateTick.kt`).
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
     * can bring what the phone [shown] of the row, which replaces those parts that are within its bounds
     * ([gramsFor], [piecesFor], [savingFor]); the row's name is always the server's. Without a row it remembers nothing.
     *
     * With [again] the tick takes the place of an earlier one, which [row] still says ([ShoppingItem.boughtGrams]): the rest
     * is bought too, so it keeps what the earlier one saved and adds what is saved on the rest. It never remembers less than
     * the earlier one, as when a phone sends what it showed before the row was ticked elsewhere for more.
     */
    internal fun insertTick(start: LocalDate, key: ShoppingKey, row: WeekShoppingView.ListedRow?, shown: ShoppingCheck.Shown?, again: Boolean = false) {
        val item = row?.item
        val earlier = item?.takeIf { again }
        val grams = mostOf(item?.let { shown?.gramsFor(it) ?: it.grams ?: it.knownGrams }, earlier?.boughtGrams)
        val pieces = mostOf(item?.let { shown?.piecesFor(it) ?: it.pieces }, earlier?.boughtPieces)
        val saving = row?.let {
            val kept = it.item.share(grams, pieces) ?: 1.0
            val before = if (again) it.item.share(it.item.boughtGrams, it.item.boughtPieces) else null
            if (before == null) savingKept(it, shown, 0.0, kept) else it.item.withEarlier(savingKept(it, shown, minOf(before, kept), kept))
        }
        store.insertCheck(start, key, item?.name, grams, pieces, saving?.euros, saving?.store)
    }

    /**
     * The saving on what is bought of [row] by this tick, from the share [before] of its amount to the share [kept] (at most
     * all of it): the phone's [shown] one, which is of all it showed, when it is to be believed, else what the row saves now.
     */
    private fun savingKept(row: WeekShoppingView.ListedRow, shown: ShoppingCheck.Shown?, before: Double, kept: Double): Saving {
        val day = today()
        val sent = shown?.savingFor(row.item, day)
        val now = row.savingNow()
        val euros = if (sent != null) sent * (1 - before / kept) else now.euros * (kept.coerceAtMost(1.0) - before).coerceAtLeast(0.0)
        val store = if (sent != null) shown.storeFor(row.item, day, shops(), offered) else now.store
        return Saving(euros, store?.takeIf { euros > 0 })
    }

    /** What [rest] saves with what the row's earlier tick saved, under the store of the rest's offer when that saves anything. */
    private fun ShoppingItem.withEarlier(rest: Saving): Saving = Saving((boughtSaving ?: 0.0) + rest.euros, if (rest.euros > 0) rest.store else boughtOfferStore)

    private fun mostOf(now: Double?, earlier: Double?): Double? = listOfNotNull(now, earlier).maxOrNull()

    /** What share [grams], else [pieces], is of what the row says now; null when neither can be told. */
    private fun ShoppingItem.share(grams: Double?, pieces: Double?): Double? {
        val byWeight = (this.grams ?: knownGrams)?.let { now -> grams?.div(now) }
        return byWeight ?: this.pieces?.let { now -> pieces?.div(now) }
    }
}
