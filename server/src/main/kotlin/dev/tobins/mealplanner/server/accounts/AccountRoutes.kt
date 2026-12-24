package dev.tobins.mealplanner.server.accounts

import dev.tobins.mealplanner.api.Me
import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.ShopsSetting
import dev.tobins.mealplanner.server.user
import io.ktor.serialization.kotlinx.json.DefaultJson
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.put
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

/** The calling account: who it is, its profile and its shops. */
fun Route.accountRoutes() {
    get("/api/ping") { call.respond(mapOf("pong" to true)) }

    get("/api/me") {
        val account = call.principal<Account>()!!
        call.respond(Me(account.username, account.displayName))
    }

    get("/api/profile") { call.respond(call.user.profiles.state()) }

    // Read as JSON first, to see which fields were sent: an older app's profile has no portion range, priority, or fibre, carbs or fat target.
    put("/api/profile") {
        val sent = call.receive<JsonObject>()
        call.respond(call.user.profiles.save(DefaultJson.decodeFromJsonElement<Profile>(sent), sent.keys))
    }

    // The stores the account shops at, and what an extra one must save to be a stop on its shopping list; offers elsewhere
    // don't count for its recipes' costs and its shopping list.
    get("/api/shops") { call.respond(call.user.shops.setting()) }

    put("/api/shops") { call.respond(call.user.shops.save(call.receive<ShopsSetting>())) }
}
