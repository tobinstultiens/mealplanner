package dev.tobins.mealplanner.app.plan

import dev.tobins.mealplanner.api.DailyTargets
import dev.tobins.mealplanner.api.DinnerPick
import dev.tobins.mealplanner.api.DinnerSuggestion
import dev.tobins.mealplanner.api.DinnerSuggestions
import dev.tobins.mealplanner.api.HiddenRecipe
import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.PlanDay
import dev.tobins.mealplanner.api.PlannedMeal
import dev.tobins.mealplanner.api.PlanningTotals
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.api.SuggestionGround
import dev.tobins.mealplanner.api.WeekPlan
import dev.tobins.mealplanner.api.WeekPlanning
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.ui.Load
import io.ktor.client.plugins.HttpRequestTimeoutException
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal const val MONDAY = "2026-11-16"

private fun planningOf(picks: List<DinnerPick> = emptyList(), hidden: List<HiddenRecipe> = emptyList()) = WeekPlanning(
    MONDAY, DailyTargets(2000, 120), listOf(0, 1), picks, hidden,
    PlanningTotals(picks.size, null, null, 0.0, 0.0, 0.0, 0.0, 0.0),
)

private fun pickOf(id: Long) = DinnerPick(id, "Dinner $id", 1.0, 700.0, 40.0)

private fun suggestionOf(id: Long) = DinnerSuggestion(id, "Dinner $id", listOf(SuggestionGround.ON_OFFER), 1.0, 700.0, 40.0, 8.0)

/**
 * A server for the planning screens that answers after [latency] ms, remembers what it was asked in order, and keeps
 * the choices it was sent, as the real one does.
 */
internal class FakePlanningServer : PlanningServer {
    val asked = mutableListOf<String>()
    var latency = 100L

    /** The call, by its name, that fails with this; the others go on answering. */
    val failing = mutableMapOf<String, Exception>()
        /** The calls, by name, that are made but answered after the client's limit, which fails them as it does on every platform. */
        val tooLate = mutableSetOf<String>()
    var planning: WeekPlanning? = planningOf()
    var suggestions: DinnerSuggestions? = DinnerSuggestions(listOf(suggestionOf(1), suggestionOf(2)), more = true)
    var recipes = emptyList<RecipeSummary>()
    var plan: WeekPlan? = WeekPlan(MONDAY, DailyTargets(2000, 120), listOf(PlanDay(MONDAY, emptyList(), 0.0, 0.0)), emptyList())

    private suspend fun <T> call(name: String, answer: () -> T): T {
        asked += name
        delay(latency)
        failing[name]?.let { throw it }
        return answer().also { if (name in tooLate) throw HttpRequestTimeoutException("http://server/$name", 30_000) }
    }

    override suspend fun planning(weekStart: String) = call("planning $weekStart") { planning }

    override suspend fun dinnerSuggestions(weekStart: String, seen: Collection<Long>, count: Int, query: String?) =
        call("suggestions $weekStart seen=${seen.toList()} count=$count query=$query") { suggestions }

    override suspend fun chooseDinner(weekStart: String, recipeId: Long, chosen: Boolean) = call("choose $recipeId $chosen") {
        val now = planning!!
        planningOf(if (chosen) now.picks + pickOf(recipeId) else now.picks.filter { it.recipeId != recipeId }, now.notThisWeek).also { planning = it }
    }

    override suspend fun hideForWeek(weekStart: String, recipeId: Long, hidden: Boolean) = call("hide $recipeId $hidden") {
        val now = planning!!
        planningOf(now.picks, if (hidden) now.notThisWeek + HiddenRecipe(recipeId, "Dinner $recipeId") else now.notThisWeek.filter { it.recipeId != recipeId }).also { planning = it }
    }

    override suspend fun planningDone(weekStart: String) = call("done $weekStart") { plan!! }

    override suspend fun generatePlan(weekStart: String) = call("generate $weekStart") { plan!! }

    override suspend fun myRecipes() = call("recipes") { recipes }

