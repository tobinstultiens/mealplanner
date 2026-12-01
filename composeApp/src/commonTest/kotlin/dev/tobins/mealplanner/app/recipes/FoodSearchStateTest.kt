package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.Food
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.ui.Load
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What the ingredient search's NEVO foods load and show while that runs or fails, without drawing it. */
@OptIn(ExperimentalCoroutinesApi::class)
class FoodSearchStateTest {
    private fun food(code: Int, en: String) = Food(code, en, en, null, "g", FoodBasis.PER_100_G, Nutrition(100.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0))

    private val rice = food(1, "Rice")
    private val riceMilk = food(2, "Rice milk")

    /** A server that answers after 50 ms with the foods it holds for the query, and remembers each query asked. */
    private class FakeServer(val foods: Map<String, List<Food>>) : FoodSearchServer {
        val asked = mutableListOf<String>()
        var failure: Exception? = null

        override suspend fun searchFoods(query: String): List<Food> {
            asked += query
            delay(50)
            failure?.let { throw it }
            return foods[query].orEmpty()
        }
    }

    private val server = FakeServer(mapOf("rice" to listOf(rice, riceMilk), "rice milk" to listOf(riceMilk)))

    @Test
    fun aSearchAsksTheServerOnlyAfterAPauseInTyping() = runTest {
        val state = FoodSearchState(server)
        backgroundScope.launch { state.search("rice") }

        advanceTimeBy(299)
        runCurrent()
        assertEquals(emptyList(), server.asked)
        assertEquals(emptyList(), state.foods)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("rice"), server.asked)
        assertEquals(emptyList(), state.foods, "the server has not answered yet")
        advanceTimeBy(50)
        runCurrent()
        assertEquals(listOf(rice, riceMilk), state.foods)
        assertNull(state.failed)
    }

    @Test
    fun typingOnCancelsTheSearchBeforeAndAsksOnlyForTheLastText() = runTest {
        val state = FoodSearchState(server)
        val first = launch { state.search("rice") }
        advanceTimeBy(200)
        first.cancel()
        val second = launch { state.search(" rice milk ") }
        advanceUntilIdle()

        assertEquals(listOf("rice milk"), server.asked, "the text is trimmed, and the one typed over is never asked")
        assertEquals(listOf(riceMilk), state.foods)
        second.join()
    }

    @Test
    fun aSearchCancelledWhileTheServerAnswersShowsNothingOfIt() = runTest {
        val state = FoodSearchState(server)
        val first = launch { state.search("rice") }
        advanceTimeBy(320)
        first.cancel()
        advanceUntilIdle()

        assertEquals(listOf("rice"), server.asked)
        assertEquals(emptyList(), state.foods)
        assertNull(state.failed)
    }

    @Test
    fun aTextUnderTwoLettersAsksNothingAndClearsWhatWasFound() = runTest {
        val state = FoodSearchState(server)
        state.search("rice")
        assertEquals(2, state.foods.size)

        state.search(" r ")

        assertEquals(emptyList(), state.foods)
        assertNull(state.failed)
        assertEquals(listOf("rice"), server.asked)
    }

    @Test
    fun aFailedSearchKeepsWhatWasFoundAndSaysWhyUntilTheNextOneWorks() = runTest {
        val state = FoodSearchState(server)
        state.search("rice")

        server.failure = AppError("Search is down.")
        state.search("rice milk")
        assertEquals(Load.Failed("Search is down."), state.failed)
        assertEquals(listOf(rice, riceMilk), state.foods)

        server.failure = null
        state.search("rice milk")
        assertNull(state.failed)
        assertEquals(listOf(riceMilk), state.foods)
    }
}
