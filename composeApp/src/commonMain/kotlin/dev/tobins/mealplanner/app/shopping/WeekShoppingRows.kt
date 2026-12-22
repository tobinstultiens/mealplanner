package dev.tobins.mealplanner.app.shopping

import androidx.compose.runtime.saveable.Saver
import dev.tobins.mealplanner.api.ShoppingCheck
import dev.tobins.mealplanner.api.ShoppingGroup
import dev.tobins.mealplanner.api.ShoppingProduct
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.api.ShoppingSeasoning
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.FormatLocale
import dev.tobins.mealplanner.app.ui.dayMonthLabel
import dev.tobins.mealplanner.app.ui.formatAmount
import dev.tobins.mealplanner.app.ui.formatEuro
import dev.tobins.mealplanner.app.ui.shortName
import dev.tobins.mealplanner.shopping.ShopSection
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Every row the server sent, store by store, "Any store" last; those probably at home too, which are not shown to buy ([rowsToBuy]). */
internal val WeekShopping.rows: List<ShoppingRow> get() = groups.flatMap { it.rows }

/**
 * Whether the row is one to buy, not one that is probably at home (issue 782). A ticked row was bought: the server says so
 * itself, but a tick that still waits on the phone is laid over a row the server has at home.
 */
internal val ShoppingRow.isToBuy: Boolean get() = !atHome || checked

/** The stores' cards: each group with its rows to buy, without the groups that have only rows probably at home. */
internal val WeekShopping.groupsToBuy: List<ShoppingGroup>
    get() = groups.map { group -> group.copy(rows = group.rows.filter { it.isToBuy }) }.filter { it.rows.isNotEmpty() }

/** The rows of the stores' cards, for the counts. */
internal val WeekShopping.rowsToBuy: List<ShoppingRow> get() = rows.filter { it.isToBuy }

/** What this week's offers save on the rows to buy; the list's own [WeekShopping.saving] counts what is at home too. */
internal val WeekShopping.savingToBuy: Double get() = rowsToBuy.sumOf { it.saving ?: 0.0 }

/** How many rows to buy are ticked, for the header's count. */
internal val WeekShopping.tickedCount: Int get() = rowsToBuy.count { it.checked }

/**
 * What is probably at home (issue 782), in walking order: the rows of a little, and the foods that only season as rows
 * without an amount. The server does not say a seasoning's section; nearly all are spices, so they come with those.
 */
internal val WeekShopping.probablyAtHome: List<ShoppingRow>
    get() = (rows.filterNot { it.isToBuy }.sortedBy { it.name.lowercase() } + seasonings.map { it.asRow(ShopSection.SAUCES).copy(atHome = true) })
        .sortedBy { row -> ShopSection.entries.firstOrNull { it.title == row.category } ?: ShopSection.OTHER }

private fun ShoppingSeasoning.asRow(section: ShopSection) = ShoppingRow("i$ingredientId", name, section.title, recipes = recipes)

/**
 * The list with [moves] (by food: put on the list to buy, or back to what is at home) laid over it, as the server is about to
 * answer. A food that only seasons gets a row under "Any store" until the answer says where it goes.
 */
internal fun WeekShopping.withMoves(moves: Map<Long, Boolean>): WeekShopping {
    if (moves.isEmpty()) return this
    val moved = groups.map { group ->
        group.copy(rows = group.rows.map { row ->
            when (row.foodId?.let(moves::get)) {
                true -> if (row.atHome) row.copy(atHome = false, addedToBuy = true) else row
                false -> if (row.addedToBuy) row.copy(atHome = true, addedToBuy = false) else row
                null -> row
            }
        })
    }
    val (added, left) = seasonings.partition { moves[it.ingredientId] == true }
    val rows = added.map { it.asRow(ShopSection.SAUCES).copy(addedToBuy = true) }
    val anyStore = moved.firstOrNull { it.store == null } ?: ShoppingGroup(rows = emptyList())
    val groups = if (rows.isEmpty()) moved else moved.filter { it.store != null } + anyStore.copy(rows = anyStore.rows + rows)
    return copy(groups = groups, seasonings = left)
}

