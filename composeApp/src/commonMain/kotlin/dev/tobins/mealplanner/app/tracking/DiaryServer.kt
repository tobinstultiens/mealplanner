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
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.LogUsualInput
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.UsualAround
import dev.tobins.mealplanner.api.UsualLogged
import dev.tobins.mealplanner.api.WeekPicks
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.ingredients
import dev.tobins.mealplanner.app.recipes.logPickServing
import dev.tobins.mealplanner.app.recipes.weekPicks

/**
 * What the diary asks of the server, so that [DiaryState] is tested with a server that answers what a test says. Like
 * the [ApiClient] calls they stand for, they throw when the call fails; the state turns that into what the screen shows.
 * A change answers the day its entry is on, as it is then. The week's picks and logging a serving of one are the calls of
 * `PicksCalls.kt` (the recipes' feature, which the diary may use).
 */
internal interface DiaryServer {
    suspend fun day(date: String): DiaryDay

    suspend fun changeTime(id: Long, time: String): DiaryDay

    suspend fun changeAmount(id: Long, food: MealFoodInput): DiaryDay

    suspend fun remove(id: Long): DiaryDay

    /** The account's ingredients, to tell which food of an entry can be edited and to open it. */
    suspend fun ingredients(): List<Ingredient>

    /** The recipes picked for the week starting on Monday [week]. */
    suspend fun picks(week: String): WeekPicks

    /** One serving of pick [pickId] eaten on [date], now; answers that day. */
    suspend fun logPick(date: String, pickId: Long): DiaryDay

    /** What is usually eaten around the hour of [time] (`HH:mm`) on [date]. */
    suspend fun usual(date: String, time: String): UsualAround

    /** The foods of [input] logged as one group; answers that day and the ids of the entries it created. */
    suspend fun logUsual(input: LogUsualInput): UsualLogged

    /** The meal [groupId] copied to a day and time (issue 524); answers that day and the copy's entries. */
    suspend fun copyMeal(groupId: Long, input: DiaryCopyInput): DiaryCopied

    /** Entry [id] copied to a day and time; answers that day and the copy. */
    suspend fun copyEntry(id: Long, input: DiaryCopyInput): DiaryCopied

    /** Entry [id] moved to a day and time; answers that day. */
    suspend fun placeEntry(id: Long, input: EntryPlaceInput): DiaryDay

    /** Entries removed, those not there left alone; answers the day asked for, the ids removed and the key "Undo" sends. */
    suspend fun removeEntries(input: DiaryRemoveInput): DiaryRemoved

    /** What the removal of a key took, put back by the server; answers the day it is on. */
    suspend fun restoreEntries(input: DiaryRestoreInput): DiaryDay

    /** A new combo of a group's foods. */
    suspend fun comboFromGroup(input: ComboFromGroupInput): Combo

    /** The combo [id] deleted. */
    suspend fun deleteCombo(id: Long)
}

/** The diary's server: the calls of `DiaryCalls.kt` on this client. */
internal fun ApiClient.diaryServer(): DiaryServer {
    val api = this
    return object : DiaryServer {
        override suspend fun day(date: String) = api.diaryDay(date)
        override suspend fun changeTime(id: Long, time: String) = api.changeEntryTime(id, time)
        override suspend fun changeAmount(id: Long, food: MealFoodInput) = api.changeEntryAmount(id, food)
        override suspend fun remove(id: Long) = api.removeEntry(id)
        override suspend fun ingredients() = api.ingredients()
        override suspend fun picks(week: String) = api.weekPicks(week)
        override suspend fun logPick(date: String, pickId: Long) = api.logPickServing(date, pickId)
        override suspend fun usual(date: String, time: String) = api.usualAround(date, time)
        override suspend fun logUsual(input: LogUsualInput) = api.logUsual(input)
        override suspend fun copyMeal(groupId: Long, input: DiaryCopyInput) = api.copyMeal(groupId, input)
        override suspend fun copyEntry(id: Long, input: DiaryCopyInput) = api.copyEntry(id, input)
        override suspend fun placeEntry(id: Long, input: EntryPlaceInput) = api.placeEntry(id, input)
        override suspend fun removeEntries(input: DiaryRemoveInput) = api.removeEntries(input)
        override suspend fun restoreEntries(input: DiaryRestoreInput) = api.restoreEntries(input)
        override suspend fun comboFromGroup(input: ComboFromGroupInput) = api.comboFromGroup(input)
        override suspend fun deleteCombo(id: Long) = api.deleteCombo(id)
    }
}
