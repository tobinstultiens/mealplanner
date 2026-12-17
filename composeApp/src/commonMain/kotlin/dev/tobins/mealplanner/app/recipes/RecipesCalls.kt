package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.AddedInput
import dev.tobins.mealplanner.api.CookingRepoSetting
import dev.tobins.mealplanner.api.CookingSyncStatus
import dev.tobins.mealplanner.api.DeletedRecipe
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.LinkedRecipe
import dev.tobins.mealplanner.api.ManyAddedInput
import dev.tobins.mealplanner.api.MappedLine
import dev.tobins.mealplanner.api.MappingRequest
import dev.tobins.mealplanner.api.RatingInput
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.api.RecipeLinkInput
import dev.tobins.mealplanner.api.RecipeLineInput
import dev.tobins.mealplanner.api.RecipeSettings
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.api.SyncResult
import dev.tobins.mealplanner.api.UsedFood
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.longJob
import io.ktor.client.call.body
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.contentType

/*
 * The recipes' server calls: my recipes and the bank, their editing and ratings, and the cooking site.
 * They are extensions of [ApiClient], which keeps the address, the login, the errors and the retries for all of them.
 */

/** Where the account's bank comes from: its own repository, the server's site, or none. */
suspend fun ApiClient.setCookingRepo(setting: CookingRepoSetting): CookingSyncStatus = http.put("api/sync/cooking/repo") {
    contentType(ContentType.Application.Json)
    setBody(setting)
}.body()

/** My recipes: those added from the bank and those made in the app; every recipe the server has before the bank. */
suspend fun ApiClient.recipes(): List<RecipeSummary> = http.get("api/recipes").body()

/**
 * The cooking-site recipes not added yet, or null from a server from before the bank: it reads
 * `bank` as a recipe id and answers 400 (or 404), where the bank's own answer is always a list.
 * The caller then offers no bank.
 */
suspend fun ApiClient.recipeBank(): List<RecipeSummary>? = try {
    http.get("api/recipes/bank").body()
} catch (e: ClientRequestException) {
    if (e.response.status != HttpStatusCode.BadRequest && e.response.status != HttpStatusCode.NotFound) throw e
    null
}

/** Adds a bank recipe to my recipes, in the rotation unless [inRotation] is false; or puts it back with [added] false. */
suspend fun ApiClient.setRecipeAdded(id: Long, added: Boolean, inRotation: Boolean = true): RecipeDetail =
    http.put("api/recipes/$id/added") {
        contentType(ContentType.Application.Json)
        setBody(AddedInput(added, inRotation))
    }.body()

/** [setRecipeAdded] for many recipes, all or none; answers my recipes. */
suspend fun ApiClient.setRecipesAdded(ids: List<Long>, added: Boolean, inRotation: Boolean = true): List<RecipeSummary> =
    http.put("api/recipes/added") {
        contentType(ContentType.Application.Json)
        setBody(ManyAddedInput(ids, added, inRotation))
    }.body()

suspend fun ApiClient.recipe(id: Long): RecipeDetail = http.get("api/recipes/$id").body()

/** Fetches the cooking site and imports it; a first import can take a minute. */
suspend fun ApiClient.syncCookingSite(): SyncResult = http.post("api/sync/cooking") { longJob() }.body()

suspend fun ApiClient.cookingSyncStatus(): CookingSyncStatus = http.get("api/sync/cooking").body()

suspend fun ApiClient.createRecipe(input: RecipeInput): RecipeDetail = http.post("api/recipes") {
    contentType(ContentType.Application.Json)
    setBody(input)
}.body()

suspend fun ApiClient.updateRecipe(id: Long, input: RecipeInput): RecipeDetail = http.put("api/recipes/$id") {
    contentType(ContentType.Application.Json)
    setBody(input)
}.body()

/**
 * [lines] as a recipe saved with them would have them, each with the ingredient it means for the account, without
 * saving anything (issue 342): how the editor looks pasted lines up.
 */
suspend fun ApiClient.readLines(lines: List<RecipeLineInput>): List<MappedLine> = http.post("api/recipes/lines") {
    contentType(ContentType.Application.Json)
    setBody(lines)
}.body()

/** The foods the account used lately, in its recipes first and then in its diary (issue 639), for the editor's search. */
suspend fun ApiClient.usedLately(): List<UsedFood> = http.get("api/foods/used-lately").body()

/**
 * The recipe the page at [url] publishes, which the server fetches and reads (issue 537), without saving anything: how
 * "Paste a recipe" reads a link. A server that does not read links answers 503, one from before them 404.
 */
suspend fun ApiClient.readRecipeLink(url: String): LinkedRecipe = http.post("api/recipes/link") {
    contentType(ContentType.Application.Json)
    setBody(RecipeLinkInput(url))
}.body()

/**
 * Links a line's text to an ingredient for the account (`PUT /api/mappings`), made for a NEVO food when the request names
 * one: the food chosen for a word in the editor (issue 534), which every later line with that word then means.
 */
suspend fun ApiClient.linkText(request: MappingRequest): Ingredient = http.put("api/mappings") {
    contentType(ContentType.Application.Json)
    setBody(request)
}.body()

suspend fun ApiClient.deleteRecipe(id: Long) {
    http.delete("api/recipes/$id")
}

suspend fun ApiClient.rateRecipe(id: Long, rating: Int?): RecipeDetail = http.put("api/recipes/$id/rating") {
    contentType(ContentType.Application.Json)
    setBody(RatingInput(rating))
}.body()

/** Makes a copy of one of my recipes, "<name> (copy)", which the server answers (issue 535). */
suspend fun ApiClient.copyRecipe(id: Long): RecipeDetail = http.post("api/recipes/$id/copy").body()

/** Deletes one of my recipes so that [restoreRecipe] can bring it back for a few minutes (issue 535). */
suspend fun ApiClient.deleteRecipeForUndo(id: Long): DeletedRecipe = http.post("api/recipes/$id/delete").body()

/** Brings back what [deleteRecipeForUndo] deleted, as it was; the server answers 404 when that is too late. */
suspend fun ApiClient.restoreRecipe(id: Long): RecipeDetail = http.post("api/recipes/$id/restore").body()

/**
 * Makes [jpeg] the photo of one of my recipes (issue 538), which the server reduces and answers the recipe with. A photo
 * goes up on a phone's connection, so it has the time of a long job.
 */
suspend fun ApiClient.setRecipePhoto(id: Long, jpeg: ByteArray): RecipeDetail = http.put("api/recipes/$id/photo") {
    longJob()
    setBody(ByteArrayContent(jpeg, ContentType.Image.JPEG))
}.body()

/** Takes the picture off one of my recipes: its own photo, or the cooking site's it was taken with. */
suspend fun ApiClient.removeRecipePhoto(id: Long): RecipeDetail = http.delete("api/recipes/$id/photo").body()

/** Whether the recipe is a meal, which "This week" ranks, or something else (a sauce, a side); its slots as they are. */
suspend fun ApiClient.setRecipeSettings(id: Long, settings: RecipeSettings): RecipeDetail = http.put("api/recipes/$id/settings") {
    contentType(ContentType.Application.Json)
    setBody(settings)
}.body()