/** The food of a row of a food, the number in its key `i<id>`; null for an own item and a line linked to no food. */
internal val ShoppingRow.foodId: Long? get() = if (key.startsWith("i")) key.removePrefix("i").toLongOrNull() else null

/**
 * A row of the list opened in the comparison of the stores' products (issue 683): its food, and the word the night's fetch
 * asks the stores for it, which the comparison searches so that it is answered from what is stored.
 */
@Serializable
data class RowComparison(val ingredientId: Long, val word: String) {
    companion object {
        /** Keeps the row a comparison was opened from over a re-created activity; none is kept as an empty text. */
        val Saver: Saver<RowComparison?, String> = Saver(
            save = { it?.let { row -> Json.encodeToString(serializer(), row) }.orEmpty() },
            restore = { text -> text.takeIf { it.isNotEmpty() }?.let { runCatching { Json.decodeFromString(serializer(), it) }.getOrNull() } },
        )
    }
}

/**
 * What "Compare" on the row opens: its food with the word the server gives for it. Null for a row that has no "Compare": an own
 * item, a line linked to no food, a bought row no pick needs any more, a food the night does not ask the stores for; the
 * server keeps a product only for a food.
 */
internal val ShoppingRow.comparison: RowComparison?
    get() {
        val word = compareWord?.takeIf { it.isNotBlank() } ?: return null
        return foodId?.takeIf { !noLongerNeeded }?.let { RowComparison(it, word) }
    }

/** The id of an own item, the number in its key `x:<id>`; null for a row that comes from a pick. */
internal val ShoppingRow.extraId: Long? get() = if (key.startsWith("x:")) key.removePrefix("x:").toLongOrNull() else null

/** How many rows of the group are still to get, for the line at its right. */
internal val ShoppingGroup.toGet: Int get() = rows.count { !it.checked }

/** How many different recipes the list is for: the picks, also one of which everything is probably at home. */
internal val WeekShopping.pickCount: Int get() = (rows.flatMap { it.recipes } + seasonings.flatMap { it.recipes }).toSet().size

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

/** As [nameWithAmount], for a food under "Probably at home": its amount keeps to one line (`2 g`), beside the button. */
internal fun ShoppingRow.nameWithLittle(locale: FormatLocale): String =
    amountText(locale).let { if (it.isEmpty()) name else "$name, ${it.replace(' ', '\u00A0')}" }

/** What the row says it is for: the picks that use it, or that it was bought and no pick needs it now; empty for an own item. */
internal fun ShoppingRow.forWhat(strings: Strings): String =
    if (noLongerNeeded) strings(ShoppingMsg.NO_LONGER_NEEDED) else recipes.joinToString(", ")

/**
 * `AH · 2 × 6 stuks · €4.98`: the store of the row's product, its pack (with how many of them the row takes, when that is more
 * than one), and what the row costs by it as the server counts it; what is not known is left out.
 */
internal fun ShoppingProduct.line(locale: FormatLocale): String {
    val several = packs?.takeIf { it > 1 }
    val pack = when {
        several != null && packSize != null -> "$several × $packSize"
        several != null -> "$several ×"
        else -> packSize
    }
    // Each part keeps to one line (`2 × 300 g`), and the dot stays with the part before it.
    return listOfNotNull(store?.shortName(), pack?.takeIf { it.isNotBlank() }, price?.let { formatEuro(it, locale) })
        .joinToString("\u00A0· ") { it.trim().replace(' ', '\u00A0') }
}

/**
 * For a product the stores no longer list ([ShoppingProduct.stored] false), the day its last price is of (`16 Nov`); null
 * for one still listed, or without that day.
 */
@OptIn(kotlin.time.ExperimentalTime::class)
internal fun ShoppingProduct.lastPriceDay(locale: FormatLocale): String? {
    if (stored) return null
    val at = priceKnownAt ?: return null
    val day = runCatching { kotlin.time.Instant.parse(at).toLocalDateTime(TimeZone.currentSystemDefault()).date.toString() }.getOrNull() ?: return null
    return dayMonthLabel(day, locale)
}
