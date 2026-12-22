package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.ShoppingItem
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.server.ingredients.ShoppingKey
import java.time.LocalDate

/**
 * What a tick in `shoppingCheck` remembers of its row of the meals' needs when it was ticked: what
 * the row said, and what its offer saved. All null when it remembers nothing: a tick of another
 * kind of key, or one from before ticks did; [saving] is null too for a tick from before version 16.
 */
internal class Tick(val name: String?, val grams: Double?, val pieces: Double?, val saving: Saving?)

/** The euros a row's offer saved as it was ticked, and the store of that offer when it saved anything. */
internal class Saving(val euros: Double, val store: Store?)

/** The account's ticks of a week, as the list of the picks ([WeekShoppingView]) reads them from `shoppingCheck`. */
class WeekTicks(private val store: ShoppingStore) {
    /**
     * The ticks of the week starting [start] by key, dismissed suggestions to stock up and foods to buy though
     * probably at home among them. A stored key that is no
     * key ([ShoppingKey.parseOrNull]) matches no row, so it is left out: one of the advice of the list of the plan's days
     * among them, which issue 479 removed.
     */
    internal fun of(start: LocalDate): Map<ShoppingKey, Tick> =
        store.checks(start).mapNotNull { row ->
            // A store this server does not know (written by a later one) is as good as none.
            val saving = row.saving?.let { Saving(it, Store.entries.firstOrNull { store -> store.name == row.savingStore }) }
            ShoppingKey.parseOrNull(row.itemKey)?.let { it to Tick(row.name, row.grams, row.pieces, saving) }
        }.toMap()
}

/** This row with what [tick] remembers was bought of it and saved; as it is when not ticked. */
internal fun ShoppingItem.withBought(tick: Tick?): ShoppingItem = if (tick == null) {
    this
} else {
    copy(boughtGrams = tick.grams, boughtPieces = tick.pieces, boughtSaving = tick.saving?.euros, boughtOfferStore = tick.saving?.store)
}
