package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.ui.Load
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the recipe picker loads and shows while that runs or fails, without drawing it. */
@OptIn(ExperimentalCoroutinesApi::class)
class RecipePickerStateTest {
    private val soup = bankRecipe(1, "Soup")

    private class FakeServer : RecipePickerServer {
        var asked = 0
        var recipes = emptyList<RecipeSummary>()
        var failure: Exception? = null

        override suspend fun recipes(): List<RecipeSummary> {
            asked++
            delay(100)
            failure?.let { throw it }
            return recipes
        }
    }

    @Test
    fun myRecipesAreLoadedAfterASpinner() = runTest {
        val server = FakeServer().apply { recipes = listOf(soup) }
        val state = RecipePickerState(server)
        assertEquals(Load.Loading, state.recipes)

        backgroundScope.launch { state.fetch() }
        runCurrent()
        assertEquals(Load.Loading, state.recipes)
        advanceTimeBy(150)

        assertEquals(Load.Ready(listOf(soup)), state.recipes)
        assertEquals(1, server.asked)
    }

    @Test
    fun aFailedLoadSaysWhyAndTheRetryShowsTheSpinnerAgain() = runTest {
        val server = FakeServer().apply { failure = IOException("Unable to resolve host"); recipes = listOf(soup) }
        val state = RecipePickerState(server)
        state.fetch()
        assertTrue(state.recipes is Load.Failed)

        server.failure = null
        backgroundScope.launch { state.fetch() }
        runCurrent()
        assertEquals(Load.Loading, state.recipes)
        advanceTimeBy(150)

        assertEquals(Load.Ready(listOf(soup)), state.recipes)
    }

    @Test
    fun aPickThatFailsIsSaidInTheDialogAndOneThatWorksClearsIt() = runTest {
        val state = RecipePickerState(FakeServer())
        val picked = mutableListOf<Long>()

        state.pick(soup) { throw AppError("The meal is locked.") }
        assertEquals("The meal is locked.", state.error)

        state.pick(soup) { picked += it.id }
        assertNull(state.error)
        assertEquals(listOf(1L), picked)
    }
}
