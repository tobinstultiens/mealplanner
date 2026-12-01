package dev.tobins.mealplanner.app.accounts

import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.ProfileState
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.profile
import dev.tobins.mealplanner.app.saveProfile

/**
 * What the profile screen asks of the server, so that [ProfileScreenState] is tested with a server that answers what a test
 * says. Like the [ApiClient] calls they stand for, they throw when the call fails; the state turns that into what the
 * screen shows.
 */
internal interface ProfileServer {
    suspend fun profile(): ProfileState

    suspend fun saveProfile(profile: Profile): ProfileState
}

/** The profile screen's server: the calls of `SharedApiCalls.kt` on this client. */
internal fun ApiClient.profileServer(): ProfileServer {
    val api = this
    return object : ProfileServer {
        override suspend fun profile() = api.profile()
        override suspend fun saveProfile(profile: Profile) = api.saveProfile(profile)
    }
}
