package dev.tobins.mealplanner.app.ingredients

import dev.tobins.mealplanner.api.ProductComparison
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.longJob
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.parameter

/*
 * The comparison's server call (issue 680). An extension of [ApiClient], which keeps the address, the login, the errors and
 * the retries for all calls.
 */

/**
 * The products [store] sells under [word] (2 to 80 characters), with their values and prices (`GET /api/products/compare`,
 * one store at a time so that the faster one shows first). A word the server has not stored costs AH up to 16 calls,
 * 10 to 15 seconds, and may wait behind the words asked before it, so the call has the longer limit.
 */
suspend fun ApiClient.compareProducts(word: String, store: Store): ProductComparison = http.get("api/products/compare") {
    parameter("q", word)
    parameter("stores", store.name)
    longJob()
}.body()
