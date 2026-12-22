package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.ShoppingPacks
import dev.tobins.mealplanner.api.ShoppingProduct
import dev.tobins.mealplanner.pricing.DealKind
import dev.tobins.mealplanner.pricing.Discounts
import dev.tobins.mealplanner.pricing.PackSize
import dev.tobins.mealplanner.server.prices.RegularPack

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
 * The packs of [size] that hold what is needed: by weight, a volume at the food's density, or by pieces for a need without
 * a weight whose every amount counts whole ones ([ShoppingNeed.allPieces]), with a unit ("8 stuks") or without. Null when
 * [size] is not of the need's kind, and for an amount known only in part.
 */
private fun ShoppingNeed.packsOf(size: String): ShoppingPacks? {
    val grams = totalGrams
    val ratio = if (grams != null) {
        PackSize.grams(size, ingredient?.gramsPerPiece, ingredient?.gramsPerMl)?.takeIf { it > 0 }?.let { grams / it }
    } else {
        PackSize.pieces(size)?.takeIf { it > 0 && allPieces }?.let { pieces / it }
    }
    return ratio?.let(PackSize::packsFor)?.let { ShoppingPacks(it, size) }
}
