package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.api.ComboFromGroupInput
import dev.tobins.mealplanner.api.ComboInput
import dev.tobins.mealplanner.api.ComboName
import dev.tobins.mealplanner.api.DiaryCopyInput
import dev.tobins.mealplanner.api.DiaryRemoveInput
import dev.tobins.mealplanner.api.DiaryRestoreInput
import dev.tobins.mealplanner.api.EntryPlaceInput
import dev.tobins.mealplanner.api.EntryTimeInput
import dev.tobins.mealplanner.api.LogComboInput
import dev.tobins.mealplanner.api.LogEntry
import dev.tobins.mealplanner.api.LogFoodInput
import dev.tobins.mealplanner.api.LogFoodsInput
import dev.tobins.mealplanner.api.LogPickInput
import dev.tobins.mealplanner.api.LogRecipeInput
import dev.tobins.mealplanner.api.LogTextInput
import dev.tobins.mealplanner.api.LogUsualInput
import dev.tobins.mealplanner.api.LogTypedInput
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.TypedEntry
import dev.tobins.mealplanner.server.ingredients.products.ProductFinder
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

/** What was eaten and weighed: a day with its totals, the log of extras, the diary with its combos and servings of recipes, and the weights. */
fun Route.trackingRoutes(products: ProductFinder) {
    // One day as apps before the diary read it: the log, and totals against the targets.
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

    // An entry or a meal changed as a whole (issue 524): copied to a day and time, an entry moved there, entries removed with
    // what they were and put back so; each answers what "Undo" needs.
    post("/api/diary/groups/{id}/copy") {
        val id = call.parameters["id"]?.toLongOrNull() ?: throw IllegalArgumentException("Group id must be a number")
        call.respond(HttpStatusCode.Created, call.user.tracking.changes.copyGroup(id, call.receive<DiaryCopyInput>()))
    }

    post("/api/diary/entries/{id}/copy") { call.respond(HttpStatusCode.Created, call.user.tracking.changes.copyEntry(call.logId(), call.receive<DiaryCopyInput>())) }

    put("/api/diary/entries/{id}/place") { call.respond(call.user.tracking.changes.place(call.logId(), call.receive<EntryPlaceInput>())) }

    post("/api/diary/remove") { call.respond(call.user.tracking.changes.remove(call.receive<DiaryRemoveInput>())) }

    post("/api/diary/restore") { call.respond(call.user.tracking.changes.restore(call.receive<DiaryRestoreInput>())) }

    // A combo logged in one go, answering the day; and the foods logged lately, to log one again (issue 467).
    post("/api/diary/combos") { call.respond(HttpStatusCode.Created, call.user.tracking.foodLog.logCombo(call.receive<LogComboInput>())) }

    get("/api/diary/recent-foods") { call.respond(call.user.tracking.diary.recentFoods()) }

    // Every food the account logged in the amount of last time, which Log food starts a food's amount sheet at and whose
    // first ones it lists as Recent (issue 764); one answer for the screen, so opening a sheet asks nothing.
    get("/api/diary/logged-foods") { call.respond(call.user.tracking.diary.loggedFoods()) }

    // The foods used lately, in recipes first and then in the diary, for the recipe editor's search (issue 639). Here, as the
    // diary's rules may read the recipes and not the other way round.
    get("/api/foods/used-lately") { call.respond(call.user.tracking.usedLately.list()) }

    // What is usually eaten around an hour, and logging it again as it was last time (issue 522).
    get("/api/diary/usual") {
        val query = call.request.queryParameters
        val date = query["date"] ?: throw IllegalArgumentException("date is required")
        call.respond(call.user.tracking.usual.around(date, query["time"] ?: throw IllegalArgumentException("time is required")))
    }

    post("/api/diary/usual") { call.respond(HttpStatusCode.Created, call.user.tracking.foodLog.logUsual(call.receive<LogUsualInput>())) }

    // The account's own food of a scanned barcode, for the scanner to log at once (issue 523); a store only when needed, and
    // never with `?ownOnly=true` (New food's question before saving a barcode, issue 621).
    get("/api/diary/barcode/{code}") {
        val ownOnly = call.request.queryParameters["ownOnly"] == "true"
        call.respond(call.user.tracking.scanning.food(call.parameters["code"], products, ownOnly))
    }

    // A serving of a recipe eaten, of a pick of the week or not (issue 471), answering the day.
    post("/api/diary/picks") { call.respond(HttpStatusCode.Created, call.user.tracking.eaten.logPick(call.receive<LogPickInput>())) }

    post("/api/diary/recipes") { call.respond(HttpStatusCode.Created, call.user.tracking.eaten.logRecipe(call.receive<LogRecipeInput>())) }

    // The account's combos (issue 467): made by hand or from a group of the diary, changed, renamed and deleted.
    get("/api/combos") { call.respond(call.user.tracking.combos.list()) }

    post("/api/combos") { call.respond(HttpStatusCode.Created, call.user.tracking.combos.create(call.receive<ComboInput>())) }

    post("/api/combos/from-group") { call.respond(HttpStatusCode.Created, call.user.tracking.combos.fromGroup(call.receive<ComboFromGroupInput>())) }

    put("/api/combos/{id}") { call.respond(call.user.tracking.combos.change(call.comboId(), call.receive<ComboInput>())) }

    put("/api/combos/{id}/name") { call.respond(call.user.tracking.combos.rename(call.comboId(), call.receive<ComboName>())) }

    delete("/api/combos/{id}") {
        call.user.tracking.combos.delete(call.comboId())
        call.respond(HttpStatusCode.NoContent)
    }

    diaryWeekRoutes()

    get("/api/weights") { call.respond(call.user.tracking.weights.weights()) }

    put("/api/weights/{date}") { call.respond(call.user.tracking.weights.setWeight(call.parameters["date"]!!, call.receive<Double>())) }

    delete("/api/weights/{date}") { call.respond(call.user.tracking.weights.deleteWeight(call.parameters["date"]!!)) }
}

private fun ApplicationCall.logId(): Long = parameters["id"]?.toLongOrNull() ?: throw IllegalArgumentException("Log id must be a number")

private fun ApplicationCall.comboId(): Long = parameters["id"]?.toLongOrNull() ?: throw IllegalArgumentException("Combo id must be a number")
