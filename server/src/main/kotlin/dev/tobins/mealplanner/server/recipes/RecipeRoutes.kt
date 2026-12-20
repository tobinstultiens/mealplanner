package dev.tobins.mealplanner.server.recipes

import dev.tobins.mealplanner.api.AddedInput
import dev.tobins.mealplanner.api.CookingRepoSetting
import dev.tobins.mealplanner.api.ManyAddedInput
import dev.tobins.mealplanner.api.RatingInput
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.api.RecipeLineInput
import dev.tobins.mealplanner.api.RecipeOrder
import dev.tobins.mealplanner.api.RecipePhotoReason
import dev.tobins.mealplanner.api.RecipeSettings
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.server.NotFoundException
import dev.tobins.mealplanner.server.accountId
import dev.tobins.mealplanner.server.user
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.contentLength
import io.ktor.server.request.receive
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondFile
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.utils.io.readRemaining
import kotlinx.io.readByteArray

/**
 * Recipes: my recipes and the bank, adding them, reading and writing them, a recipe's settings, rating and
 * picture, and the sync of the account's cooking-site repository.
 */
fun Route.recipeRoutes(cooking: CookingSync) {
    // My recipes only, so that a released app, which knows nothing of the bank, lists the right ones.
    get("/api/recipes") { call.respond(call.user.recipes.view.list()) }

    // A new account's first look at the bank finds the server's site there, without waiting for the schedule.
    get("/api/recipes/bank") {
        cooking.importFirst(call.accountId)
        call.respond(call.user.recipes.view.bank())
    }

    // Many at once, answering my recipes; an id that is not the account's is a 404 and nothing changes.
    put("/api/recipes/added") { call.respond(call.user.recipes.mine.setAdded(call.receive<ManyAddedInput>())) }

    // The rotation's routes, which no app from v0.1.16 on calls, went in issue 772; a recipe is put in it when it is added
    // (`inRotation`). Without this line `PUT /api/recipes/rotation` would be read as `PUT /api/recipes/{id}` with an id that
    // is no number (400); it answers 404, as the other routes that went do.
    put("/api/recipes/rotation") { call.respond(HttpStatusCode.NotFound) }

    // My meals ranked for a week by this week's offers (issue 471): ?week=2026-11-16 (this week when left out),
    // &order=SAVING, PROTEIN or FIBRE (saving when left out), &stores=AH,LIDL (all of the account's when left out).
    get("/api/recipes/ranked") {
        val query = call.request.queryParameters
        call.respond(call.user.recipes.servings.ranked(query["week"], orderOf(query["order"]), query["stores"]?.let(::storesOf)))
    }

    get("/api/recipes/{id}") {
        val id = call.parameters["id"]?.toLongOrNull()
            ?: throw IllegalArgumentException("Recipe id must be a number")
        val recipe = call.user.recipes.view.find(id)
        if (recipe == null) {
            call.respond(HttpStatusCode.NotFound, mapOf("error" to "No recipe with id $id"))
        } else {
            call.respond(recipe)
        }
    }

    post("/api/recipes") { call.respond(HttpStatusCode.Created, call.user.recipes.edits.create(call.receive<RecipeInput>())) }

    // Lines as a recipe saved with them would have them, each with its ingredient; nothing is saved (issue 342).
    post("/api/recipes/lines") { call.respond(call.user.recipes.edits.readDraft(call.receive<List<RecipeLineInput>>())) }

    route("/api/recipes/{id}") {
        fun io.ktor.server.routing.RoutingCall.id() =
            parameters["id"]?.toLongOrNull() ?: throw IllegalArgumentException("Recipe id must be a number")
        put { call.respond(call.user.recipes.edits.update(call.id(), call.receive<RecipeInput>())) }
        delete {
            call.user.recipes.mine.delete(call.id())
            call.user.pictures.forget(call.id())
            call.respond(HttpStatusCode.NoContent)
        }
        // A copy of one of my recipes named "<name> (copy)", answered as a new recipe is (issue 535).
        post("/copy") { call.respond(HttpStatusCode.Created, call.user.recipes.edits.copy(call.id())) }
        // Deletes one of my recipes so that /restore can bring it back for a few minutes (issue 535). Its picture stays until
        // then: the sync deletes the copy of a recipe no longer there.
        post("/delete") { call.respond(call.user.recipes.deletions.delete(call.id())) }
        // Brings back what /delete took, picks included; once, and only for the account that deleted it.
        post("/restore") { call.respond(call.user.recipes.deletions.restore(call.id())) }
        put("/settings") { call.respond(call.user.recipes.edits.updateSettings(call.id(), call.receive<RecipeSettings>())) }
        put("/rating") { call.respond(call.user.recipes.edits.setRating(call.id(), call.receive<RatingInput>().rating)) }
        put("/added") { call.respond(call.user.recipes.mine.setAdded(call.id(), call.receive<AddedInput>())) }
        // The account's own photo of one of its recipes (issue 538): the picture's bytes as the body, a JPEG or a PNG, which
        // the server reduces; answers the recipe with its new picture's address. DELETE takes the picture off.
        put("/photo") { call.respond(call.user.recipes.photos.set(call.id(), call.receivePhoto())) }
        delete("/photo") { call.respond(call.user.recipes.photos.remove(call.id())) }
        // The recipe's picture, at the URL in its summary: the account's own photo, else the copy of the site's. That URL
        // changes with the picture, so clients may keep it for good; private, since it is this account's.
        get("/image") {
            // Only a picture found may be kept for good: a 404 is not.
            fun keepForGood() = call.response.header(HttpHeaders.CacheControl, "private, max-age=31536000, immutable")
            val photo = call.user.recipes.photos.find(call.id())
            if (photo != null) {
                keepForGood()
                return@get call.respondBytes(photo, ContentType.Image.JPEG)
            }
            val picture = call.user.pictures.find(call.id()) ?: throw NotFoundException("Recipe ${call.id()} has no picture")
            keepForGood()
            call.respondFile(picture)
        }
    }

    get("/api/sync/cooking") { call.respond(cooking.status(call.accountId)) }

    // Where the account's bank comes from: a repository of its own, the server's site, or none. The apps sync right after.
    put("/api/sync/cooking/repo") {
        val setting = call.receive<CookingRepoSetting>()
        cooking.setRepo(call.accountId, setting.url, setting.noSite)
        call.respond(cooking.status(call.accountId))
    }

    // Fetches the account's cooking site and brings its recipes in line with it.
    post("/api/sync/cooking") {
        val result = cooking.sync(call.accountId)
        if (result == null) {
            call.respond(
                HttpStatusCode.ServiceUnavailable,
                mapOf("error" to "No cooking site repository is set, or it has no content/ folder"),
            )
        } else {
            call.respond(result)
        }
    }
}

