package dev.tobins.mealplanner.app.shopping

import dev.tobins.mealplanner.api.OfferExclusionRequest
import dev.tobins.mealplanner.api.OfferExclusions
import dev.tobins.mealplanner.api.ShoppingAdvice
import dev.tobins.mealplanner.app.ApiClient
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType

/*
 * The server calls the shopping list leaves besides the week's list (`WeekShoppingCalls.kt`): its advice setting, and the offers its account excluded.
 * They are extensions of [ApiClient], which keeps the address, the login, the errors and the retries for all of them.
 */

/** The offers the account said are not one of its ingredients ("Not this ingredient", issue 316), the latest first. */
suspend fun ApiClient.offerExclusions(): OfferExclusions = http.get("api/offers/exclusions").body()

/** Says that offers like [request]'s are not its ingredient, or with [excluded] false takes that back; answers the account's list. */
suspend fun ApiClient.setOfferExcluded(request: OfferExclusionRequest, excluded: Boolean): OfferExclusions =
    if (excluded) {
        http.put("api/offers/exclusions") {
            contentType(ContentType.Application.Json)
            setBody(request)
        }.body()
    } else {
        http.delete("api/offers/exclusions") {
            parameter("store", request.store.name)
            parameter("title", request.title)
            parameter("ingredientId", request.ingredientId)
        }.body()
    }

/** Whether the account's shopping list advises buying ahead and stocking up. */
suspend fun ApiClient.shoppingAdvice(): ShoppingAdvice = http.get("api/shopping-advice").body()

suspend fun ApiClient.saveShoppingAdvice(advice: ShoppingAdvice): ShoppingAdvice = http.put("api/shopping-advice") {
    contentType(ContentType.Application.Json)
    setBody(advice)
}.body()
