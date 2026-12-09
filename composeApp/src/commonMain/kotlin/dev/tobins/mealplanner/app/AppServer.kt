package dev.tobins.mealplanner.app

import dev.tobins.mealplanner.api.FoodDataset
import dev.tobins.mealplanner.api.Me
import dev.tobins.mealplanner.api.ShopsSetting
import dev.tobins.mealplanner.app.accounts.me
import dev.tobins.mealplanner.app.accounts.saveShops
import dev.tobins.mealplanner.app.accounts.shops
import dev.tobins.mealplanner.app.ingredients.foodDataset

/**
 * What the app's shell asks of the server, so that [AppState] is tested with a server that answers what a test says: who
 * is logged in, the data's reference and the account's stores. Like the [ApiClient] calls they stand for, they throw when
 * the call fails; the state turns that into what the shell shows. The server owns the client it was made from: [close] ends it.
 */
internal interface AppServer {
    suspend fun me(): Me

    suspend fun foodDataset(): FoodDataset

    suspend fun shops(): ShopsSetting

    suspend fun saveShops(setting: ShopsSetting): ShopsSetting

    fun close()
}

/** The shell's server: the calls of `AccountsCalls.kt` and `IngredientsCalls.kt` on this client. */
internal fun ApiClient.appServer(): AppServer {
    val api = this
    return object : AppServer {
        override suspend fun me() = api.me()
        override suspend fun foodDataset() = api.foodDataset()
        override suspend fun shops() = api.shops()
        override suspend fun saveShops(setting: ShopsSetting) = api.saveShops(setting)
        override fun close() = api.close()
    }
}
