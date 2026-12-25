package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.WeightLog
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.ui.todayIso
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType

/*
 * The tracking's server calls: the foods logged as eaten and the weights.
 * They are extensions of [ApiClient], which keeps the address, the login, the errors and the retries for all of them.
 */

// Each weight log is asked for with the device's own day, as the diary's days go by it: the advice on the target looks at the days before it.

suspend fun ApiClient.weights(): WeightLog = http.get("api/weights") { parameter("today", todayIso()) }.body()

suspend fun ApiClient.setWeight(date: String, kg: Double): WeightLog = http.put("api/weights/$date") {
    parameter("today", todayIso())
    contentType(ContentType.Application.Json)
    setBody(kg)
}.body()

suspend fun ApiClient.deleteWeight(date: String): WeightLog = http.delete("api/weights/$date") { parameter("today", todayIso()) }.body()
