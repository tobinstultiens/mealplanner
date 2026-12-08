package dev.tobins.mealplanner.app.plan

import dev.tobins.mealplanner.api.DinnerSuggestions
import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.PlannedMeal
import dev.tobins.mealplanner.api.WeekPlan
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.ui.Load
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What "Another recipe" loads, sends and shows while that runs or fails, without drawing it. */
@OptIn(ExperimentalCoroutinesApi::class)
class AnotherDinnerStateTest {
    private val meal = PlannedMeal(2, MealSlot.DINNER, 7, "Chicken", 1.0, 810.0, 55.0)

    private class Screen(val server: FakePlanningServer, val state: AnotherDinnerState, val said: MutableList<String>, val changed: MutableList<WeekPlan>)

    /** A screen for [meal], whose [say] shows each sentence for 4 seconds, as a snackbar does. */
    private fun TestScope.screen(server: FakePlanningServer = FakePlanningServer()): Screen {
        val said = mutableListOf<String>()
        val changed = mutableListOf<WeekPlan>()
        val state = AnotherDinnerState(server, this, MONDAY, meal, { Strings.English }, { said += it; delay(4000) }, { changed += it })
        return Screen(server, state, said, changed)
    }

    @Test
    fun theSuggestionsLeaveOutTheMealsOwnRecipeButASearchFindsIt() = runTest {
        val screen = screen()

        screen.state.loadSuggestions(listOf(5), null)
        screen.state.loadSuggestions(listOf(5), "chick")

        assertEquals(
            listOf("suggestions $MONDAY seen=[5, 7] count=6 query=null", "suggestions $MONDAY seen=[5] count=6 query=chick"),
            screen.server.asked,
        )
        assertEquals(listOf(1L, 2L), (screen.state.page as Load.Ready).value.suggestions.map { it.recipeId })
        assertFalse(screen.state.oldServer)
    }

    @Test
    fun aSearchWaitsForTheTypingToPause() = runTest {
        val screen = screen()

        val job = backgroundLoad(screen, "chi")
        advanceTimeBy(299)
        runCurrent()
        assertEquals(emptyList(), screen.server.asked)

        advanceUntilIdle()
        job.join()
        assertEquals(1, screen.server.asked.size)
    }

    private fun TestScope.backgroundLoad(screen: Screen, query: String) = launch { screen.state.loadSuggestions(emptyList(), query) }

    @Test
    fun aServerFromBeforeTheSuggestionsIsSaidAndShowsNone() = runTest {
        val screen = screen(FakePlanningServer().apply { suggestions = null })

        screen.state.loadSuggestions(emptyList(), null)

        assertTrue(screen.state.oldServer)
        assertEquals(Load.Ready(DinnerSuggestions(emptyList(), more = false)), screen.state.page)
    }

    @Test
    fun aFailedLoadIsShownAsFailedAndRetryAsksAgain() = runTest {
        val screen = screen()
        screen.server.failing["suggestions $MONDAY seen=[7] count=6 query=null"] = AppError("Set up your profile first.")

        screen.state.loadSuggestions(emptyList(), null)

        assertEquals(Load.Failed("Set up your profile first."), screen.state.page)
        assertFalse(screen.state.oldServer)
        screen.state.rescore()
        assertEquals(1, screen.state.rescored)
    }

    @Test
    fun choosingARecipePutsItInTheMealAndLeavesWithThePlan() = runTest {
        val screen = screen()

        screen.state.choose(9)
        runCurrent()
        assertTrue(screen.state.busy)
        advanceUntilIdle()

        assertEquals(listOf("chooseRecipe 2 DINNER 9"), screen.server.asked)
        assertEquals(listOf(screen.server.plan), screen.changed)
        assertFalse(screen.state.busy)
    }

    @Test
    fun theWeeksPlannerCanChooseInsteadAndATapWhileAChangeRunsIsNotSent() = runTest {
        val screen = screen()

        screen.state.letPlannerChoose()
        runCurrent()
        screen.state.choose(9)
        advanceUntilIdle()

        assertEquals(listOf("reroll 2 DINNER"), screen.server.asked)
        assertEquals(1, screen.changed.size)
    }

    @Test
    fun aServerFromBeforeTheRouteSaysSoAndStays() = runTest {
        val screen = screen(FakePlanningServer().apply { plan = null })

        screen.state.choose(9)
        advanceUntilIdle()

        assertEquals(listOf(Strings.English(PlanMsg.PLAN_CHOOSE_UNSUPPORTED)), screen.said)
        assertEquals(emptyList(), screen.changed)
        assertFalse(screen.state.busy)
    }

    @Test
    fun aFailedChangeSaysSoAndLeavesNothingChanged() = runTest {
        val screen = screen()
        screen.server.failing["chooseRecipe 2 DINNER 9"] = IOException("Unable to resolve host")

        screen.state.choose(9)
        advanceTimeBy(1000)

        assertEquals(listOf("The server could not be reached."), screen.said)
        assertEquals(emptyList(), screen.changed)
        assertTrue(screen.state.busy, "as before, the buttons wait until the sentence has gone")
        advanceUntilIdle()
        assertFalse(screen.state.busy)
    }

    @Test
    fun hidingARecipeAsksForTheSuggestionsAgainAndDoesNotWaitForAChange() = runTest {
        val screen = screen()

        screen.state.letPlannerChoose()
        runCurrent()
        screen.state.hide(6)
        advanceUntilIdle()

        assertEquals(listOf("reroll 2 DINNER", "hide 6 true"), screen.server.asked)
        assertEquals(1, screen.state.rescored)
    }

    @Test
    fun aFailedHidingSaysSoAndKeepsTheSuggestions() = runTest {
        val screen = screen()
        screen.server.failing["hide 6 true"] = AppError("Not now.")

        screen.state.hide(6)
        advanceUntilIdle()

        assertEquals(listOf("Not now."), screen.said)
        assertEquals(0, screen.state.rescored)
    }

    @Test
    fun aChoiceWithoutAnAnswerInTimeSaysItMayHaveBeenMadeAndStays() = runTest {
        val screen = screen()
        // The server puts the recipe in the meal, but answers after the app's 30 seconds (issue 437); the Plan asks for its
        // week again when the person goes back to it.
        screen.server.tooLate += "chooseRecipe 2 DINNER 9"

        screen.state.choose(9)
        advanceUntilIdle()

        assertEquals(listOf("No answer from the server. It may have been saved all the same."), screen.said)
        assertEquals(emptyList(), screen.changed)
        assertFalse(screen.state.busy)
    }
}
