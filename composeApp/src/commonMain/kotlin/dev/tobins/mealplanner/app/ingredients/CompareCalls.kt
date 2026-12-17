package dev.tobins.mealplanner.app.ingredients

import dev.tobins.mealplanner.api.ProductComparison
import dev.tobins.mealplanner.api.ProductVerdict
import dev.tobins.mealplanner.api.ProductVerdictInput
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.longJob
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart

/*
 * The comparison's server calls (issues 680 and 681). An extension of [ApiClient], which keeps the address, the login, the errors and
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

/**
 * Keeps [verdict] as the account's own on [store]'s product [id] (`PUT /api/products/{store}/{id}/verdict`), or takes the
 * verdict back when it is null (`DELETE` there).
 */
suspend fun ApiClient.judgeProduct(store: Store, id: String, verdict: ProductVerdict?) {
    val path = "api/products/${store.name}/${id.encodeURLPathPart()}/verdict"
    if (verdict == null) {
        http.delete(path)
    } else {
        http.put(path) {
            contentType(ContentType.Application.Json)
            setBody(ProductVerdictInput(verdict))
        }
    }
}
