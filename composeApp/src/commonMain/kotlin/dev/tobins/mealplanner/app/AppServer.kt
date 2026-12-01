package dev.tobins.mealplanner.app

import dev.tobins.mealplanner.api.FoodDataset
import dev.tobins.mealplanner.api.Me
import dev.tobins.mealplanner.api.RegistrationReceipt
import dev.tobins.mealplanner.api.RegistrationRequest
import dev.tobins.mealplanner.api.RegistrationStatus
import dev.tobins.mealplanner.api.ShoppingAdvice
import dev.tobins.mealplanner.api.ShopsSetting
import dev.tobins.mealplanner.app.accounts.RegistrationServer
import dev.tobins.mealplanner.app.accounts.me
import dev.tobins.mealplanner.app.accounts.register
import dev.tobins.mealplanner.app.accounts.registrationStatus
import dev.tobins.mealplanner.app.accounts.saveShops
import dev.tobins.mealplanner.app.accounts.shops
import dev.tobins.mealplanner.app.ingredients.foodDataset
import dev.tobins.mealplanner.app.shopping.saveShoppingAdvice
import dev.tobins.mealplanner.app.shopping.shoppingAdvice

/**
 * What the app's shell asks of the server, so that [AppState] is tested with a server that answers what a test says: who
 * is logged in, the data's reference, the account's stores and advice, and (without a login, as [RegistrationServer]) asking
 * for an account. Like the [ApiClient] calls they stand for, they throw when the call fails; the state turns that into
 * what the shell shows. The server owns the client it was made from: [close] ends it.
 */
internal interface AppServer : RegistrationServer {
    suspend fun me(): Me

    suspend fun foodDataset(): FoodDataset

    suspend fun shops(): ShopsSetting

    suspend fun saveShops(setting: ShopsSetting): ShopsSetting

    suspend fun shoppingAdvice(): ShoppingAdvice

    suspend fun saveShoppingAdvice(advice: ShoppingAdvice): ShoppingAdvice

    fun close()
}

/** The shell's server: the calls of `AccountsCalls.kt`, `IngredientsCalls.kt` and `ShoppingCalls.kt` on this client. */
internal fun ApiClient.appServer(): AppServer {
    val api = this
    return object : AppServer {
        override suspend fun me() = api.me()
        override suspend fun foodDataset() = api.foodDataset()
        override suspend fun shops() = api.shops()
        override suspend fun saveShops(setting: ShopsSetting) = api.saveShops(setting)
        override suspend fun shoppingAdvice() = api.shoppingAdvice()
        override suspend fun saveShoppingAdvice(advice: ShoppingAdvice) = api.saveShoppingAdvice(advice)
        override suspend fun registrationStatus(): RegistrationStatus = api.registrationStatus()
        override suspend fun register(request: RegistrationRequest): RegistrationReceipt = api.register(request)
        override fun close() = api.close()
    }
}