    override suspend fun rerollMeal(weekStart: String, day: Int, slot: MealSlot) = call("reroll $day $slot") { plan!! }

    override suspend fun chooseRecipe(weekStart: String, day: Int, slot: MealSlot, recipeId: Long) = call("chooseRecipe $day $slot $recipeId") { plan }
}

/** What the planning screen loads, sends and shows while that runs or fails, without drawing it. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlanningStateTest {
    private class Screen(val server: FakePlanningServer, val state: PlanningState, val said: MutableList<String>, val planned: MutableList<WeekPlan>)

    /** A screen of the week of [MONDAY], whose [say] shows each sentence for 4 seconds, as a snackbar does. */
    private fun TestScope.screen(server: FakePlanningServer = FakePlanningServer()): Screen {
        val said = mutableListOf<String>()
        val planned = mutableListOf<WeekPlan>()
        return Screen(server, PlanningState(server, this, MONDAY, { said += it; delay(4000) }, { planned += it }), said, planned)
    }

    /** Asks for the suggestions again, as the screen does whenever [PlanningState.rescored] changes. */
    private suspend fun Screen.suggestionsAgain() = state.loadSuggestions(emptyList(), null)

    private fun Screen.planned() = (state.planning as Load.Ready).value

    /** A screen whose planning is loaded, with what that asked forgotten. */
    private suspend fun TestScope.loaded(server: FakePlanningServer = FakePlanningServer()): Screen = screen(server).also {
        it.state.loadPlanning()
        it.server.asked.clear()
    }

    @Test
    fun theWeeksChoicesAreLoadedAndShown() = runTest {
        val screen = screen(FakePlanningServer().apply { planning = planningOf(listOf(pickOf(3))) })

        assertEquals(Load.Loading, screen.state.planning)
        screen.state.loadPlanning()

        assertEquals(listOf(3L), (screen.state.planning as Load.Ready).value?.picks?.map { it.recipeId })
        assertEquals(listOf("planning $MONDAY"), screen.server.asked)
    }

    @Test
    fun aServerFromBeforeTheScreenGivesNoPlanningAndNoSuggestions() = runTest {
        val screen = screen(FakePlanningServer().apply { planning = null; suggestions = null })

        screen.state.loadPlanning()
        screen.state.loadSuggestions(emptyList(), null)

        assertEquals(Load.Ready(null), screen.state.planning)
        assertEquals(Load.Ready(DinnerSuggestions(emptyList(), more = false)), screen.state.page)
    }

    @Test
    fun theSuggestionsAreAskedForSixAfterTheOnesSeen() = runTest {
        val screen = screen()

        screen.state.loadSuggestions(listOf(5, 6), null)

        assertEquals(listOf("suggestions $MONDAY seen=[5, 6] count=6 query=null"), screen.server.asked)
        assertEquals(listOf(1L, 2L), (screen.state.page as Load.Ready).value.suggestions.map { it.recipeId })
    }

    @Test
    fun aSearchWaitsForTheTypingToPauseSoThatAWordIsOneRequest() = runTest {
        val screen = screen()

        // Each key cancels the load before it, as the composable's effect does when its key changes.
        val typing = launchLoad(screen, "ch")
        advanceTimeBy(200)
        typing.cancel()
        val typed = launchLoad(screen, "chi")
        advanceTimeBy(299)
        runCurrent()
        assertEquals(emptyList(), screen.server.asked, "nothing is asked while the typing goes on")

        advanceUntilIdle()
        typed.join()
        assertEquals(listOf("suggestions $MONDAY seen=[] count=6 query=chi"), screen.server.asked)
    }

    private fun TestScope.launchLoad(screen: Screen, query: String) = launch { screen.state.loadSuggestions(emptyList(), query) }

    @Test
    fun aFailedLoadOfTheSuggestionsIsShownAsFailedAndAsksAgainOnRetry() = runTest {
        val screen = screen()
        screen.server.failing["suggestions $MONDAY seen=[] count=6 query=null"] = AppError("Set up your profile first.")

        screen.state.loadSuggestions(emptyList(), null)
        assertEquals(Load.Failed("Set up your profile first."), screen.state.page)

        assertEquals(0, screen.state.rescored)
        screen.state.rescore()
        assertEquals(1, screen.state.rescored, "the screen's load of the suggestions is keyed on this")
    }

    @Test
    fun aFailedLoadOfThePlanningIsShownAsFailedAndReloadAsksAgain() = runTest {
        val screen = screen()
        screen.server.failing["planning $MONDAY"] = IOException("Unable to resolve host")

        screen.state.loadPlanning()

        assertTrue(screen.state.planning is Load.Failed)
        screen.state.reload()
        assertEquals(1, screen.state.reloads)
    }

    @Test
    fun myRecipesAreKeptAndAFailureToLoadThemLeavesThemAsTheyWere() = runTest {
        val screen = screen()
        assertNull(screen.state.myRecipes)
        screen.server.failing["recipes"] = IOException("Unable to resolve host")
        screen.state.loadMyRecipes()
        assertNull(screen.state.myRecipes)
        assertTrue(screen.said.isEmpty(), "the screen works without them and says nothing")

        screen.server.failing.clear()
        screen.state.loadMyRecipes()
        assertEquals(emptyList(), screen.state.myRecipes)
    }

    @Test
    fun choosingADinnerAsksForTheSuggestionsAgainAndShowsTheAnswerWithThem() = runTest {
        val screen = loaded()

        screen.state.choose(4)
        runCurrent()
        assertTrue(screen.state.busy, "the buttons wait while the change runs")
        advanceUntilIdle()
        assertEquals(1, screen.state.rescored)
        screen.suggestionsAgain()

        assertEquals(listOf(4L), screen.planned()?.picks?.map { it.recipeId })
        assertFalse(screen.state.busy)
        assertEquals(listOf("choose 4 true", "suggestions $MONDAY seen=[] count=6 query=null"), screen.server.asked)
    }

    @Test
    fun aChangesAnswerWaitsForTheSuggestionsAskedForAfterItSoTheRowsUnderThemDoNotMoveOnceShown() = runTest {
        val server = FakePlanningServer()
        val screen = loaded(server)
        screen.suggestionsAgain()

        screen.state.hide(2)
        advanceUntilIdle()
        // Answered, and the suggestions asked for again: nothing of it shows yet, and the buttons wait (issue 433).
        assertEquals(1, screen.state.rescored)
        assertEquals(emptyList(), screen.planned()?.notThisWeek)
        assertTrue(screen.state.busy)

        server.suggestions = DinnerSuggestions(listOf(suggestionOf(1), suggestionOf(3)), more = true)
        screen.suggestionsAgain()

        // The hidden recipe's row and the page without it come in one go.
        assertEquals(listOf(2L), screen.planned()?.notThisWeek?.map { it.recipeId })
        assertEquals(listOf(1L, 3L), (screen.state.page as Load.Ready).value.suggestions.map { it.recipeId })
        assertFalse(screen.state.busy)
    }

    @Test
    fun suggestionsAskedForBeforeAChangeWasAnsweredDoNotBringItsAnswer() = runTest {
        val screen = loaded()

        screen.state.hide(2)
        advanceTimeBy(50)
        // Asked before the hiding is answered ("Show others"), they may still have the hidden recipe in them.
        val older = launch { screen.state.loadSuggestions(listOf(1, 2), null) }
        advanceTimeBy(200)
        assertTrue(older.isCompleted)
        assertEquals(emptyList(), screen.planned()?.notThisWeek)
        assertTrue(screen.state.busy)

        screen.suggestionsAgain()
        assertEquals(listOf(2L), screen.planned()?.notThisWeek?.map { it.recipeId })
        assertFalse(screen.state.busy)
    }

    @Test
    fun takingOutHidingAndShowingAgainSendTheirChoices() = runTest {
        val screen = loaded(FakePlanningServer().apply { planning = planningOf(listOf(pickOf(3))) })

        screen.state.takeOut(3)
        advanceUntilIdle()
        screen.suggestionsAgain()
        screen.state.hide(8)
        advanceUntilIdle()
        screen.suggestionsAgain()
        assertEquals(listOf(8L), (screen.state.planning as Load.Ready).value?.notThisWeek?.map { it.recipeId })
        screen.state.showAgain(8)
        advanceUntilIdle()
        screen.suggestionsAgain()

        assertEquals(listOf("choose 3 false", "hide 8 true", "hide 8 false"), screen.server.asked.filter { !it.startsWith("suggestions") })
        assertEquals(emptyList(), (screen.state.planning as Load.Ready).value?.notThisWeek)
        assertEquals(emptyList(), (screen.state.planning as Load.Ready).value?.picks)
        assertEquals(3, screen.state.rescored)
    }

    @Test
    fun aTapWhileAChangeRunsIsNotSent() = runTest {
        val screen = loaded()

        screen.state.choose(4)
        runCurrent()
        screen.state.choose(5)
        screen.state.hide(6)
        advanceUntilIdle()

        assertEquals(listOf("choose 4 true"), screen.server.asked)
    }

    @Test
    fun aFailedChangeKeepsWhatWasShownSaysSoAndKeepsTheButtonsWaitingWhileTheSentenceShows() = runTest {
        val screen = loaded(FakePlanningServer().apply { planning = planningOf(listOf(pickOf(3))) })
        val before = screen.state.planning
        screen.server.failing["choose 4 true"] = IOException("Unable to resolve host")

        screen.state.choose(4)
        advanceTimeBy(1000)

        assertEquals(before, screen.state.planning, "the choices stay as they were")
        // Never the exception's own text: a plain reason.
        assertEquals(listOf("The server could not be reached."), screen.said)
        assertEquals(0, screen.state.rescored)
        assertTrue(screen.state.busy, "as before, the buttons wait until the sentence has gone")
        advanceUntilIdle()
        assertFalse(screen.state.busy)
    }

    @Test
    fun doneHandsTheWeeksPlanOnAndAFailureSaysSoAndStays() = runTest {
        val screen = loaded()

        screen.state.done()
        runCurrent()
        assertTrue(screen.state.busy)
        advanceUntilIdle()
        assertEquals(listOf(screen.server.plan), screen.planned)
        assertFalse(screen.state.busy)

        screen.server.failing["done $MONDAY"] = AppError("A dinner chosen can't be planned.")
        screen.state.done()
        advanceUntilIdle()
        assertEquals(1, screen.planned.size, "no plan is handed on")
        assertEquals(listOf("A dinner chosen can't be planned."), screen.said)
    }

    @Test
    fun aServerFromBeforeTheScreenPlansTheWeekInOneGo() = runTest {
        val screen = loaded()

        screen.state.generate()
        advanceUntilIdle()

        assertEquals(listOf("generate $MONDAY"), screen.server.asked)
        assertEquals(listOf(screen.server.plan), screen.planned)
    }

    @Test
    fun aChoiceTheServerMadeWithoutAnAnswerInTimeIsNotSaidToHaveFailedAndTheChoicesAreAskedForAgain() = runTest {
        val screen = loaded(FakePlanningServer().apply { planning = planningOf(listOf(pickOf(3))) })
        // The server keeps the choice, but answers after the app's 30 seconds (issue 437).
        screen.server.tooLate += "choose 4 true"

        screen.state.choose(4)
        advanceUntilIdle()

        val askedAgain = listOf("planning $MONDAY", "suggestions $MONDAY seen=[] count=6 query=null")
        assertEquals(listOf("choose 4 true") + askedAgain + askedAgain, screen.server.asked)
        assertEquals(listOf(3L, 4L), screen.planned()?.picks?.map { it.recipeId }, "the choices as the server has them")
        assertTrue(screen.state.page is Load.Ready, "the suggestions are shown with them")
        assertEquals(listOf("No answer from the server. This page shows what is saved now."), screen.said)
        assertFalse(screen.state.busy)
    }
}
