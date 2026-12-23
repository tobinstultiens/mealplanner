package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.ShoppingPacks
import dev.tobins.mealplanner.api.ShoppingProduct
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.pricing.DealKind
import dev.tobins.mealplanner.pricing.Discounts
import dev.tobins.mealplanner.pricing.PackSize
import dev.tobins.mealplanner.server.prices.RegularPack
import dev.tobins.mealplanner.shopping.MILLILITRES

/**
 * What to pick up for what the picks need of [need] (issue 783): packs of the [product] taken for the food, and of no
 * other once one is taken; else of the pack the [offer] on the row names; else of the [regular] price's product. Under
 * an offer that names no one size, the regular price's pack is said only at the offer's own store, where it is one that
 * can be taken. Null when there is no such pack or it can't be compared with the amount, when the offer is a price by
 * weight, and for an amount that is not known whole: the pack is of the food, and part of the need would be left out.
 */
internal fun packsToPickUp(need: ShoppingNeed, product: ShoppingProduct?, offer: Offer?, regular: RegularPack?): ShoppingPacks? {
    if (product != null) {
        val size = product.packSize?.takeIf { it.isNotBlank() } ?: return null
        return product.packs?.let { ShoppingPacks(it, size) }
    }
    if (offer != null) {
        if (Discounts.kind(offer.deal, offer.price) is DealKind.PricePerKg) return null
        val named = listOfNotNull(offer.packSize, offer.title).firstOrNull { PackSize.grams(it) != null || PackSize.pieces(it) != null }
        PackSize.written(named)?.let { return need.packsOf(it) }
        if (regular?.store != offer.store) return null
    }
    val size = regular?.size?.trim()?.takeIf { PackSize.written(it) != null } ?: return null
    return need.packsOf(size)
}

/**
 * What [need] takes of a pack of [size] that is a volume ([ShoppingRow.neededMillilitres]); null for another pack and for
 * what is asked for by weight. Exact where every amount measures by volume; else the whole weight at the density the packs
 * were counted with, the [taken] product's or the food's (1 g/ml without one), so that need and packs agree.
 */
internal fun millilitresNeeded(need: ShoppingNeed, taken: ChosenProduct?, size: String?): Double? {
    val volume = size?.takeIf { PackSize.isVolume(it) && !need.askedByWeight } ?: return null
    need.measure?.takeIf { it.unit == MILLILITRES && !it.asWritten }?.let { return it.amount }
    val grams = need.totalGrams ?: return null
    val packMl = PackSize.millilitres(volume) ?: return null
    val ingredient = need.ingredient
    val packGrams = taken?.packGrams(ingredient) ?: PackSize.grams(volume, ingredient?.gramsPerPiece, ingredient?.gramsPerMl)
    return packGrams?.takeIf { it > 0 }?.let { grams / it * packMl }
}

/**
 * The packs of [size] that hold what is needed: by weight, a volume at the food's density, or by pieces for a need without
 * a weight whose every amount counts whole ones or containers ([ShoppingNeed.countsPacks]), with a unit ("8 stuks") or without. Null when
 * [size] is not of the need's kind, and for an amount known only in part.
 */
private fun ShoppingNeed.packsOf(size: String): ShoppingPacks? {
    val grams = totalGrams
    val ratio = if (grams != null) {
        PackSize.grams(size, ingredient?.gramsPerPiece, ingredient?.gramsPerMl)?.takeIf { it > 0 }?.let { grams / it }
    } else {
        PackSize.pieces(size)?.takeIf { it > 0 && countsPacks }?.let { pieces / it }
    }
    return ratio?.let(PackSize::packsFor)?.let { ShoppingPacks(it, size) }
}
