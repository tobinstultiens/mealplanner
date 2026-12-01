package dev.tobins.mealplanner.app.prices

import dev.tobins.mealplanner.api.OffersState
import dev.tobins.mealplanner.app.ApiClient

/**
 * What the offers screen asks of the server, so that [OffersScreenState] is tested with a server that answers what a test
 * says. Like the [ApiClient] calls they stand for, they throw when the call fails; the state turns that into what the
 * screen shows.
 */
internal interface OffersServer {
    suspend fun offers(date: String): OffersState

    suspend fun refreshOffers(): OffersState
}

/** The offers screen's server: the calls of `PricesCalls.kt` on this client. */
internal fun ApiClient.offersServer(): OffersServer {
    val api = this
    return object : OffersServer {
        override suspend fun offers(date: String) = api.offers(date)
        override suspend fun refreshOffers() = api.refreshOffers()
    }
}
