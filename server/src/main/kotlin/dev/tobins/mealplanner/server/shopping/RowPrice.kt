package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.ShoppingPacks
import dev.tobins.mealplanner.api.ShoppingProduct
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.pricing.DealKind
import dev.tobins.mealplanner.pricing.DealTerms
import dev.tobins.mealplanner.pricing.PackSize
import dev.tobins.mealplanner.server.prices.RegularPack
import dev.tobins.mealplanner.shopping.ShopSection
import kotlin.math.roundToLong

// What a row of the list costs (issue 787), by stored prices only: no store is asked. A price is never made up, so a row
// without one to go by has none.

/**
 * [euros] in whole cents, at [store]'s price (null for a price set by hand, which is no store's); [about] when it is not of
 * the packs one takes home ([dev.tobins.mealplanner.api.ShoppingRow.priceAbout]).
 */
internal data class RowPrice(val euros: Double, val store: Store?, val about: Boolean = false)

/**
 * What [need] costs. A taken [product] says it itself. Else it is the packs to [pickUp] at the [offer] on the row or at the
 * food's regular price ([regular]'s pack, else [perKg] euros a kilo), and without packs the weight. Loose fruit and
 * vegetables counted bare are not bought by the pack unless the pack is one piece, as the list says their pieces alone, so
 * those go by their weight where that is known.
 */
internal fun priceOf(
    need: ShoppingNeed,
    product: ShoppingProduct?,
    offer: Offer?,
    pickUp: ShoppingPacks?,
    regular: RegularPack?,
    perKg: Double?,
): RowPrice? {
    if (product != null) return product.price?.let { RowPrice(cents(it), product.store, about = product.packs == null) }
    val loose = need.section == ShopSection.FRUIT_VEG && need.allPieces
    val byWeight = need.totalGrams != null && perKg != null
    val packs = pickUp?.takeUnless { loose && byWeight && PackSize.pieces(it.size) != 1 }
    val prices = FoodPrices(need, regular, perKg)
    val price = if (offer == null) prices.regular(packs) else prices.onOffer(offer, packs)
    return price?.let { it.copy(euros = cents(it.euros)) }
}

/** The sum of rows' prices, added in cents so that it is what the shown amounts add up to; null without any. */
internal fun sumOfPrices(euros: List<Double>): Double? =
    euros.takeIf { it.isNotEmpty() }?.let { list -> list.sumOf { (it * CENTS).roundToLong() } / CENTS }

private fun cents(euros: Double): Double = (euros * CENTS).roundToLong() / CENTS

private const val CENTS = 100.0

/** What the food of [need] costs, by its [regular] price's pack and its price per kilo [perKg]; amounts here are not rounded. */
private class FoodPrices(private val need: ShoppingNeed, private val regular: RegularPack?, private val perKg: Double?) {
    /** The regular price of [packs], or of the weight needed without any. */
    fun regular(packs: ShoppingPacks?): RowPrice? {
        if (packs == null) return need.totalGrams?.let { ofWeight(it) }
        val one = pack(packs.size) ?: return need.totalGrams?.let { ofWeight(it) }
        return one.copy(euros = one.euros * packs.count)
    }

    /**
     * The price with [offer], by the same reading of its deal as the price history's ([DealTerms]). The packs the deal
     * covers (two of three at "2 voor 5,00") cost the deal's price, and the others the regular one of the offer's store.
     * Fewer packs than the deal asks cost the regular price. Without packs only a deal by weight, or one that a single
     * pack meets, can be counted: the latter as the share of the regular price that the row's saving goes by.
     */
    fun onOffer(offer: Offer, packs: ShoppingPacks?): RowPrice? {
        val terms = DealTerms.of(offer)
        val kind = terms.kind
        if (kind is DealKind.PricePerKg) {
            return need.totalGrams?.let { RowPrice(it / 1000 * kind.euros, offer.store, about = true) } ?: regular(packs)
        }
        if (packs == null) {
            val full = regular(null) ?: return null
            val share = offer.paidShare.takeIf { terms.packs == 1 } ?: return full
            return full.copy(euros = full.euros * share)
        }
        val covered = packs.count - packs.count % terms.packs
        val before = offer.originalPrice?.takeIf { it > 0 }?.let { RowPrice(it, offer.store) } ?: pack(packs.size)
        // A percentage of a price the store does not give is taken off the food's regular price.
        val atDeal = terms.eurosPerPack?.let { RowPrice(it, offer.store) }
            ?: before?.let { price -> offer.paidShare?.let { price.copy(euros = price.euros * it) } }
        if (covered == 0 || atDeal == null) return before?.let { it.copy(euros = it.euros * packs.count) }
        val rest = packs.count - covered
        if (rest == 0) return atDeal.copy(euros = atDeal.euros * covered)
        if (before == null) return null
        return RowPrice(
            atDeal.euros * covered + before.euros * rest,
            store = if (before.store == offer.store) atDeal.store else before.store,
            about = atDeal.about || before.about,
        )
    }

    /**
     * The regular price of one pack of [size]: that of the regular price's product when its pack is as large, else the
     * pack's weight at the price per kilo, which is only about what it costs.
     */
    private fun pack(size: String): RowPrice? {
        val own = regular?.euros?.takeIf { regular.size != null && sameSize(regular.size, size) }
        if (own != null) return RowPrice(own, regular?.store)
        return grams(size)?.let { ofWeight(it) }
    }

    /** [grams] at the price per kilo, which is the looked-up price's store's, or no store's when set by hand. */
    private fun ofWeight(grams: Double): RowPrice? = perKg?.let { RowPrice(grams / 1000 * it, regular?.store, about = true) }

    private fun sameSize(one: String, other: String): Boolean {
        val weight = grams(one)
        if (weight != null) return weight == grams(other)
        val pieces = PackSize.pieces(one)
        return pieces != null && pieces == PackSize.pieces(other)
    }

    private fun grams(size: String): Double? =
        PackSize.grams(size, need.ingredient?.gramsPerPiece, need.ingredient?.gramsPerMl)?.takeIf { it > 0 }
}
