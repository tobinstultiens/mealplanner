package dev.tobins.mealplanner.app

import dev.tobins.mealplanner.api.Me
import dev.tobins.mealplanner.app.accounts.AccountShops
import kotlin.coroutines.cancellation.CancellationException

/**
 * What [App] asks of the server for its own sake, apart from the screens': who is logged in, the data's reference and the
 * account's stores that Settings shows. A plain class, made with the client ([server]), so that a test drives it without
 * drawing. Navigation, the session and the login stay in [App]: this only asks and answers.
 */
internal class AppState(
    private val server: AppServer,
    private val storage: SettingsStorage,
) {
    /** Who is logged in, or null when nobody is or the server does not say. */
    suspend fun account(loggedIn: Boolean): Me? {
        if (!loggedIn) return null
        return try {
            server.me()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /** What NEVO's values must be credited to, as the data says; null when the server does not say. */
    suspend fun nutritionSource(): String? = try {
        server.foodDataset().reference
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** The stores the account shops at, kept on this device and the server. */
    fun accountShops() = AccountShops(storage, server::shops, server::saveShops)
}
