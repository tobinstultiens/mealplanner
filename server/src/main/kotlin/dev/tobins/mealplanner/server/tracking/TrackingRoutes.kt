package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.api.EntryTimeInput
import dev.tobins.mealplanner.api.LogEntry
import dev.tobins.mealplanner.api.LogFoodInput
import dev.tobins.mealplanner.api.LogFoodsInput
import dev.tobins.mealplanner.api.LogTextInput
import dev.tobins.mealplanner.api.LogTypedInput
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.TypedEntry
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

/** What was eaten and weighed: a day with its totals, the log of extras, the diary, and the weights. */
fun Route.trackingRoutes() {
    // One day: planned meals with their status, extras, and totals against the targets.
    get("/api/days/{date}") { call.respond(call.user.tracking.foodLog.day(call.parameters["date"]!!)) }

    // A typed entry, as every app sends it.
    post("/api/log") { call.respond(HttpStatusCode.Created, call.user.tracking.foodLog.log(call.receive<LogEntry>())) }

    // A food of the catalogue in an amount (issue 362), counted now; its amount changed and recounted; any entry typed over.
    post("/api/log/foods") { call.respond(HttpStatusCode.Created, call.user.tracking.foodLog.logFood(call.receive<LogFoodInput>())) }

    put("/api/log/{id}/food") { call.respond(call.user.tracking.foodLog.changeFood(call.logId(), call.receive<MealFoodInput>())) }

    put("/api/log/{id}") { call.respond(call.user.tracking.foodLog.retype(call.logId(), call.receive<LogTextInput>())) }

    delete("/api/log/{id}") {
        call.user.tracking.foodLog.deleteLog(call.logId())
        call.respond(HttpStatusCode.NoContent)
    }

    // The diary (issue 465): a day by time of day, foods logged together, typed entries with their five numbers, and an
    // entry's time, food, numbers or removal, each answering the day. The routes above answer as before.
    get("/api/diary/{date}") { call.respond(call.user.tracking.diary.day(call.parameters["date"]!!)) }

    post("/api/diary/foods") { call.respond(HttpStatusCode.Created, call.user.tracking.foodLog.logFoods(call.receive<LogFoodsInput>())) }

    post("/api/diary/typed") { call.respond(HttpStatusCode.Created, call.user.tracking.foodLog.logTyped(call.receive<LogTypedInput>())) }

    put("/api/diary/entries/{id}/time") { call.respond(call.user.tracking.foodLog.changeTime(call.logId(), call.receive<EntryTimeInput>())) }

    put("/api/diary/entries/{id}/food") { call.respond(call.user.tracking.foodLog.changeEntryFood(call.logId(), call.receive<MealFoodInput>())) }

    put("/api/diary/entries/{id}/typed") { call.respond(call.user.tracking.foodLog.retypeEntry(call.logId(), call.receive<TypedEntry>())) }

    delete("/api/diary/entries/{id}") { call.respond(call.user.tracking.foodLog.deleteEntry(call.logId())) }

    get("/api/weights") { call.respond(call.user.tracking.weights.weights()) }

    put("/api/weights/{date}") { call.respond(call.user.tracking.weights.setWeight(call.parameters["date"]!!, call.receive<Double>())) }

    delete("/api/weights/{date}") { call.respond(call.user.tracking.weights.deleteWeight(call.parameters["date"]!!)) }
}

private fun ApplicationCall.logId(): Long = parameters["id"]?.toLongOrNull() ?: throw IllegalArgumentException("Log id must be a number")
