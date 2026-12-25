package dev.tobins.mealplanner.app

import dev.tobins.mealplanner.api.Food
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.MappingRequest
import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.ProfileState
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/*
 * Server calls that more than one feature makes. A call only one feature makes is in that feature's package.
 * They are extensions of [ApiClient], which keeps the address, the login, the errors and the retries for all of them.
 */

suspend fun ApiClient.ingredients(): List<Ingredient> = http.get("api/ingredients").body()

/** Adds an ingredient to the account's catalogue, such as one for a NEVO food picked in the recipe editor. */
suspend fun ApiClient.createIngredient(input: IngredientInput): Ingredient = http.post("api/ingredients") {
    contentType(ContentType.Application.Json)
    setBody(input)
}.body()

/**
 * Links a line's text to an ingredient for the account (`PUT /api/mappings`), made for a NEVO food when the request names
 * one: the food chosen for a word in the recipe editor (issue 534) or for a row of the shopping list (issue 795), which
 * every later line with that text then means.
 */
suspend fun ApiClient.linkText(request: MappingRequest): Ingredient = http.put("api/mappings") {
    contentType(ContentType.Application.Json)
    setBody(request)
}.body()

suspend fun ApiClient.searchFoods(query: String): List<Food> = http.get("api/foods") { parameter("q", query) }.body()

suspend fun ApiClient.profile(): ProfileState = http.get("api/profile").body()

/**
 * Saves [profile]. The carbs and fat targets are always written, a missing one as an explicit `null`: [Profile] itself
 * leaves them out when null, so that an older app's save keeps them, but a screen that shows them has to be able to
 * take one away, and every save of this app knows what it holds (the profile screen's form, or the profile as the
 * server gave it).
 */
suspend fun ApiClient.saveProfile(profile: Profile): ProfileState = http.put("api/profile") {
    contentType(ContentType.Application.Json)
    setBody(profile.withTargetsWritten())
}.body()

private val writingDefaults = Json { encodeDefaults = true }

/** [this] as the body of a save, with `carbsOverrideG` and `fatOverrideG` in it even when null. */
internal fun Profile.withTargetsWritten(): JsonObject = JsonObject(
    writingDefaults.encodeToJsonElement(Profile.serializer(), this).jsonObject +
        mapOf("carbsOverrideG" to JsonPrimitive(carbsOverrideG), "fatOverrideG" to JsonPrimitive(fatOverrideG)),
)
