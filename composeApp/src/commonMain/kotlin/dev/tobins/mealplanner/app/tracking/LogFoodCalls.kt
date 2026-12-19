package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.Combo
import dev.tobins.mealplanner.api.ComboInput
import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.LogComboInput
import dev.tobins.mealplanner.api.LogFoodsInput
import dev.tobins.mealplanner.api.LogRecipeInput
import dev.tobins.mealplanner.api.RankedRecipes
import dev.tobins.mealplanner.api.RecentFood
import dev.tobins.mealplanner.app.ApiClient
import io.ktor.client.call.body
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType

/*
 * What the log-food screen (issue 468) asks of the server besides the catalogue and the food search: the foods logged,
 * the combos, my recipes with a serving's numbers, and the three ways to log at a time of day. Each logging answers the
 * day it is on. They are extensions of [ApiClient], as the other `*Calls.kt` are.
 */

/**
 * Every food the account logged, newest first, each in the amount and unit it was logged in last however long ago (issue
 * 764). A server from before that has no such route: it reads `logged-foods` as a day and refuses it (400, "date must be an
 * ISO date"), or answers 404, where the route itself, which takes nothing, answers neither. The foods it lists as recent are
 * then all there is, as before, and are asked straight away for the rest of the session. Any other failure is thrown.
 */
suspend fun ApiClient.loggedFoods(): List<RecentFood> {
    if (LOGGED_FOODS !in missingRoutes) {
        try {
            return http.get(LOGGED_FOODS).body()
        } catch (e: ClientRequestException) {
            if (e.response.status != HttpStatusCode.BadRequest && e.response.status != HttpStatusCode.NotFound) throw e
            missingRoutes += LOGGED_FOODS
        }
    }
    return http.get("api/diary/recent-foods").body()
}

private const val LOGGED_FOODS = "api/diary/logged-foods"

suspend fun ApiClient.combos(): List<Combo> = http.get("api/combos").body()

/** A new combo of [input]'s foods, in the order sent. */
suspend fun ApiClient.createCombo(input: ComboInput): Combo = http.post("api/combos") {
    contentType(ContentType.Application.Json)
    setBody(input)
}.body()

/** My recipes with a serving's numbers, ordered by what this week's offers save on them. */
suspend fun ApiClient.rankedRecipes(): RankedRecipes = http.get("api/recipes/ranked").body()

/** [input]'s foods eaten together: one group of the day. */
suspend fun ApiClient.logFoods(input: LogFoodsInput): DiaryDay = http.post("api/diary/foods") {
    contentType(ContentType.Application.Json)
    setBody(input)
}.body()

/** A combo eaten: one group of the day that carries its name. */
suspend fun ApiClient.logCombo(input: LogComboInput): DiaryDay = http.post("api/diary/combos") {
    contentType(ContentType.Application.Json)
    setBody(input)
}.body()

/** A serving of one of my recipes eaten: one group of the day named after the recipe. */
suspend fun ApiClient.logRecipe(input: LogRecipeInput): DiaryDay = http.post("api/diary/recipes") {
    contentType(ContentType.Application.Json)
    setBody(input)
}.body()
