package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.DayView
import dev.tobins.mealplanner.api.LogFoodInput
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.day
import dev.tobins.mealplanner.app.deleteLog

/**
 * What the log's food screen asks of the server, so that [LogFoodState] is tested with a server that answers what a test
 * says. Like the [ApiClient] calls they stand for, they throw when the call fails.
 */
internal interface LogFoodServer {
    suspend fun logPickedFood(input: LogFoodInput): DayView

    suspend fun changeLoggedFood(id: Long, food: MealFoodInput): DayView

    suspend fun deleteLog(id: Long)

    suspend fun day(date: String): DayView
}

/** The log's food screen's server: the calls of `TrackingCalls.kt` and `SharedApiCalls.kt` on this client. */
internal fun ApiClient.logFoodServer(): LogFoodServer {
    val api = this
    return object : LogFoodServer {
        override suspend fun logPickedFood(input: LogFoodInput) = api.logPickedFood(input)
        override suspend fun changeLoggedFood(id: Long, food: MealFoodInput) = api.changeLoggedFood(id, food)
        override suspend fun deleteLog(id: Long) = api.deleteLog(id)
        override suspend fun day(date: String) = api.day(date)
    }
}
