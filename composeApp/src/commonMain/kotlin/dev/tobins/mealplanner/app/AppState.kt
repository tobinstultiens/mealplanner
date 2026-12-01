package dev.tobins.mealplanner.app

import dev.tobins.mealplanner.api.Me
import dev.tobins.mealplanner.api.RegistrationReceipt
import dev.tobins.mealplanner.api.RegistrationRequest
import dev.tobins.mealplanner.api.ShoppingAdvice
import dev.tobins.mealplanner.app.accounts.AccountShops
import dev.tobins.mealplanner.app.accounts.registrationOpen
import kotlin.coroutines.cancellation.CancellationException

/**
 * What [App] asks of the server for its own sake, apart from the screens': who is logged in, whether the login screen offers
 * the form to ask for an account, the data's reference and the account's stores and advice that Settings shows. A plain
 * class, made with the client ([server]) and the one without a login ([publicServer], which asks about registration), so
 * that a test drives it without drawing. Navigation, the session and the login stay in [App]: this only asks and answers.
 */
internal class AppState(
    private val server: AppServer,
    private val publicServer: AppServer,
    private val storage: SettingsStorage,
) {
    /**
     * Who is logged in, or null when nobody is or the server does not say. The owner's right to decide on requests is also
     * kept in [storage]: the background check cannot ask the server who this is.
     */
    suspend fun account(loggedIn: Boolean): Me? {
        if (!loggedIn) return null
        val me = try {
            server.me()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        me?.let { storage.saveApprovesRequests(it.approvesRequests) }
        return me
    }

    /** What NEVO's values must be credited to, as the data says; null when the server does not say. */
    suspend fun nutritionSource(): String? = try {
        server.foodDataset().reference
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** Whether the server takes requests for an account; any failure means no (see [registrationOpen]). */
    suspend fun takesRequests(): Boolean = registrationOpen(publicServer)

    /** Asks for an account, without a login; a refusal is thrown as any failed call is. */
    suspend fun requestAccount(request: RegistrationRequest): RegistrationReceipt = publicServer.register(request)

    /** The stores the account shops at, kept on this device and the server. */
    fun accountShops() = AccountShops(storage, server::shops, server::saveShops)

    /** The account's advice on buying ahead and stocking up, for Settings. */
    suspend fun loadAdvice(): ShoppingAdvice = server.shoppingAdvice()

    /** Saves the advice and answers what the server keeps. */
    suspend fun saveAdvice(advice: ShoppingAdvice): ShoppingAdvice = server.saveShoppingAdvice(advice)
}
