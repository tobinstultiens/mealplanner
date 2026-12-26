package dev.tobins.mealplanner.app.shopping

import dev.tobins.mealplanner.api.ShoppingGroup
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.formatEuro
import dev.tobins.mealplanner.app.ui.shortName
import dev.tobins.mealplanner.pricing.DealTerms
import dev.tobins.mealplanner.pricing.PackSize
import dev.tobins.mealplanner.shopping.saysPiecesAlone
import kotlin.math.roundToLong

// What the shopping will cost (issue 787): what a row says of its price, and the sums of the rows shown. The app adds them up
// itself, as it moves rows (a food to or from "Probably at home") before the server answers.

/**
 * What rows to buy cost together: [euros], null when none of them has a price; [about] when one of the prices is; and how many
 * have no price ([unpriced]), which [euros] is without.
 */
internal data class PriceSum(val euros: Double?, val about: Boolean, val unpriced: Int)

/**
 * What the row adds to the sums: its price, else that of the product taken for it, which the row's line says. The latter is all
 * there is of a row that comes from "Probably at home", until the server answers.
 */
private val ShoppingRow.cost: Double? get() = price ?: product?.price

private val ShoppingRow.costIsAbout: Boolean get() = if (price != null) priceAbout else product?.packs == null

/** The sum of the rows to buy among these, ticked or not. A bought row no pick needs any more costs nothing now, so it is not one without a price. */
private fun List<ShoppingRow>.priceSum(): PriceSum {
    val (priced, unpriced) = filter { it.isToBuy && !it.noLongerNeeded }.partition { it.cost != null }
    return PriceSum(
        // In cents, so that it is what the shown amounts add up to.
        priced.takeIf { it.isNotEmpty() }?.let { rows -> rows.sumOf { ((it.cost ?: 0.0) * 100).roundToLong() } / 100.0 },
        about = priced.any { it.costIsAbout },
        unpriced = unpriced.size,
    )
}

/** What the list costs as far as that is known; null when no row to buy says a price, as in a list of a server from before prices. */
internal val WeekShopping.priceToBuy: PriceSum? get() = if (rowsToBuy.any { it.price != null }) rows.priceSum() else null

/** What the group's rows to buy cost; to be said only where the list has a [WeekShopping.priceToBuy]. */
internal val ShoppingGroup.priceToBuy: PriceSum get() = rows.priceSum()

/**
 * Whether the row's price has its offer in it: not when fewer packs are to pick up than the deal asks, nor, for a deal of
 * several packs, when the row says none, as the server then counts the regular price. The server's saving goes by the weight
 * alone, so such a row says one all the same. True without a price, as there is then nothing to contradict.
 */
internal val ShoppingRow.dealIsInPrice: Boolean
    get() {
        val deal = offer?.takeIf { price != null } ?: return true
        // Loose pieces with a weight are priced by it, unless the pack is one piece.
        val packs = pickUp?.takeUnless { saysPiecesAlone() && grams != null && PackSize.pieces(it.size) != 1 }
        return DealTerms.of(deal).packs <= (packs?.count ?: 1)
    }

/** `€6.57`, `about €3.20`. */
private fun euroText(euros: Double, about: Boolean, strings: Strings): String =
    formatEuro(euros, strings.locale).let { if (about) strings(ShoppingMsg.PRICE_ABOUT, it) else it }.replace(' ', '\u00A0')

/**
 * `€6.57`, `about €3.20`, or `€7.98 in all` of a ticked row that needs more: that is what its whole need costs, while its title
 * says the rest. Null without a price.
 */
internal fun ShoppingRow.priceText(strings: Strings): String? {
    val euros = euroText(price ?: return null, priceAbout, strings)
    return if (stillToBuy != null) strings(ShoppingMsg.PRICE_WHOLE, euros) else euros
}

/** `at AH`: whose price the row says, where that is not the store of its group, [groupStore] (null for "Any store"). */
internal fun ShoppingRow.priceStoreText(groupStore: Store?, strings: Strings): String? =
    priceStore?.takeIf { price != null && it != groupStore }?.let { strings(ShoppingMsg.PRICE_AT, it.shortName()).replace(' ', '\u00A0') }

/** `€24.15`, `about €24.15`; null when no row has a price. */
internal fun PriceSum.euroText(strings: Strings): String? = euros?.let { euroText(it, about, strings) }

/** `3 without a price`; null when every row has one. */
internal fun PriceSum.unpricedText(strings: Strings): String? = unpriced.takeIf { it > 0 }?.let { strings(ShoppingMsg.UNPRICED, it).replace(' ', '\u00A0') }

/** `€24.15 + 3 without a price`: the sum, and that it is not the whole bill. */
internal fun PriceSum.text(strings: Strings): String = listOfNotNull(euroText(strings), unpricedText(strings)).joinToString(" +\u00A0")

/** [text] as a screen reader says it, which would add the count to the sum. */
internal fun PriceSum.spoken(strings: Strings): String {
    val costs = euroText(strings)?.let { strings(ShoppingMsg.PRICE_SPOKEN, it) }
    val without = unpricedText(strings)
    return if (costs != null && without != null) strings(ShoppingMsg.PRICE_WITHOUT_SPOKEN, costs, without) else costs ?: without.orEmpty()
}
