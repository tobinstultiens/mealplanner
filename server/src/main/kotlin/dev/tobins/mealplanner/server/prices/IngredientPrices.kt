package dev.tobins.mealplanner.server.prices

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientPrice
import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.PricesState
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.planner.Pack
import dev.tobins.mealplanner.pricing.Discounts
import dev.tobins.mealplanner.pricing.PackSize
import dev.tobins.mealplanner.pricing.Pricing
import dev.tobins.mealplanner.server.ingredients.Catalogue
import dev.tobins.mealplanner.shopping.bestOffer
import java.time.LocalDate

/**
 * What one account's ingredients cost: their regular prices, looked up ([PriceLookup]) or set by hand, and the
 * offers on them with the share of the regular price each saves. The looked-up prices are shared by every account: a
 * price is stored per ingredient name, and each account's ingredient of that name uses it. A price per kg set by hand
 * on an account's ingredient wins over the looked-up one. Built once for the server; each function is given the
 * account's [Catalogue], and reads only through [stored], the [offers] and the [lookup].
 */
class IngredientPrices(private val stored: PriceStore, private val offers: WeeklyOffers, private val lookup: PriceLookup) {

    /** The prices for one account's catalogue. */
    fun state(ingredients: Catalogue): PricesState {
        val looked = stored.prices().associateBy { it.name.lowercase() }
        val all = ingredients.list().filter(::priceable)
        val prices = all.mapNotNull { i ->
            i.pricePerKg?.let { IngredientPrice(i.id, i.name, Store.AH, BY_HAND, eurosPerKg = it) }
                ?: looked[i.name.lowercase()]?.let {
                    IngredientPrice(i.id, i.name, Store.valueOf(it.store), it.product, it.packSize, it.packPrice, it.eurosPerKg)
                }
        }
        val priced = prices.mapTo(HashSet()) { it.ingredientId }
        return PricesState(
            prices = prices,
            unpriced = all.filter { it.id !in priced }.map { it.name },
            fetchedAt = stored.pricesFetchedAt(),
            refreshing = lookup.running,
        )
    }

    /** Euros per kg by the account's ingredient id. */
    fun perKg(ingredients: Catalogue): Map<Long, Double> {
        val looked = stored.prices().associate { it.name.lowercase() to it.eurosPerKg }
        return ingredients.list().mapNotNull { i -> (i.pricePerKg ?: looked[i.name.lowercase()])?.let { i.id to it } }.toMap()
    }

    /**
     * The pack of the regular price of each of the account's ingredients that does not [keeps] until next week
     * (fresh food, opened for a few days), by ingredient id: for the planner to prefer meals that use up what an
     * opened pack has left. Without a pack size in grams ([PackSize.grams]) an ingredient has no pack here, as
     * with a price set by hand: that is not a product's. A pack without a price is priced at the price per kg.
     */
    fun freshPacks(ingredients: Catalogue, keeps: Map<Long, Boolean>): Map<Long, Pack> {
        val looked = stored.prices().associateBy { it.name.lowercase() }
        return ingredients.list().mapNotNull { i ->
            if (i.pricePerKg != null || keeps[i.id] != false) return@mapNotNull null
            val row = looked[i.name.lowercase()] ?: return@mapNotNull null
            val grams = PackSize.grams(row.packSize, i.gramsPerPiece, i.gramsPerMl)?.takeIf { it > 0 } ?: return@mapNotNull null
            i.id to Pack(grams, row.packPrice ?: (grams * row.eurosPerKg / 1000))
        }.toMap()
    }

    /**
     * Where the store files the product priced for each ingredient name (lower case), for the
     * ingredient's shop section. Shared like the prices; names without a category are left out.
     */
    fun aisles(): Map<String, StoreAisle> = stored.prices().mapNotNull { row ->
        row.category?.let { row.name.lowercase() to StoreAisle(Store.valueOf(row.store), it, row.subCategory) }
    }.toMap()

    /**
     * The picture of the product each of the account's ingredients is priced with, by ingredient
     * id. Ingredients with a price set by hand are left out: that price is not the product's, and
     * a hand price often means the product found was the wrong one.
     */
    fun productImages(ingredients: Catalogue): Map<Long, String> {
        val images = stored.prices().mapNotNull { row -> row.imageUrl?.let { row.name.lowercase() to it } }.toMap()
        return ingredients.list().filter { it.pricePerKg == null }.mapNotNull { i -> images[i.name.lowercase()]?.let { i.id to it } }.toMap()
    }

    /**
     * Offers valid at some point between [from] and [until] for one account's ingredients, by
     * ingredient id, at every store; each with its [Offer.paidShare] against the ingredient's regular price.
     */
    fun offers(ingredients: Catalogue, from: LocalDate, until: LocalDate): Map<Long, List<Offer>> =
        offersWithShares(ingredients, perKg(ingredients), from, until)

    /**
     * One account's prices with the discounts of offers valid at some point between [from] and
     * [until], at the stores in [shops] only: an offer where the account never shops saves it nothing.
     */
    fun pricing(ingredients: Catalogue, from: LocalDate, until: LocalDate, shops: Set<Store> = Store.entries.toSet()): Pricing {
        val perKg = perKg(ingredients)
        val discounts = offersWithShares(ingredients, perKg, from, until).mapNotNull { (id, onOffer) ->
            bestOffer(onOffer.filter { it.store in shops })?.paidShare?.let { id to it }
        }.toMap()
        return Pricing(perKg, discounts)
    }

    private fun offersWithShares(ingredients: Catalogue, perKg: Map<Long, Double>, from: LocalDate, until: LocalDate): Map<Long, List<Offer>> {
        val byId = ingredients.list().associateBy { it.id }
        return offers.byIngredient(from, until, ingredients.matchTerms()).mapValues { (id, onOffer) ->
            val ingredient = byId[id]
            onOffer.map { offer -> offer.copy(paidShare = ingredient?.let { paidShare(offer, it, perKg[id]) }) }
        }
    }

    /**
     * The share of the regular price paid with [offer] ([Discounts.factor]). Deals stated as a price
     * are compared with a pack of the offer's size at [perKg], the ingredient's regular price.
     */
    private fun paidShare(offer: Offer, ingredient: Ingredient, perKg: Double?): Double? {
        val packGrams = PackSize.grams(offer.packSize ?: offer.title, ingredient.gramsPerPiece, ingredient.gramsPerMl)
        val regularPack = perKg?.let { price -> packGrams?.let { price * it / 1000 } }
        return Discounts.factor(offer, regularPack)
    }

    /** Ingredients worth a price: not negligible, and not tap water or salt. */
    private fun priceable(ingredient: Ingredient) = !ingredient.negligible && ingredient.name !in PriceLookup.FREE

    private companion object {
        const val BY_HAND = "Set by hand"
    }
}
