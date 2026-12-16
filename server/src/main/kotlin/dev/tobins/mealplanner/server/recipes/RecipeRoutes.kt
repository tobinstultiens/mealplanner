package dev.tobins.mealplanner.server.recipes

import dev.tobins.mealplanner.api.AddedInput
import dev.tobins.mealplanner.api.CookingRepoSetting
import dev.tobins.mealplanner.api.GenerateRequest
import dev.tobins.mealplanner.api.ManyAddedInput
import dev.tobins.mealplanner.api.ManyRotationInput
import dev.tobins.mealplanner.api.RatingInput
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.api.RecipeLineInput
import dev.tobins.mealplanner.api.RecipeKeeps
import dev.tobins.mealplanner.api.RecipeOrder
import dev.tobins.mealplanner.api.RecipeSettings
import dev.tobins.mealplanner.api.RotationInput
import dev.tobins.mealplanner.api.StandardInput
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.Routines
import dev.tobins.mealplanner.api.ToppingsInput
import dev.tobins.mealplanner.server.respondGenerationOff
import dev.tobins.mealplanner.server.NotFoundException
import dev.tobins.mealplanner.server.accountId
import dev.tobins.mealplanner.server.user
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondFile
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route

/**
 * Recipes: my recipes and the bank, adding and the rotation, reading and writing them, routines, generating one
 * with Claude, a recipe's settings, rating and picture, and the sync of the account's cooking-site repository.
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

    put("/api/recipes/rotation") { call.respond(call.user.recipes.mine.setRotation(call.receive<ManyRotationInput>())) }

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

    get("/api/routines") { call.respond(call.user.recipes.mine.routines()) }

    put("/api/routines") { call.respond(call.user.recipes.mine.saveRoutines(call.receive<Routines>())) }

    // Writes a new recipe with Claude and stores it. Takes up to a minute or so.
    post("/api/recipes/generate") {
        val service = call.user.generation ?: return@post call.respondGenerationOff()
        call.respond(HttpStatusCode.Created, service.generate(call.receive<GenerateRequest>()))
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
        // How many days it keeps once made (issue 234), body {"days": 3, "vacuumDays": 6}; null for a way it is not prepped.
        put("/keeps") { call.respond(call.user.recipes.edits.setKeeps(call.id(), call.receive<RecipeKeeps>())) }
        // A standard meal (issue 265), body {"standard": true}: marking makes its ingredients staples and says which.
        put("/standard") { call.respond(call.user.recipes.edits.setStandard(call.id(), call.receive<StandardInput>().standard)) }
        put("/rating") { call.respond(call.user.recipes.edits.setRating(call.id(), call.receive<RatingInput>().rating)) }
        put("/added") { call.respond(call.user.recipes.mine.setAdded(call.id(), call.receive<AddedInput>())) }
        put("/rotation") { call.respond(call.user.recipes.mine.setRotation(call.id(), call.receive<RotationInput>())) }
        // Optional toppings (issue 226), body {"toppings": [{"ingredientId": 7, "grams": 60}]}: all of them, replacing those before.
        put("/toppings") { call.respond(call.user.recipes.toppings.set(call.id(), call.receive<ToppingsInput>())) }
        // What a meal of the recipe can have added with one tap: its toppings, then what its meals had added before.
        get("/add-ons") { call.respond(call.user.recipes.toppings.addOns(call.id())) }
        // The recipe's picture, at the URL in its summary. That URL changes with the picture, so
        // clients may keep it for good; private, since it is this account's.
        get("/image") {
            val picture = call.user.pictures.find(call.id()) ?: throw NotFoundException("Recipe ${call.id()} has no picture")
            call.response.header(HttpHeaders.CacheControl, "private, max-age=31536000, immutable")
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
