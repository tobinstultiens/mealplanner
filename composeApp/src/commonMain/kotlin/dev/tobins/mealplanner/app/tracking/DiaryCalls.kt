package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.Combo
import dev.tobins.mealplanner.api.ComboFromGroupInput
import dev.tobins.mealplanner.api.DiaryCopied
import dev.tobins.mealplanner.api.DiaryCopyInput
import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.DiaryRemoveInput
import dev.tobins.mealplanner.api.DiaryRemoved
import dev.tobins.mealplanner.api.DiaryRestoreInput
import dev.tobins.mealplanner.api.EntryPlaceInput
import dev.tobins.mealplanner.api.EntryTimeInput
import dev.tobins.mealplanner.api.LogUsualInput
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.ScannedFood
import dev.tobins.mealplanner.api.UsualAround
import dev.tobins.mealplanner.api.UsualLogged
import dev.tobins.mealplanner.app.ApiClient
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType

/*
 * The diary's server calls (issue 465's routes): a day by time of day, and the changes to one of its entries, each of
 * which answers the day as it is then. They are extensions of [ApiClient], as the other `*Calls.kt` are.
 */

suspend fun ApiClient.diaryDay(date: String): DiaryDay = http.get("api/diary/$date").body()

/** Entry [id] moved to [time] (`HH:mm`) on its own date. */
suspend fun ApiClient.changeEntryTime(id: Long, time: String): DiaryDay = http.put("api/diary/entries/$id/time") {
    contentType(ContentType.Application.Json)
    setBody(EntryTimeInput(time))
}.body()

/** Entry [id] as [food] instead, recounted by the server; 409 when its food is gone. */
suspend fun ApiClient.changeEntryAmount(id: Long, food: MealFoodInput): DiaryDay = http.put("api/diary/entries/$id/food") {
    contentType(ContentType.Application.Json)
    setBody(food)
}.body()

suspend fun ApiClient.removeEntry(id: Long): DiaryDay = http.delete("api/diary/entries/$id").body()

/** What is usually eaten around the hour of [time] (`HH:mm`) on [date], for the diary's "Usual around". */
suspend fun ApiClient.usualAround(date: String, time: String): UsualAround = http.get("api/diary/usual") {
    parameter("date", date)
    parameter("time", time)
}.body()

/** The [foods] of [input] logged as one group of its day, which the group is named after when it has a name; answers the day and the ids of the entries it created. */
suspend fun ApiClient.logUsual(input: LogUsualInput): UsualLogged = http.post("api/diary/usual") {
    contentType(ContentType.Application.Json)
    setBody(input)
}.body()

/** The account's own food of [barcode] (digits only, issue 523) with how it was logged; its food is null when the account has none. */
suspend fun ApiClient.scannedFood(barcode: String): ScannedFood = http.get("api/diary/barcode/$barcode").body()

/** The meal [groupId] copied to [input]'s day and time (issue 524); answers that day and the ids of the copy's entries. */
suspend fun ApiClient.copyMeal(groupId: Long, input: DiaryCopyInput): DiaryCopied = http.post("api/diary/groups/$groupId/copy") {
    contentType(ContentType.Application.Json)
    setBody(input)
}.body()

/** Entry [id] copied to [input]'s day and time, in a group of its own; answers that day and the copy's id. */
suspend fun ApiClient.copyEntry(id: Long, input: DiaryCopyInput): DiaryCopied = http.post("api/diary/entries/$id/copy") {
    contentType(ContentType.Application.Json)
    setBody(input)
}.body()

/** Entry [id] moved to [input]'s day and time, into its group when one is named and still there; answers that day. */
suspend fun ApiClient.placeEntry(id: Long, input: EntryPlaceInput): DiaryDay = http.put("api/diary/entries/$id/place") {
    contentType(ContentType.Application.Json)
    setBody(input)
}.body()

/** The entries of [input] removed, those not there left alone; answers its day and each entry removed as it was. */
suspend fun ApiClient.removeEntries(input: DiaryRemoveInput): DiaryRemoved = http.post("api/diary/remove") {
    contentType(ContentType.Application.Json)
    setBody(input)
}.body()

/** What the removal of key [DiaryRestoreInput.key] took, put back as it was by the server; answers the day it is on. */
suspend fun ApiClient.restoreEntries(input: DiaryRestoreInput): DiaryDay = http.post("api/diary/restore") {
    contentType(ContentType.Application.Json)
    setBody(input)
}.body()

/** A new combo named [input]'s name of the foods of the diary's group [ComboFromGroupInput.groupId]. */
suspend fun ApiClient.comboFromGroup(input: ComboFromGroupInput): Combo = http.post("api/combos/from-group") {
    contentType(ContentType.Application.Json)
    setBody(input)
}.body()

/** Deletes the account's combo [id]; what was logged from it stays. */
suspend fun ApiClient.deleteCombo(id: Long) {
    http.delete("api/combos/$id")
}
