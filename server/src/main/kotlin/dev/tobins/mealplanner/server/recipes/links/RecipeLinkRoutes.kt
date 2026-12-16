package dev.tobins.mealplanner.server.recipes.links

import dev.tobins.mealplanner.api.RecipeLinkInput
import dev.tobins.mealplanner.server.accountId
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post

/**
 * `POST /api/recipes/link` with `{"url": "https://…"}` (issue 537): the recipe the page publishes, as a
 * [dev.tobins.mealplanner.api.LinkedRecipe] that fills the editor; nothing is saved. Behind the login, so that only an
 * account makes the server fetch a page; [links] is null on a server whose setting says links are not read (503).
 */
fun Route.recipeLinkRoutes(links: RecipeLinks?) {
    post("/api/recipes/link") {
        if (links == null) throw RecipeLinkRefused.off()
        call.respond(links.read(call.accountId, call.receive<RecipeLinkInput>().url))
    }
}
