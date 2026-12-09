package dev.tobins.mealplanner.server.recipes

import dev.tobins.mealplanner.api.PickInput
import dev.tobins.mealplanner.server.user
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.put

/**
 * The week's picks (issue 471): my recipes picked for a week with a number of servings and no day, each answering the
 * week's [dev.tobins.mealplanner.api.WeekPicks]. A serving eaten is logged in the diary (`POST /api/diary/picks`).
 */
fun Route.pickRoutes() {
    get("/api/picks/{weekStart}") { call.respond(call.user.recipes.picks.week(call.parameters["weekStart"]!!)) }

    // Picks the recipe, or changes its servings when it is picked: body {"servings": 2}.
    put("/api/picks/{weekStart}/{recipeId}") {
        call.respond(call.user.recipes.picks.pick(call.parameters["weekStart"]!!, call.recipeId(), call.receive<PickInput>()))
    }

    delete("/api/picks/{weekStart}/{recipeId}") { call.respond(call.user.recipes.picks.unpick(call.parameters["weekStart"]!!, call.recipeId())) }
}

private fun ApplicationCall.recipeId(): Long =
    parameters["recipeId"]?.toLongOrNull() ?: throw IllegalArgumentException("Recipe id must be a number")
