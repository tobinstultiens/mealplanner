package dev.tobins.mealplanner.app.accounts

import dev.tobins.mealplanner.Health
import dev.tobins.mealplanner.api.Me
import dev.tobins.mealplanner.api.ShopsSetting
import dev.tobins.mealplanner.app.ApiClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType

/*
 * The account's server calls: who is logged in, the server's health and the shops.
 * They are extensions of [ApiClient], which keeps the address, the login, the errors and the retries for all of them.
 */

suspend fun ApiClient.me(): Me = http.get("api/me").body()

suspend fun ApiClient.health(): Health = http.get("health").body()

/** The stores the account shops at; [ShopsSetting.stores] is null when it never chose. */
suspend fun ApiClient.shops(): ShopsSetting = http.get("api/shops").body()

suspend fun ApiClient.saveShops(setting: ShopsSetting): ShopsSetting = http.put("api/shops") {
    contentType(ContentType.Application.Json)
    setBody(setting)
}.body()
