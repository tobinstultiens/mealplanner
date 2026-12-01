package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.CookingRepoSetting
import dev.tobins.mealplanner.api.CookingSyncStatus
import dev.tobins.mealplanner.api.SyncResult
import dev.tobins.mealplanner.app.ApiClient

/**
 * What the cooking site's sync and settings ask of the server, which the bank and the Recipes tab both do, so that
 * their state classes are tested with a server that answers what a test says. Like the [ApiClient] calls they stand for,
 * they throw when the call fails; [syncCookingSite] and [saveCookingRepo] turn that into the sentence the screen says.
 */
internal interface CookingSiteServer {
    /** Reads the cooking site again and takes what is new. */
    suspend fun syncCookingSite(): SyncResult

    /** When the last sync was, from where, and how it went. */
    suspend fun cookingSyncStatus(): CookingSyncStatus

    /** Sets where the account's bank comes from. */
    suspend fun setCookingRepo(setting: CookingRepoSetting): CookingSyncStatus
}

/** The cooking site's server: these calls of `RecipesCalls.kt` on this client. */
internal fun ApiClient.cookingSiteServer(): CookingSiteServer {
    val api = this
    return object : CookingSiteServer {
        override suspend fun syncCookingSite() = api.syncCookingSite()
        override suspend fun cookingSyncStatus() = api.cookingSyncStatus()
        override suspend fun setCookingRepo(setting: CookingRepoSetting) = api.setCookingRepo(setting)
    }
}
