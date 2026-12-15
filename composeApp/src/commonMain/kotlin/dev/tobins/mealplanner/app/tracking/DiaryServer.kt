package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.DiaryDay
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
    }
}