/**
 * The body of a photo sent, read into memory only up to [RecipePhotoReason.MAX_UPLOAD_BYTES]: one that says it is larger
 * is refused before a byte is read, and one that turns out larger (sent in chunks, without a length) once the limit is
 * passed. What the bytes are is for [WebPicture] to find out; a name or a type the request gives is not read.
 */
private suspend fun RoutingCall.receivePhoto(): ByteArray {
    val limit = RecipePhotoReason.MAX_UPLOAD_BYTES.toLong()
    if ((request.contentLength() ?: 0) > limit) throw PhotoRefused.tooLarge()
    val bytes = receiveChannel().readRemaining(limit + 1).readByteArray()
    if (bytes.size > limit) throw PhotoRefused.tooLarge()
    return bytes
}

/** The order a ranking is asked for in, in any case; saving when none is asked for, and a 400 for one there is not. */
private fun orderOf(order: String?): RecipeOrder {
    if (order == null) return RecipeOrder.SAVING
    return RecipeOrder.entries.firstOrNull { it.name.equals(order, ignoreCase = true) }
        ?: throw IllegalArgumentException("order must be one of ${RecipeOrder.entries.joinToString()}")
}

/** The stores a ranking is asked for, comma-separated, in any case; a 400 for one there is not. */
private fun storesOf(stores: String): Set<Store> = stores.split(',').map { it.trim() }.filter { it.isNotEmpty() }.mapTo(HashSet()) { name ->
    Store.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
        ?: throw IllegalArgumentException("stores must be some of ${Store.entries.joinToString()}")
}
