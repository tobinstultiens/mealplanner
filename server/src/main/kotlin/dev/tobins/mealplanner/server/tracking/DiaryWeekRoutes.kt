package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.server.user
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get

/** The week of the diary the Progress tab shows (issue 477). */
fun Route.diaryWeekRoutes() {
    get("/api/diary/week/{date}") { call.respond(call.user.tracking.diaryWeeks.week(call.parameters["date"]!!)) }
}
