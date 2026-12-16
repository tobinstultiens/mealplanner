package dev.tobins.mealplanner.server.accounts

import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.principal
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.post

/** The server's own login of a device (issue 578): made from the provider's access token, and ended by "Log out". */
fun Route.serverLoginRoutes(logins: ServerLogins) {
    // Called with the provider's access token, just after the login or a renewal; the device sends the answer's token from then on.
    post("/api/auth/login") { call.respond(logins.start(call.principal<Account>()!!)) }

    // Ends the login the call was made with, and no other. With the provider's access token there is none to end: the
    // provider's own session is the provider's.
    delete("/api/auth/login") {
        val account = call.principal<Account>()!!
        account.login?.let { logins.end(account.id, it) }
        call.respond(HttpStatusCode.NoContent)
    }
}
