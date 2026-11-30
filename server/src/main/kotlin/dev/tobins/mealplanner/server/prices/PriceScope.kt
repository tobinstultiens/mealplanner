package dev.tobins.mealplanner.server.prices

import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.ingredients.NevoFoods
import dev.tobins.mealplanner.server.prices.offers.OfferSource

/**
 * The shared prices: their store ([PriceStore]) and the classes with their rules, built together as they call each
 * other. Unlike the other scopes it is built once for the server, as the offers, the regular prices and the price
 * history belong to no account; every account's prices and offers are worked out from them with its own catalogue
 * ([IngredientPrices]). What an account said is not its ingredient is its own ([ExcludedOffers], built in
 * `UserScope`). See docs/architecture.md for what each class does.
 */
class PriceScope(db: Database, offerSources: List<OfferSource>, priceSource: PriceSource?, foods: NevoFoods) {
    private val store = PriceStore(db)
    val history = PriceHistory(store)
    val offers = WeeklyOffers(store, history, offerSources)
    val lookup = PriceLookup(store, history, priceSource, foods)
    val prices = IngredientPrices(store, offers, lookup)
}
