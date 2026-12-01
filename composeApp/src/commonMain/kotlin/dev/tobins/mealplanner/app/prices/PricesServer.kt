package dev.tobins.mealplanner.app.prices

import dev.tobins.mealplanner.api.PricesState
import dev.tobins.mealplanner.app.ApiClient

/**
 * What the regular prices screen asks of the server, so that [PricesScreenState] is tested with a server that answers what
 * a test says. Like the [ApiClient] calls they stand for, they throw when the call fails; the state turns that into what the
 * screen shows.
 */
internal interface PricesServer {
    suspend fun prices(): PricesState

    suspend fun refreshPrices(): PricesState
}

/** The prices screen's server: the calls of `PricesCalls.kt` on this client. */
internal fun ApiClient.pricesServer(): PricesServer {
    val api = this
    return object : PricesServer {
        override suspend fun prices() = api.prices()
        override suspend fun refreshPrices() = api.refreshPrices()
    }
}
