package dev.tobins.mealplanner.app.shopping

import dev.tobins.mealplanner.api.ShoppingCheck
import dev.tobins.mealplanner.api.ShoppingGroup
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.FormatLocale
import dev.tobins.mealplanner.app.ui.formatAmount
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Every row of the list, store by store, "Any store" last. */
internal val WeekShopping.rows: List<ShoppingRow> get() = groups.flatMap { it.rows }

/** How many rows are ticked, for the header's count. */
internal val WeekShopping.tickedCount: Int get() = rows.count { it.checked }

/** The id of an own item, the number in its key `x:<id>`; null for a row that comes from a pick. */
internal val ShoppingRow.extraId: Long? get() = if (key.startsWith("x:")) key.removePrefix("x:").toLongOrNull() else null

/** How many rows of the group are still to get, for the line at its right. */
internal val ShoppingGroup.toGet: Int get() = rows.count { !it.checked }

/** How many different recipes the rows are for: the picks, as the list knows them. */
internal val WeekShopping.pickCount: Int get() = rows.flatMapTo(mutableSetOf()) { it.recipes }.size

/**
 * The list with [ticks] (checked or not, by row key) laid over its rows. A bought row no pick needs any more goes at once
 * when it is un-ticked, as the server takes it off, and a group left without rows goes with it.
 */
internal fun WeekShopping.withTicks(ticks: Map<String, Boolean>): WeekShopping {
    if (ticks.isEmpty()) return this
    val ticked = groups.map { group ->
        group.copy(rows = group.rows.mapNotNull { row ->
            val tick = ticks[row.key]
            when {
                tick == null -> row
                row.noLongerNeeded && !tick -> null
                else -> row.copy(checked = tick)
            }
        })
    }
    return copy(groups = ticked.filter { it.rows.isNotEmpty() })
}

/**
 * What this row of the list shows as it is ticked on [today], for the server to remember when the tick reaches it
 * late ([ShoppingCheck.Shown]): the weight and pieces it says, and what its offer saves, with the store of that offer
 * when it saves anything.
 */
internal fun ShoppingRow.shownAtTick(today: String): ShoppingCheck.Shown {
    val saved = saving ?: 0.0
    return ShoppingCheck.Shown(
        grams = grams ?: knownGrams,
        pieces = pieces,
        saving = saved,
        savingStore = offer?.store?.takeIf { saved > 0 },
        tickedOn = today,
    )
}

/** `450 g`, `1.4 kg`: a weight the way the list writes it. */
fun weightText(grams: Double, locale: FormatLocale): String =
    if (grams >= 1000) "${formatAmount(grams / 1000, locale)} kg" else "${grams.roundToInt()} g"

/** `3`: a count of pieces, rounded up, as nobody buys 1.5 onions. */
private fun piecesText(pieces: Double): String = ceil(pieces - 1e-9).toInt().toString()

/**
 * `3 · 330 g`, `450 g`, `2`, `200 g + 2 + 1 bag`, `250 ml`, or empty when the recipes give no quantity. What could not
 * be weighed ([ShoppingRow.otherAmounts]) follows the known weight, with the count of the ingredient itself between
 * ([ShoppingRow.ownPieces]); the piece count is left out then, as it would count those amounts a second time. A bought
 * row no pick needs any more says what was bought.
 */
internal fun ShoppingRow.amountText(locale: FormatLocale): String {
    if (noLongerNeeded) {
        return listOfNotNull(boughtPieces?.let(::piecesText), boughtGrams?.let { weightText(it, locale) }).joinToString(" · ")
    }
    val weight = (grams ?: knownGrams)?.let { weightText(it, locale) }
    if (otherAmounts.isNotEmpty()) return (listOfNotNull(weight, ownPieces?.let(::piecesText)) + otherAmounts).joinToString(" + ")
    return listOfNotNull(pieces?.let(::piecesText), weight).joinToString(" · ")
}

/** The row as the list names it: `Chicken thighs, 1 kg`, or the name alone when no amount is known. */
internal fun ShoppingRow.nameWithAmount(locale: FormatLocale): String =
    amountText(locale).let { if (it.isEmpty()) name else "$name, $it" }

/** What the row says it is for: the picks that use it, or that it was bought and no pick needs it now; empty for an own item. */
internal fun ShoppingRow.forWhat(strings: Strings): String =
    if (noLongerNeeded) strings(ShoppingMsg.NO_LONGER_NEEDED) else recipes.joinToString(", ")
