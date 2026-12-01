package dev.tobins.mealplanner.app.accounts

import dev.tobins.mealplanner.api.AccountRequest
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.SettingsStorage
import dev.tobins.mealplanner.app.forgetRequestsNotWaiting

/**
 * The decisions of [api]'s account: the calls of `AccountsCalls.kt` on this client. Each list the server answers also tells
 * [storage] which requests no longer wait, so that the notification, which remembers the user names it told of, tells of
 * one that asks again after a rejection.
 */
fun AccountDecisions(api: ApiClient, storage: SettingsStorage): AccountDecisions {
    fun List<AccountRequest>.noted() = also { storage.forgetRequestsNotWaiting(map { it.username }) }
    return AccountDecisions(
        { api.accountRequests().noted() },
        { api.approveRequest(it).noted() },
        { api.rejectRequest(it).noted() },
    )
}
