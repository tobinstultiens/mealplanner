package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.LogPickInput
import dev.tobins.mealplanner.api.LogRecipeInput
import dev.tobins.mealplanner.api.OfferExclusionRequest
import dev.tobins.mealplanner.api.PickInput
import dev.tobins.mealplanner.api.RankedOffers
import dev.tobins.mealplanner.api.RankedRecipes
import dev.tobins.mealplanner.api.RecipeOrder
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.WeekPicks
import dev.tobins.mealplanner.app.ApiClient
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType

/*
 * The calls of the Recipes tab and the recipe's page (issue 472): my recipes ranked by the week's offers, the week's picks,
 * a serving logged in the diary, and an offer said not to be an ingredient; and the week's offers at the account's stores,
 * for the request to a chat assistant (issue 573). Extensions of [ApiClient], which keeps the address, the login, the
 * errors and the retries for all of them.
 */

/**
 * My recipes ranked for the week starting on Monday [week] by [order], with the offers of [stores] only; the account's own
 * stores when [stores] is null.
 */
suspend fun ApiClient.rankedRecipes(week: String, order: RecipeOrder, stores: Set<Store>? = null): RankedRecipes =
    http.get("api/recipes/ranked") {
        parameter("week", week)
        parameter("order", order.name)
        stores?.let { parameter("stores", it.joinToString(",") { store -> store.name }) }
    }.body()

/** The offers at the account's own stores in the week starting on Monday [week], the biggest saving first and cut short. */
suspend fun ApiClient.rankedOffers(week: String): RankedOffers = http.get("api/offers/ranked") { parameter("week", week) }.body()

/** The recipes picked for the week starting on Monday [week]. */
suspend fun ApiClient.weekPicks(week: String): WeekPicks = http.get("api/picks/$week").body()

/** Picks recipe [recipeId] for the week with [servings] servings, or changes the servings of its pick. */
suspend fun ApiClient.pickRecipe(week: String, recipeId: Long, servings: Int): WeekPicks =
    http.put("api/picks/$week/$recipeId") {
        contentType(ContentType.Application.Json)
        setBody(PickInput(servings))
    }.body()

/** Takes recipe [recipeId] out of the week's picks. */
suspend fun ApiClient.unpickRecipe(week: String, recipeId: Long): WeekPicks = http.delete("api/picks/$week/$recipeId").body()

/** The diary's day [date] (ISO), for what eating a recipe then leaves of it. */
suspend fun ApiClient.diaryOf(date: String): DiaryDay = http.get("api/diary/$date").body()

/** Logs one serving of recipe [recipeId] as eaten on [date], now; answers the day. */
suspend fun ApiClient.logRecipeServing(date: String, recipeId: Long): DiaryDay =
    http.post("api/diary/recipes") {
        contentType(ContentType.Application.Json)
        setBody(LogRecipeInput(date, recipeId = recipeId))
    }.body()

/** Logs one serving of pick [pickId] as eaten on [date], now, which counts against the pick; answers the day. */
suspend fun ApiClient.logPickServing(date: String, pickId: Long): DiaryDay =
    http.post("api/diary/picks") {
        contentType(ContentType.Application.Json)
        setBody(LogPickInput(date, pickId = pickId))
    }.body()

/** Says that offers like [request]'s are not its ingredient: the server leaves them out of every saving from then on. */
suspend fun ApiClient.excludeOffer(request: OfferExclusionRequest) {
    http.put("api/offers/exclusions") {
        contentType(ContentType.Application.Json)
        setBody(request)
    }
}
