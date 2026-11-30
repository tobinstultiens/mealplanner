package dev.tobins.mealplanner.server.prices

import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.ingredients.FoodStore
import dev.tobins.mealplanner.server.ingredients.NevoFoods
import dev.tobins.mealplanner.server.prices.offers.OfferSource

/**
 * The shared offers as the server builds them ([PriceScope]), fetched from [sources], for a test that fetches or reads
 * offers and needs no regular prices.
 */
fun sharedOffers(db: Database, sources: List<OfferSource>): WeeklyOffers = PriceScope(db, sources, null, NevoFoods(FoodStore(db))).offers
