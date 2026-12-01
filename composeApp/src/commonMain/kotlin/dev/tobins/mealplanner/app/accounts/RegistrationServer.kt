package dev.tobins.mealplanner.app.accounts

import dev.tobins.mealplanner.api.RegistrationReceipt
import dev.tobins.mealplanner.api.RegistrationRequest
import dev.tobins.mealplanner.api.RegistrationStatus
import dev.tobins.mealplanner.app.ApiClient

/**
 * What asking for an account needs of the server, both made without a login: whether it takes requests ([registrationOpen])
 * and sending one ([registrationOutcome]). Like the [ApiClient] calls they stand for, they throw when the call fails.
 */
internal interface RegistrationServer {
    suspend fun registrationStatus(): RegistrationStatus

    suspend fun register(request: RegistrationRequest): RegistrationReceipt
}

/** The registration's server: the calls of `AccountsCalls.kt` on this client, which needs no login. */
internal fun ApiClient.registrationServer(): RegistrationServer {
    val api = this
    return object : RegistrationServer {
        override suspend fun registrationStatus() = api.registrationStatus()
        override suspend fun register(request: RegistrationRequest) = api.register(request)
    }
}
