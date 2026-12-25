package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.server.user
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import java.time.LocalDate

/**
 * What is due for the Android app's notifications: facts about the calling account's day, which the app words and posts
 * (issue 225). `?today=` is the app's own day (ISO), for the weigh-in reminder of that day (issue 513); without it the
 * answer is what it was.
 */
fun Route.notificationRoutes() {
    get("/api/notifications") {
        call.respond(call.user.notifications.facts(call.appDay()))
    }
}

/** The day on the app's own clock, `?today=` (ISO), which the days of the diary and the weighings go by; null when the app does not say. */
internal fun ApplicationCall.appDay(): LocalDate? = request.queryParameters["today"]?.let {
    runCatching { LocalDate.parse(it) }.getOrNull() ?: throw IllegalArgumentException("Query parameter today must be a date, like 2026-12-09")
}
