package dev.tobins.mealplanner.app.shopping

import androidx.compose.runtime.saveable.Saver
import dev.tobins.mealplanner.api.ShoppingAlways
import dev.tobins.mealplanner.api.ShoppingCheck
import dev.tobins.mealplanner.api.ShoppingGroup
import dev.tobins.mealplanner.api.ShoppingProduct
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.api.ShoppingSeasoning
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.app.ui.FormatLocale
import dev.tobins.mealplanner.app.ui.dayMonthLabel
import dev.tobins.mealplanner.shopping.ShopSection
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.roundToLong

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

/**
 * What going to the group's store saves (issue 786), in whole cents: the week's offers on its rows to buy, ticked or not. The
 * group's own [ShoppingGroup.saving] counts what is at home too. 0 for a group that is no stop, with only bought rows or
 * under "Any store", as none of its rows has a saving. A deal the row's price does not have ([dealIsInPrice]) saves nothing.
 */
internal val ShoppingGroup.savingToBuy: Double
    get() = (rows.filter { it.isToBuy && it.dealIsInPrice }.sumOf { it.saving ?: 0.0 } * 100).roundToLong() / 100.0

/** What this week's offers save on the list: the sum of what its cards say, so that the two agree to the cent. */
internal val WeekShopping.savingToBuy: Double get() = groups.sumOf { it.savingToBuy }

/** Whether the row is done: ticked off, and nothing more is needed of it than was bought ([ShoppingRow.stillToBuy], issue 816). */
internal val ShoppingRow.isDone: Boolean get() = checked && stillToBuy == null

/** How many rows to buy are done, for the header's count. */
internal val WeekShopping.tickedCount: Int get() = rowsToBuy.count { it.isDone }

/**
 * What is probably at home (issue 782), in walking order: the rows of a little, and the foods that only season as rows
 * without an amount. The server does not say a seasoning's section; nearly all are spices, so they come with those.
 */
internal val WeekShopping.probablyAtHome: List<ShoppingRow>
    get() = (rows.filterNot { it.isToBuy }.sortedBy { it.name.lowercase() } + seasonings.map { it.asRow(ShopSection.SAUCES).copy(atHome = true) })
        .sortedBy { row -> ShopSection.entries.firstOrNull { it.title == row.category } ?: ShopSection.OTHER }

private fun ShoppingSeasoning.asRow(section: ShopSection) = ShoppingRow("i$ingredientId", name, section.title, recipes = recipes, always = always)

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
    return copy(groups = moved.withAnyStoreRows(added.map { it.asRow(ShopSection.SAUCES).copy(addedToBuy = true) }), seasonings = left)
}

/** The groups with [rows] added to "Any store", which stays last. */
private fun List<ShoppingGroup>.withAnyStoreRows(rows: List<ShoppingRow>): List<ShoppingGroup> {
    if (rows.isEmpty()) return this
    val anyStore = firstOrNull { it.store == null } ?: ShoppingGroup(rows = emptyList())
    return filter { it.store != null } + anyStore.copy(rows = anyStore.rows + rows)
}

/**
 * The list with what is being set for foods ([settings], by food: always at home, always to buy, or null for the rule again)
 * laid over it, as the server is about to answer. Only the server knows the rule, so a food left to it stays where it is
 * until the answer.
 */
internal fun WeekShopping.withAlways(settings: Map<Long, ShoppingAlways?>): WeekShopping {
    if (settings.isEmpty()) return this
    val set = groups.map { group ->
        group.copy(rows = group.rows.map { row ->
            val food = row.foodId
            if (food == null || food !in settings) return@map row
            when (val always = settings[food]) {
                ShoppingAlways.AT_HOME -> row.copy(always = always, atHome = !row.checked, addedToBuy = false)
                ShoppingAlways.BUY -> row.copy(always = always, atHome = false, addedToBuy = false)
                null -> row.copy(always = null)
            }
        })
    }
    val named = seasonings.map { if (it.ingredientId in settings) it.copy(always = settings[it.ingredientId]) else it }
    val (bought, left) = named.partition { it.always == ShoppingAlways.BUY }
    return copy(groups = set.withAnyStoreRows(bought.map { it.asRow(ShopSection.SAUCES) }), seasonings = left)
}

/**
 * Whether the row's food can be set to always at home or always to buy (issue 784): not an own item, a line linked to no food,
 * nor a bought row no pick needs any more.
 */
internal val ShoppingRow.canSetAlways: Boolean get() = foodId != null && !noLongerNeeded

/** The row of the food [ingredientId], to buy or probably at home; null when the list has none that can be set ([canSetAlways]). */
internal fun WeekShopping.settable(ingredientId: Long): ShoppingRow? =
    (rowsToBuy + probablyAtHome).firstOrNull { it.foodId == ingredientId && it.canSetAlways }

/**
 * The text of a line linked to no food (issue 795), which a link to a food is made with: what its key `t:<text>` holds, as the
 * server compares texts, so that every line the row stands for is linked. Null for a row of a food, an own item and a bought
 * row no pick needs any more.
 */
internal val ShoppingRow.unlinkedText: String? get() = if (key.startsWith("t:") && !noLongerNeeded) key.removePrefix("t:") else null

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
internal val ShoppingGroup.toGet: Int get() = rows.count { !it.isDone }

/** How many different recipes the list is for: the picks, also one of which everything is probably at home. */
internal val WeekShopping.pickCount: Int get() = (rows.flatMap { it.recipes } + seasonings.flatMap { it.recipes }).toSet().size

/**
 * The list with [ticks] (checked or not, by row key) laid over its rows. A bought row no pick needs any more goes at once
 * when it is un-ticked, as the server takes it off, and a group left without rows goes with it. A tick of a row of which more
 * was needed says that the rest is bought too.
 */
internal fun WeekShopping.withTicks(ticks: Map<String, Boolean>): WeekShopping {
    if (ticks.isEmpty()) return this
    val ticked = groups.map { group ->
        group.copy(rows = group.rows.mapNotNull { row ->
            val tick = ticks[row.key]
            when {
                tick == null -> row
                row.noLongerNeeded && !tick -> null
                else -> row.copy(checked = tick, stillToBuy = null)
            }
        })
    }
    return copy(groups = ticked.filter { it.rows.isNotEmpty() })
}

/**
 * What this row of the list shows as it is ticked on [today] ([ShoppingCheck.Shown]), sent with every tick, at once or
 * later, for the server to remember in place of what the row has come to say since: the weight and pieces it says, and
 * what its offer saves, with the store of that offer when it saves anything.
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
