package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.app.ApiClient

/**
 * What the diary asks of the server, so that [DiaryState] is tested with a server that answers what a test says. Like
 * the [ApiClient] calls they stand for, they throw when the call fails; the state turns that into what the screen shows.
 * A change answers the day its entry is on, as it is then.
 */
internal interface DiaryServer {
    suspend fun day(date: String): DiaryDay

    suspend fun changeTime(id: Long, time: String): DiaryDay

    suspend fun changeAmount(id: Long, food: MealFoodInput): DiaryDay

    suspend fun remove(id: Long): DiaryDay
}

/** The diary's server: the calls of `DiaryCalls.kt` on this client. */
internal fun ApiClient.diaryServer(): DiaryServer {
    val api = this
    return object : DiaryServer {
        override suspend fun day(date: String) = api.diaryDay(date)
        override suspend fun changeTime(id: Long, time: String) = api.changeEntryTime(id, time)
        override suspend fun changeAmount(id: Long, food: MealFoodInput) = api.changeEntryAmount(id, food)
        override suspend fun remove(id: Long) = api.removeEntry(id)
    }
}
