package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.ShoppingAlwaysInput
import dev.tobins.mealplanner.api.ShoppingCheck
import dev.tobins.mealplanner.api.ShoppingExtraInput
import dev.tobins.mealplanner.api.ShoppingProductInput
import dev.tobins.mealplanner.api.ShoppingRowKey
import dev.tobins.mealplanner.server.user
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route

/**
 * The shopping list of the week's picks (issue 474) with its suggestions to stock up (issue 475), what is probably at
 * home put on it as to buy (issue 782), the products taken for its foods (issue 711) and the foods always at home or
 * always to buy (issue 784), each route answering the week's [dev.tobins.mealplanner.api.WeekShopping].
 */
fun Route.weekShoppingRoutes() {
    route("/api/shopping/{weekStart}") {
        get { call.respond(call.user.shopping.week.get(call.weekStart())) }

        // Ticks a row off, or back on.
        put { call.respond(call.user.shopping.weekChanges.setChecked(call.weekStart(), call.receive<ShoppingCheck>())) }

        // Ticks a ticked row that needs more again, for what it needs now, in one step.
        put("/again") { call.respond(call.user.shopping.weekChanges.tickAgain(call.weekStart(), call.receive<ShoppingRowKey>())) }

        // Puts an own item (coffee, toilet paper) on the list from this week on.
        post("/extras") {
            call.respond(HttpStatusCode.Created, call.user.shopping.weekChanges.addOwnItem(call.weekStart(), call.receive<ShoppingExtraInput>()))
        }

        // Takes an own item off every list.
        delete("/extras/{id}") {
            val id = call.parameters["id"]?.toLongOrNull() ?: throw IllegalArgumentException("Own item id must be a number")
            call.respond(call.user.shopping.weekChanges.deleteOwnItem(call.weekStart(), id))
        }

        // Puts a suggestion to stock up on the list, as an own item.
        put("/stock-up/{ingredientId}") { call.respond(call.user.shopping.weekChanges.putStockUpOnList(call.weekStart(), call.ingredientId())) }

        // Dismisses a suggestion to stock up for this week.
        delete("/stock-up/{ingredientId}") { call.respond(call.user.shopping.weekChanges.dismissStockUp(call.weekStart(), call.ingredientId())) }

        // Puts a food that is probably at home on this week's list as to buy (issue 782).
        put("/to-buy/{ingredientId}") { call.respond(call.user.shopping.weekChanges.putToBuy(call.weekStart(), call.ingredientId())) }

        // Leaves it to what is at home again.
        delete("/to-buy/{ingredientId}") { call.respond(call.user.shopping.weekChanges.undoToBuy(call.weekStart(), call.ingredientId())) }

        // Takes a store's product for a food, every week, in place of one taken before (issue 711).
        put("/product/{ingredientId}") {
            call.respond(call.user.shopping.weekChanges.chooseProduct(call.weekStart(), call.ingredientId(), call.receive<ShoppingProductInput>()))
        }

        // Takes the plain food again.
        delete("/product/{ingredientId}") { call.respond(call.user.shopping.weekChanges.clearProduct(call.weekStart(), call.ingredientId())) }

        // Sets a food to always at home or always to buy, every week, whatever the amount (issue 784).
        put("/always/{ingredientId}") {
            call.respond(call.user.shopping.weekChanges.setAlways(call.weekStart(), call.ingredientId(), call.receive<ShoppingAlwaysInput>()))
        }

        // Leaves it to the rule again.
        delete("/always/{ingredientId}") { call.respond(call.user.shopping.weekChanges.clearAlways(call.weekStart(), call.ingredientId())) }
    }
}

private fun ApplicationCall.weekStart(): String = parameters["weekStart"]!!

private fun ApplicationCall.ingredientId(): Long =
    parameters["ingredientId"]?.toLongOrNull() ?: throw IllegalArgumentException("Ingredient id must be a number")
