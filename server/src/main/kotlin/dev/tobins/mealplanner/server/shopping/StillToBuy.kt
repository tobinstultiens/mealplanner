package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.ShoppingMeasure
import dev.tobins.mealplanner.api.ShoppingPacks
import dev.tobins.mealplanner.api.ShoppingRest
import dev.tobins.mealplanner.shopping.MILLILITRES
import dev.tobins.mealplanner.shopping.ShopSection
import dev.tobins.mealplanner.shopping.roundedUpGrams
import dev.tobins.mealplanner.shopping.wholePieces

// What is still to buy of a ticked row whose need has grown (issue 816). A tick remembers the need of its moment
// ([Tick.grams], [Tick.pieces]), while one takes what the row said: packs, whole pieces, a weight rounded up. So both needs
// are said as the row says them now, and the difference is what is left to buy.

/** A weight or volume that grew by less than this share of the need asks for nothing: nobody goes back for 20 g of a kilo. */
private const val ROUNDING = 0.05

/**
 * What is still to buy of [need], ticked off with what [tick] remembers; null when that covers it, or when the two can't be
 * compared. The amounts go by the same order as the app's words of a row: packs, but for loose fruit and vegetables counted
 * in pieces without a product taken for them ([takesProduct]); a count; a drink's volume; a weight.
 *
 * [packs] counts the packs of an amount of the food, of the pack the row has now: a tick does not keep the pack that was
 * bought, so one that has changed since (another offer, another product) is taken to have been this one.
 */
internal fun stillToBuy(need: ShoppingNeed, tick: Tick, takesProduct: Boolean, packs: (ShoppingNeed) -> ShoppingPacks?): ShoppingRest? {
    val share = need.shareIn(tick) ?: return need.restInPart(tick)
    if (share >= 1) return null
    val bought = need * share
    val pack = if (need.section == ShopSection.FRUIT_VEG && need.allPieces && !takesProduct) null else packs(need)
    val measure = need.measure
    val drunk = measure?.takeIf { it.drink }
    val weighed = !need.allPieces && !need.countsPacks && measure?.isCount != true
    return when {
        weighed && share > 1 - ROUNDING -> null
        pack != null -> packs(bought)?.let { rest(pack.count, it.count) }?.let { ShoppingRest(pickUp = pack.copy(count = it)) }
        need.allPieces -> rest(wholePieces(need.pieces), wholePieces(bought.pieces))?.let {
            ShoppingRest(pieces = it.toDouble(), grams = if (need.askedByWeight) need.totalGrams?.minus(bought.grams) else null)
        }
        measure != null && measure.isCount ->
            rest(wholePieces(measure.amount), wholePieces(measure.amount * share))?.let { ShoppingRest(measure = measure.copy(amount = it.toDouble())) }
        drunk != null -> rest(drunk.amount, drunk.amount * share)?.let { ShoppingRest(measure = drunk.copy(amount = it)) }
        else -> need.totalGrams?.let { rest(it, bought.grams) }?.let { ShoppingRest(grams = it) }
    }
}

private val ShoppingMeasure.isCount: Boolean get() = asWritten || unit != MILLILITRES

private fun rest(now: Int, bought: Int): Int? = (now - bought).takeIf { it > 0 }

/** The weight or volume left of [now] once the amount the row said for [bought], rounded up, was picked up; null for a rounding. */
private fun rest(now: Double, bought: Double): Double? = (now - roundedUpGrams(bought)).takeIf { it > now * ROUNDING }

/**
 * How much of this need [tick] remembers as bought, 1 for all of it: by weight, else by the count of a need that is all
 * counts. Null when the two have neither in common.
 */
private fun ShoppingNeed.shareIn(tick: Tick): Double? {
    val now = totalGrams
    val counted = pieces.takeIf { it > 0 && (countsPacks || measure?.isCount == true) }
    return when {
        now != null && tick.grams != null -> tick.grams / now
        counted != null && tick.pieces != null -> tick.pieces / counted
        else -> null
    }
}

/**
 * [stillToBuy] for a need of which a part has no weight ("200 g + 1 bag"): the weight that is known, when only that grew.
 * When the counts grew it is said without an amount, as the tick does not say what its pieces were pieces of.
 */
private fun ShoppingNeed.restInPart(tick: Tick): ShoppingRest? {
    if (totalGrams != null || (tick.grams == null && tick.pieces == null)) return null
    if (pieces > 0 && wholePieces(pieces) > (tick.pieces?.let(::wholePieces) ?: 0)) return ShoppingRest()
    return knownGrams?.let { rest(it, tick.grams ?: 0.0) }?.let { ShoppingRest(grams = it) }
}
