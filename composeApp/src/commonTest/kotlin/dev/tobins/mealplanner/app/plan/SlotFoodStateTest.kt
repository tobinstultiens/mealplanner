package dev.tobins.mealplanner.app.plan

import dev.tobins.mealplanner.api.DailyTargets
import dev.tobins.mealplanner.api.MealFood
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.WeekPlan
import dev.tobins.mealplanner.app.ui.AppError
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** What the foods screen of a slot sends, without drawing it. */
class SlotFoodStateTest {
    private val monday = "2026-11-16"
    private val food = MealFood(12, 4, "Banana", 2.0, "piece")
    private val sent = MealFoodInput(4, 3.0, "piece")

    /** A server that answers the week with the title of the call it was asked, so a test sees which call it was. */
    private class FakeServer : SlotFoodServer {
        val asked = mutableListOf<String>()
        var failure: Exception? = null

        private fun answer(call: String): WeekPlan {
            asked += call
            failure?.let { throw it }
            return WeekPlan(call, DailyTargets(2000, 120), emptyList(), emptyList())
        }

        override suspend fun addFood(weekStart: String, day: Int, slot: MealSlot, food: MealFoodInput) = answer("add $weekStart $day $slot $food")
        override suspend fun changeFood(weekStart: String, day: Int, slot: MealSlot, id: Long, food: MealFoodInput) =
            answer("change $weekStart $day $slot $id $food")
        override suspend fun removeFood(weekStart: String, day: Int, slot: MealSlot, id: Long) = answer("remove $weekStart $day $slot $id")
    }

    @Test
    fun aFoodForAFreeSlotIsAddedAndTheWeekTheServerAnswersIsReturned() = runTest {
        val server = FakeServer()

        val week = SlotFoodState(server, monday, FoodPlace(1, MealSlot.LUNCH)).save(sent)

        assertEquals(listOf("add $monday 1 LUNCH $sent"), server.asked)
        assertEquals("add $monday 1 LUNCH $sent", week.weekStart)
    }

    @Test
    fun aFoodPlannedAlreadyIsChangedAndCanBeTakenOut() = runTest {
        val server = FakeServer()
        val state = SlotFoodState(server, monday, FoodPlace(1, MealSlot.LUNCH, food))

        state.save(sent)
        val week = state.remove()

        assertEquals(listOf("change $monday 1 LUNCH 12 $sent", "remove $monday 1 LUNCH 12"), server.asked)
        assertEquals("remove $monday 1 LUNCH 12", week.weekStart)
    }

    @Test
    fun aRefusalIsThrownOnForTheFoodScreenToSay() = runTest {
        val server = FakeServer().apply { failure = AppError("That meal was skipped.") }

        val thrown = assertFailsWith<AppError> { SlotFoodState(server, monday, FoodPlace(1, MealSlot.LUNCH, food)).save(sent) }

        assertEquals("That meal was skipped.", thrown.message)
    }
}
