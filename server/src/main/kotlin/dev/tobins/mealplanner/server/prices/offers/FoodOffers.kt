package dev.tobins.mealplanner.server.prices.offers

import dev.tobins.mealplanner.api.Offer

/**
 * Whether an offer is on food or drink, by the category its store gives it (issue 593). AH and Lidl keep out most of
 * what is no food when they are fetched (their own sections and tile categories); Jumbo's page lists everything, by
 * aisle, and the few categories that slip through at the other two are named here as well. An offer whose store gave
 * no category (a row stored before the category was read) counts as food: it is on the list until the next fetch gives
 * it one, which is better than an empty list.
 *
 * Only the ranked list for a chat assistant asks ([dev.tobins.mealplanner.server.prices.OffersBySaving]); every other
 * list of offers still shows all of them.
 */
object FoodOffers {
    /** Categories of cleaning, personal care, baby, pet, household and the like, as AH, Jumbo and Lidl name them. */
    private val nonFood = setOf(
        // AH
        "Drogisterij", "Huishouden", "Baby en kind", "Gezondheid en sport", "Koken, tafelen, vrije tijd", "AH Voordeelshop", "Huisdier",
        // Jumbo ("Overig" is its liquor shop: drink)
        "Drogisterij en gezondheid", "Huishouden en dieren", "Non-food en HEMA",
        // Lidl
        "Toiletpapier",
    )

    fun isFood(offer: Offer): Boolean = offer.category !in nonFood
}
