package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.server.accounts.Account
import dev.tobins.mealplanner.server.user
import io.ktor.server.auth.principal
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import java.time.LocalDate

/**
 * What is due for the Android app's notifications: facts about the calling account's day, which the app words and posts
 * (issue 225), and for the owner the requests for an account that wait ([accountRequests], issue 314). `?today=` is the app's
 * own day (ISO), for the weigh-in reminder of that day (issue 513); without it the answer is what it was.
 */
fun Route.notificationRoutes(accountRequests: (Account) -> List<String>) {
    get("/api/notifications") {
        val phoneDay = call.request.queryParameters["today"]?.let {
            runCatching { LocalDate.parse(it) }.getOrNull() ?: throw IllegalArgumentException("Query parameter today must be a date, like 2026-12-09")
        }
        call.respond(call.user.notifications.facts(phoneDay).copy(accountRequests = accountRequests(call.principal<Account>()!!)))
    }
}
