package dev.tobins.mealplanner.server.ingredients

/**
 * What a row of a week's shopping list is, as its key: [ShoppingItem.key][dev.tobins.mealplanner.api.ShoppingItem.key]
 * on the wire and the key of a tick in `shoppingCheck`. [toString] gives the string and [parse]
 * reads it back; nothing else builds or takes apart these strings, so a new kind of row is one more
 * case here and the compiler shows every place that has to handle it.
 *
 * The strings are those the app and the database already hold, so they never change. The ticks of the advice of the list
 * of the plan's days (`ahead:i`, `stock:i`, `dismissed:`), which issue 479 removed, are no key any more: those still
 * stored are left out where the ticks are read.
 */
sealed interface ShoppingKey {
    /** What the week's picks need of one of the account's ingredients. */
    data class Ingredient(val id: Long) : ShoppingKey {
        override fun toString() = "$INGREDIENT$id"
    }

    /** What the picks need of a recipe line with no ingredient linked, by its normalised text. */
    data class Text(val text: String) : ShoppingKey {
        override fun toString() = "$TEXT$text"
    }

    /**
     * An own item: something the account put on the list itself, by its id in `shoppingExtra`. Its
     * tick is kept with the item, not in `shoppingCheck`.
     */
    data class Extra(val id: Long) : ShoppingKey {
        override fun toString() = "$EXTRA$id"
    }

    /**
     * Not a row: a suggestion to stock up on ingredient [id], eaten often and on offer (issue 475), dismissed for the week,
     * kept with the week's ticks under a key no row has.
     */
    data class StockUpDismissed(val id: Long) : ShoppingKey {
        override fun toString() = "$STOCK_UP_DISMISSED$id"
    }

    /**
     * Not a row: ingredient [id], probably at home (issue 782), is to buy this week all the same, kept with the week's ticks
     * under a key no row has. Its row has the key of its [Ingredient].
     */
    data class ToBuy(val id: Long) : ShoppingKey {
        override fun toString() = "$TO_BUY$id"
    }

    companion object {
        private const val INGREDIENT = "i"
        private const val TEXT = "t:"
        private const val EXTRA = "x:"
        private const val STOCK_UP_DISMISSED = "stock-up-dismissed:i"
        private const val TO_BUY = "to-buy:i"

        /** The key [key] stands for; an [IllegalArgumentException] (a 400) when it is no key a list has. */
        fun parse(key: String): ShoppingKey = parseOrNull(key) ?: throw IllegalArgumentException("Unknown shopping item $key")

        /**
         * The key [key] stands for, or null. Only the exact string [toString] gives is a key: `i007`
         * names no row (the row is `i7`), so a tick under it would never show.
         */
        fun parseOrNull(key: String): ShoppingKey? {
            val parsed = when {
                key.startsWith(STOCK_UP_DISMISSED) -> key.removePrefix(STOCK_UP_DISMISSED).toLongOrNull()?.let(::StockUpDismissed)
                key.startsWith(TO_BUY) -> key.removePrefix(TO_BUY).toLongOrNull()?.let(::ToBuy)
                key.startsWith(EXTRA) -> key.removePrefix(EXTRA).toLongOrNull()?.let(::Extra)
                key.startsWith(TEXT) -> Text(key.removePrefix(TEXT))
                key.startsWith(INGREDIENT) -> key.removePrefix(INGREDIENT).toLongOrNull()?.let(::Ingredient)
                else -> null
            }
            return parsed?.takeIf { it.toString() == key }
        }
    }
}
