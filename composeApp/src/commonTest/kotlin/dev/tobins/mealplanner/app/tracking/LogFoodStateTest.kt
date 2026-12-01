package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.DailyTargets
import dev.tobins.mealplanner.api.DayView
import dev.tobins.mealplanner.api.LogEntry
import dev.tobins.mealplanner.api.LogFoodInput
import dev.tobins.mealplanner.api.LoggedFood
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.app.ui.AppError
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** What the log's food screen sends, without drawing it. */
class LogFoodStateTest {
    private val date = "2026-11-18"
    private val sent = MealFoodInput(4, 3.0, "piece")
    private val entry = LogEntry(id = 9, date = date, description = "2 Banana", kcal = 180.0, proteinG = 2.0, food = LoggedFood(4, "Banana", 2.0, "piece"))

    /** A server that answers the day with the title of the call it was asked, so a test sees which call it was. */
    private class FakeServer : LogFoodServer {
        val asked = mutableListOf<String>()
        var failure: Exception? = null

        private fun answer(call: String): DayView {
            asked += call
            failure?.let { throw it }
            return DayView(call, call, 0, DailyTargets(2000, 120), emptyList(), emptyList(), 0.0, 0.0, 0.0, 0.0)
        }

        override suspend fun logPickedFood(input: LogFoodInput) = answer("log $input")
        override suspend fun changeLoggedFood(id: Long, food: MealFoodInput) = answer("change $id $food")
        override suspend fun deleteLog(id: Long) {
            answer("delete $id")
        }
        override suspend fun day(date: String) = answer("day $date")
    }

    @Test
    fun aFoodForTheDayIsLoggedAndTheDayTheServerAnswersIsReturned() = runTest {
        val server = FakeServer()

        val day = LogFoodState(server, LogFoodPlace(date)).save(sent)

        assertEquals(listOf("log ${LogFoodInput(date, 4, 3.0, "piece")}"), server.asked)
        assertEquals(server.asked.single(), day.date)
    }

    @Test
    fun aLoggedFoodIsChangedAndTakenOutWithTheDayAskedForAfterwards() = runTest {
        val server = FakeServer()
        val state = LogFoodState(server, LogFoodPlace(date, entry))

        state.save(sent)
        val day = state.remove()

        assertEquals(listOf("change 9 $sent", "delete 9", "day $date"), server.asked)
        assertEquals("day $date", day.date)
    }

    @Test
    fun aRefusalIsThrownOnForTheFoodScreenToSay() = runTest {
        val server = FakeServer().apply { failure = AppError("That food is gone") }

        val thrown = assertFailsWith<AppError> { LogFoodState(server, LogFoodPlace(date, entry)).save(sent) }

        assertEquals("That food is gone", thrown.message)
    }

    @Test
    fun aFailedRemovalDoesNotAskForTheDay() = runTest {
        val server = FakeServer().apply { failure = AppError("Gone already") }

        assertFailsWith<AppError> { LogFoodState(server, LogFoodPlace(date, entry)).remove() }

        assertEquals(listOf("delete 9"), server.asked)
    }
}
