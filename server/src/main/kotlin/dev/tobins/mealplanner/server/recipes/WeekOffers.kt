package dev.tobins.mealplanner.server.recipes

import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.pricing.Pricing
import dev.tobins.mealplanner.server.ingredients.Catalogue
import dev.tobins.mealplanner.server.prices.IngredientPrices
import dev.tobins.mealplanner.shopping.bestOffer
import java.time.LocalDate

/**
 * A week's prices with the offers of some stores ([prices]), those offers by ingredient id ([offers]), and the best one of
 * each ingredient on offer ([best]): what a recipe costs that week, and which offers it uses ([usedBy]). The planning screen's suggestions,
 * the week's picks ([Picks]) and my recipes ranked by the week's offers ([RecipeServings]) count with these same rules.
 */
class WeekOffers(val prices: Pricing, val offers: Map<Long, List<Offer>>) {
    /** The best offer ([bestOffer]) of each ingredient, by ingredient id; one without any is left out. */
    val best: Map<Long, Offer> = offers.mapNotNull { (id, onOffer) -> bestOffer(onOffer)?.let { id to it } }.toMap()

    /**
     * The offers [recipe] uses, each with what it alone takes off a serving, the largest saving first. One that saves less
     * than a cent, such as one whose deal can't be read, is left out: it is no reason to cook the recipe.
     */
    fun usedBy(recipe: RecipeLines): List<OfferUsed> =
        recipe.lines.mapNotNull { it.second?.id }.distinct().mapNotNull { id ->
            val offer = best[id] ?: return@mapNotNull null
            val alone = Pricing(prices.perKg, prices.discounts.filterKeys { it == id }).cost(recipe.lines, recipe.servings)
            OfferUsed(id, offer, alone?.let { it.perServing - it.perServingWithOffers })
        }.filter { (it.savingPerServing ?: LEAST_SAVING) >= LEAST_SAVING }.sortedByDescending { it.savingPerServing ?: 0.0 }

    companion object {
        val NONE = WeekOffers(Pricing.NONE, emptyMap())

        /** Euros a serving an offer must save to be named with a recipe. */
        private const val LEAST_SAVING = 0.01

        /** The days of a week, its first one too. */
        private const val DAYS = 7L

        /** The week starting [start] of the account whose catalogue is [ingredients], with the offers of [stores] only. */
        fun of(prices: IngredientPrices, ingredients: Catalogue, start: LocalDate, stores: Set<Store>): WeekOffers {
            val until = start.plusDays(DAYS - 1)
            val offers = prices.offers(ingredients, start, until).mapValues { (_, onOffer) -> onOffer.filter { it.store in stores } }
            return WeekOffers(prices.pricing(ingredients, start, until, stores), offers)
        }
    }
}

/** An offer a recipe uses: the best one of its ingredient [ingredientId], and what it alone takes off a serving; null when unknown. */
class OfferUsed(val ingredientId: Long, val offer: Offer, val savingPerServing: Double?)
