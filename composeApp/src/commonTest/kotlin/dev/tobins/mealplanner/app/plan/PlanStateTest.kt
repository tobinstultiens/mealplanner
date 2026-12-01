package dev.tobins.mealplanner.app.plan

import androidx.compose.runtime.saveable.SaverScope
import dev.tobins.mealplanner.api.DailyTargets
import dev.tobins.mealplanner.api.GenerateRequest
import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.MealStatus
import dev.tobins.mealplanner.api.PlanDay
import dev.tobins.mealplanner.api.PlannedMeal
import dev.tobins.mealplanner.api.PrepInput
import dev.tobins.mealplanner.api.PrepSlot
import dev.tobins.mealplanner.api.RecipeKind
import dev.tobins.mealplanner.api.RecipeSource
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.api.SpareMove
import dev.tobins.mealplanner.api.SparePortion
import dev.tobins.mealplanner.api.StandardChosen
import dev.tobins.mealplanner.api.StandardMeal
import dev.tobins.mealplanner.api.StandardMeals
import dev.tobins.mealplanner.api.WeekPlan
import dev.tobins.mealplanner.app.ScreenMemory
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.ui.ChangeQueue
import dev.tobins.mealplanner.app.ui.Load
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the plan screen loads, sends and shows while that runs or fails, without drawing it. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlanStateTest {
    private val monday = "2026-11-16"
    private val nextMonday = "2026-11-23"
    private val lunch = PlannedMeal(1, MealSlot.LUNCH, 7, "Chicken", 1.0, 600.0, 40.0)

    private fun weekOf(start: String, vararg meals: PlannedMeal) = WeekPlan(
        start, DailyTargets(2000, 120),
        listOf(PlanDay(start, meals.toList(), meals.sumOf { it.kcal }, meals.sumOf { it.proteinG })),
        emptyList(),
    )

    /** A server that answers after [latency] ms with the plan it was given, and remembers what it was asked, in order. */
    private class FakeServer(private val weeks: MutableMap<String, WeekPlan>) : PlanServer {
        val asked = mutableListOf<String>()
        var latency = 100L

        /** The call, by its name, that fails with this; the others go on answering. */
        val failing = mutableMapOf<String, Exception>()
        var spares = emptyList<SparePortion>()
        var standard: StandardMeals? = null
        var chosen: StandardChosen? = null
        var recipeAnswer: WeekPlan? = null
        var recipes = emptyList<RecipeSummary>()

        /** The calls, by name, whose answer waits until the test completes this; the first such call waits, the later ones do not. */
        val held = mutableMapOf<String, CompletableDeferred<Unit>>()

        /** The calls, by name, that are made but answered after the client's limit, which fails them as it does on every platform. */
        val tooLate = mutableSetOf<String>()

        /**
         * The calls, by name, that time out before the server has made them: it makes them just after it has read what the
         * page asks for next, as a server that stopped for a while takes the change and the asking up at once.
         */
        val landsLate = mutableSetOf<String>()
        private var landing: (() -> Unit)? = null

        /** Makes the change that [landsLate] held back, once. */
        fun land() {
            landing?.invoke()
            landing = null
        }

        /**
         * The calls, by name, that a frozen server makes once this completes, in [serverScope]: also when the app has stopped
         * waiting for the answer, as the real server makes a request that reached it.
         */
        val frozen = mutableMapOf<String, CompletableDeferred<Unit>>()
        lateinit var serverScope: CoroutineScope

        private suspend fun <T> call(name: String, answer: () -> T): T {
            asked += name
            frozen.remove(name)?.let { thawed -> return serverScope.async { thawed.await(); delay(latency); answer() }.await() }
            delay(latency)
            held.remove(name)?.await()
            failing[name]?.let { throw it }
            if (name in landsLate) {
                landing = { answer() }
                throw HttpRequestTimeoutException("http://server/$name", 30_000)
            }
            return answer().also { if (name in tooLate) throw HttpRequestTimeoutException("http://server/$name", 30_000) }
        }

        private fun week(start: String) = weeks.getValue(start)

        /** The weeks as the server holds them now. */
        fun weeks(): Map<String, WeekPlan> = weeks

        /** Puts [meal] in the answer for [start], as a change the server made. */
        fun change(start: String, change: (WeekPlan) -> WeekPlan): WeekPlan = change(week(start)).also { weeks[start] = it }

        override suspend fun plan(weekStart: String) = call("plan $weekStart") { week(weekStart).also { land() } }
        override suspend fun spareShares(date: String) = call("spares $date") { spares }
        override suspend fun standardMeals(weekStart: String) = call("standard $weekStart") { standard }
        override suspend fun myRecipes() = call("recipes") { recipes }
        override suspend fun rerollMeal(weekStart: String, day: Int, slot: MealSlot) =
            call("reroll $day $slot") { change(weekStart) { it.copy(days = it.days.map { d -> d.copy(meals = d.meals.map { m -> if (m.slot == slot) m.copy(title = "Swapped", recipeId = 99) else m }) }) } }
        override suspend fun moveDinner(weekStart: String, day: Int, toDay: Int) = call("move $day $toDay") { week(weekStart) }
        override suspend fun setMealLocked(weekStart: String, day: Int, slot: MealSlot, locked: Boolean) =
            call("lock $day $slot $locked") {
                change(weekStart) { it.copy(days = it.days.map { d -> d.copy(meals = d.meals.map { m -> if (m.day == day && m.slot == slot) m.copy(locked = locked) else m }) }) }
            }
        override suspend fun setMealStatus(weekStart: String, day: Int, slot: MealSlot, status: MealStatus) {
            call("status $day $slot $status") {
                change(weekStart) { it.copy(days = it.days.map { d -> d.copy(meals = d.meals.map { m -> m.copy(status = status) }) }) }
            }
        }
        override suspend fun removeMeal(weekStart: String, day: Int, slot: MealSlot) = call("remove $day $slot") { week(weekStart) }
        override suspend fun removeSide(weekStart: String, day: Int, slot: MealSlot) = call("remove side $day $slot") { week(weekStart) }
        override suspend fun removePrep(weekStart: String, id: Long) = call("remove prep $id") { week(weekStart) }
        override suspend fun createPrep(weekStart: String, input: PrepInput) = call("create prep") { week(weekStart) }
        override suspend fun addSide(weekStart: String, id: Long, side: PrepSlot) = call("add side $id") { week(weekStart) }
        override suspend fun eatSpare(weekStart: String, id: Long, move: SpareMove) = call("eat spare $id") { week(weekStart) }
        override suspend fun chooseStandard(weekStart: String, day: Int, slot: MealSlot, recipeId: Long, eaten: Boolean) =
            call("standard $day $slot $recipeId") { chosen ?: StandardChosen(week(weekStart)) }
        override suspend fun chooseRecipe(weekStart: String, day: Int, slot: MealSlot, recipeId: Long) = call("choose $day $slot $recipeId") { recipeAnswer?.also { weeks[weekStart] = it } }
        override suspend fun generateIntoPlan(weekStart: String, day: Int, slot: MealSlot, request: GenerateRequest) =
            call("generate $day $slot") { week(weekStart) }
    }

    private class Screen(val server: FakeServer, val state: PlanState, val said: MutableList<String>, val memory: ScreenMemory)

    /**
     * A screen of the week of [monday], whose [say] shows each sentence for [shownFor] ms, as a snackbar does. It runs in
     * [scope], which ends as the person leaves it; its [changes] run in the test's own scope, as the app's outlive a screen.
     */
    private fun TestScope.screen(
        server: FakeServer,
        memory: ScreenMemory = ScreenMemory(),
        shownFor: Long = 4000,
        place: PlanState.Place = PlanState.start(monday, null),
        scope: CoroutineScope = this,
        changes: ChangeQueue = ChangeQueue(this),
    ): Screen {
        val said = mutableListOf<String>()
        val state = PlanState(server, scope, changes, memory, { monday }, { Strings.English }, { said += it; delay(shownFor) }, place)
        return Screen(server, state, said, memory)
    }

    private fun server(vararg meals: PlannedMeal) = FakeServer(mutableMapOf(monday to weekOf(monday, *meals), nextMonday to weekOf(nextMonday)))

    private fun PlanState.shownMeals() = (plan as Load.Ready).value.days.single().meals

    @Test
    fun aWeekLoadsAndIsKeptForTheScreenThatComesBack() = runTest {
        val screen = screen(server(lunch))
        assertEquals(Load.Loading, screen.state.plan)

        screen.state.refresh()

        assertEquals(listOf(lunch), screen.state.shownMeals())
        assertEquals(listOf("plan $monday"), screen.server.asked)
        // A screen that comes back starts from what was shown, and asks again behind it.
        val back = screen(screen.server, screen.memory)
        assertEquals(listOf(lunch), back.state.shownMeals())
    }

    @Test
    fun theSparesTheStandardMealsAndMyRecipesAreLoadedWithTheWeek() = runTest {
        val server = server(lunch)
        server.spares = listOf(SparePortion(3, 8, "Stew", 1.0, PrepSlot(monday, MealSlot.LUNCH), monday, emptyList()))
        server.standard = StandardMeals(monday, listOf(StandardMeal(5, "Eggs", MealSlot.LUNCH, 1.0, 500.0, 30.0, 4.0)))
        server.recipes = listOf(RecipeSummary(7, "Chicken", "Dinner", emptyList(), 2, RecipeSource.MANUAL, RecipeKind.MEAL, plannable = true))
        val screen = screen(server)

        screen.state.refresh()
        screen.state.refreshSpares()
        screen.state.refreshStandard()
        screen.state.refreshMyRecipes()

        assertEquals(1, screen.state.spares.size)
        assertEquals(listOf(5L), screen.state.standard?.meals?.map { it.recipeId })
        assertEquals(listOf(7L), screen.state.myRecipes?.map { it.id })
    }

    @Test
    fun swappingAMealShowsTheServersAnswerAndAsksForTheRestAgain() = runTest {
        val screen = screen(server(lunch))
        screen.state.refresh()
        screen.server.asked.clear()

        screen.state.reroll(lunch)
        runCurrent()
        assertTrue(screen.state.busy, "the screen shows a change is on its way while it runs")
        advanceUntilIdle()

        assertEquals("Swapped", screen.state.shownMeals().single().title)
        assertFalse(screen.state.busy)
        assertEquals(listOf("reroll 1 LUNCH", "spares $monday", "standard $monday"), screen.server.asked)
        assertTrue(screen.said.isEmpty())
    }

    @Test
    fun aFailedChangeKeepsWhatWasShownAndSaysSo() = runTest {
        val server = server(lunch)
        val screen = screen(server)
        screen.state.refresh()
        server.failing["reroll 1 LUNCH"] = IOException("Unable to resolve host")

        screen.state.reroll(lunch)
        advanceUntilIdle()

        assertEquals(listOf(lunch), screen.state.shownMeals(), "the plan stays as it was")
        // Never the exception's own text: a plain reason.
        assertEquals(listOf("The server could not be reached."), screen.said)
        assertFalse(screen.state.busy)
    }

    @Test
    fun aChangeTappedWhileAnotherRunsIsSentAfterItHasEndedInTheOrderTapped() = runTest {
        val screen = screen(server(lunch))
        screen.state.refresh()
        screen.server.asked.clear()

        screen.state.toggleLock(lunch)
        runCurrent()
        screen.state.reroll(lunch)
        screen.state.move(lunch, 3)
        runCurrent()
        assertEquals(listOf("lock 1 LUNCH true"), screen.server.asked, "the others wait for the first")
        assertTrue(screen.state.busy)
        advanceUntilIdle()

        val each = listOf("spares $monday", "standard $monday")
        assertEquals(listOf("lock 1 LUNCH true") + each + "reroll 1 LUNCH" + each + "move 1 3" + each, screen.server.asked)
        assertEquals("Swapped", screen.state.shownMeals().single().title)
        assertTrue(screen.state.shownMeals().single().locked)
        assertFalse(screen.state.busy)
    }

    @Test
    fun theButtonsWorkAgainOnceAFailedChangeHasEndedThoughItsSentenceStillShows() = runTest {
        val server = server(lunch)
        val screen = screen(server, shownFor = 4000)
        screen.state.refresh()
        server.failing["lock 1 LUNCH true"] = AppError("This meal was eaten already.")
        server.asked.clear()

        screen.state.toggleLock(lunch)
        // The answer is in and the sentence is showing.
        advanceTimeBy(1000)
        assertEquals(listOf("This meal was eaten already."), screen.said)
        assertFalse(screen.state.busy, "the call has ended")
        screen.state.reroll(lunch)
        runCurrent()
        assertEquals(listOf("lock 1 LUNCH true", "reroll 1 LUNCH"), server.asked, "a change goes while the sentence shows")

        advanceUntilIdle()
        assertEquals("Swapped", screen.state.shownMeals().single().title)
    }

    @Test
    fun aFailedRefreshKeepsTheWeekShownAndSaysSo() = runTest {
        val server = server(lunch)
        val screen = screen(server)
        screen.state.refresh()
        server.failing["plan $monday"] = IOException("Unable to resolve host")

        screen.state.refresh()

        assertEquals(listOf(lunch), screen.state.shownMeals())
        assertTrue(screen.state.loaded.refreshFailed)
        assertNull(screen.said.firstOrNull(), "a refresh that fails behind content says it in the line at the bottom, not in a snackbar")
    }

    @Test
    fun aWeekThatCannotBeLoadedAtAllIsShownAsFailed() = runTest {
        val server = server(lunch)
        server.failing["plan $monday"] = AppError("Set up your profile first.")
        val screen = screen(server)

        screen.state.refresh()

        assertEquals(Load.Failed("Set up your profile first."), screen.state.plan)
    }

    @Test
    fun steppingToAnotherWeekShowsThatWeeksOwnAndForgetsTheStandardMealsOfTheLast() = runTest {
        val server = server(lunch)
        server.standard = StandardMeals(monday, emptyList())
        val screen = screen(server)
        screen.state.refresh()
        screen.state.refreshStandard()
        assertNotNull(screen.state.standard)

        screen.state.show(nextMonday)

        assertEquals(nextMonday, screen.state.weekStart)
        assertEquals(Load.Loading, screen.state.plan)
        assertNull(screen.state.standard)
        screen.state.refresh()
        assertEquals(nextMonday, (screen.state.plan as Load.Ready).value.weekStart)
    }

    @Test
    fun theWeekShownFollowsTheWeekThatIsThisWeekWhenItMovesOn() = runTest {
        val screen = screen(server(lunch))
        assertFalse(screen.state.followToday(monday))

        assertTrue(screen.state.followToday(nextMonday))

        assertEquals(nextMonday, screen.state.weekStart)
        screen.state.show(monday)
        // A week the person stepped away to stays when this week moves on again.
        assertFalse(screen.state.followToday(nextMonday))
        assertTrue(screen.state.followToday("2026-11-30"))
        assertEquals(monday, screen.state.weekStart)
    }

    @Test
    fun theWeekIsKeptForARecreatedScreen() = runTest {
        val screen = screen(server(lunch))
        screen.state.show(nextMonday)
        screen.state.followToday("2026-11-30")

        assertEquals(PlanState.Place("2026-11-30", nextMonday), screen.state.place)
        val again = screen(server(lunch), place = screen.state.place)
        assertEquals(nextMonday, again.state.weekStart)
    }

    @Test
    fun skippingAMealOffersTheStandardMealsThatCanTakeItsPlace() = runTest {
        val server = server(lunch)
        server.standard = StandardMeals(
            monday,
            listOf(StandardMeal(5, "Eggs", MealSlot.LUNCH, 1.0, 500.0, 30.0, 4.0), StandardMeal(7, "Chicken", MealSlot.LUNCH, 1.0, 600.0, 40.0, 4.0)),
        )
        val screen = screen(server)
        screen.state.refresh()
        screen.state.refreshStandard()
        server.asked.clear()

        screen.state.toggleSkipped(lunch)
        advanceUntilIdle()

        assertEquals(listOf("status 1 LUNCH SKIPPED", "plan $monday"), server.asked.take(2))
        val (meal, choices) = assertNotNull(screen.state.skipped)
        assertEquals(lunch, meal)
        // Not the recipe that was just skipped.
        assertEquals(listOf(5L), choices.map { it.recipeId })

        screen.state.dismissSkipped()
        assertNull(screen.state.skipped)
    }

    @Test
    fun choosingARecipeFromAnOldServerThrowsTheSentenceForThePickerAndKeepsThePlan() = runTest {
        val screen = screen(server(lunch))
        screen.state.refresh()
        var closed = false

        val failure = assertFailsWith<AppError> { screen.state.choose(1, MealSlot.LUNCH, 9, emptySet()) { closed = true } }

        assertEquals(Strings.English(PlanMsg.PLAN_CHOOSE_UNSUPPORTED), failure.message)
        assertFalse(closed, "the picker stays open")
        assertEquals(listOf(lunch), screen.state.shownMeals())
    }

    @Test
    fun choosingAStandardMealShowsItsPlanAndSaysWhichStaplesToRestock() = runTest {
        val server = server(lunch)
        val answer = weekOf(monday, lunch.copy(title = "Eggs"))
        server.chosen = StandardChosen(answer, addedStaples = listOf("eggs", "feta"))
        val screen = screen(server)
        screen.state.refresh()
        var closed = false

        screen.state.choose(1, MealSlot.LUNCH, 5, standardIds = setOf(5L)) { closed = true }
        advanceUntilIdle()

        assertTrue(closed)
        assertEquals("Eggs", screen.state.shownMeals().single().title)
        assertEquals(1, screen.said.size)
        assertTrue("eggs, feta" in screen.said.single(), screen.said.single())
    }

    @Test
    fun aPrepThatFailsGivesTheDialogItsSentenceAndOneThatWorksClosesItFirst() = runTest {
        val server = server(lunch)
        val screen = screen(server)
        screen.state.refresh()
        val input = PrepInput(8, monday, meals = emptyList())
        server.failing["create prep"] = AppError("Nothing to prep.")
        var closed = false

        assertEquals("Nothing to prep.", screen.state.makePrep(input) { closed = true })
        assertFalse(closed)

        server.failing.clear()
        assertNull(screen.state.makePrep(input) { closed = true })
        assertTrue(closed)
    }

    // --- Issue 399: changes one after another, what follows them, and the week they are for

    @Test
    fun aFirstChangeThatFailsSaysSoAndTheOneTappedAfterItIsStillSent() = runTest {
        val server = server(lunch)
        val screen = screen(server)
        screen.state.refresh()
        server.failing["lock 1 LUNCH true"] = AppError("This meal was eaten already.")
        server.asked.clear()

        screen.state.toggleLock(lunch)
        runCurrent()
        screen.state.reroll(lunch)
        advanceUntilIdle()

        assertEquals(listOf("This meal was eaten already."), screen.said)
        assertEquals(listOf("lock 1 LUNCH true", "reroll 1 LUNCH", "spares $monday", "standard $monday"), server.asked)
        // The second as it was tapped, on the plan as it is: the failed lock is not in it.
        val meal = screen.state.shownMeals().single()
        assertEquals("Swapped", meal.title)
        assertFalse(meal.locked)
    }

    @Test
    fun aChangeQueuedForAWeekLeftMeanwhileIsSentForThatWeekAndNotShownInTheNewOne() = runTest {
        val server = server(lunch)
        val screen = screen(server)
        screen.state.refresh()

        screen.state.toggleLock(lunch)
        runCurrent()
        screen.state.reroll(lunch)
        screen.state.show(nextMonday)
        screen.state.refresh()
        advanceUntilIdle()

        assertEquals(nextMonday, (screen.state.plan as Load.Ready).value.weekStart, "the week stepped to shows its own")
        assertTrue(screen.state.shownMeals().isEmpty())
        // Both went to the week they were tapped in, which shows them when the person steps back.
        assertEquals("Swapped", server.weeks().getValue(monday).days.single().meals.single().title)
        screen.state.show(monday)
        val meal = screen.state.shownMeals().single()
        assertEquals("Swapped", meal.title)
        assertTrue(meal.locked)
    }

    @Test
    fun aChangeThatEndsAfterSteppingAwayAndBackShowsInTheWeekShownAgain() = runTest {
        val screen = screen(server(lunch))
        screen.state.refresh()

        screen.state.toggleLock(lunch)
        runCurrent()
        screen.state.show(nextMonday)
        screen.state.show(monday)
        advanceUntilIdle()

        assertTrue(screen.state.shownMeals().single().locked)
    }

    /** Starts [change] as a dialog does, steps to the week after before its answer is in, and lets it end. */
    private fun TestScope.stepAwayDuring(screen: Screen, change: suspend () -> Unit) {
        launch { runCatching { change() } }
        runCurrent()
        screen.state.show(nextMonday)
        advanceUntilIdle()
    }

    /** The week shown is the one stepped to, still loading: nothing of the week left was written into it. */
    private fun Screen.assertNothingWrittenIntoTheWeekStepped() {
        assertEquals(nextMonday, state.weekStart)
        assertEquals(Load.Loading, state.plan)
    }

    @Test
    fun aRecipeChosenAsThePersonStepsToAnotherWeekIsNotWrittenIntoThatWeek() = runTest {
        val server = server(lunch)
        server.recipeAnswer = weekOf(monday, lunch.copy(title = "Rice"))
        val screen = screen(server)
        screen.state.refresh()

        stepAwayDuring(screen) { screen.state.choose(1, MealSlot.LUNCH, 9, emptySet()) {} }

        screen.assertNothingWrittenIntoTheWeekStepped()
        screen.state.show(monday)
        assertEquals("Rice", screen.state.shownMeals().single().title, "its own week has it")
    }

    @Test
    fun aPrepASideOrARecipeWrittenAsThePersonStepsToAnotherWeekIsNotWrittenIntoThatWeek() = runTest {
        val server = server(lunch)
        val screen = screen(server)
        screen.state.refresh()

        stepAwayDuring(screen) { screen.state.makePrep(PrepInput(8, monday, meals = emptyList())) {} }
        screen.assertNothingWrittenIntoTheWeekStepped()

        screen.state.show(monday)
        stepAwayDuring(screen) { screen.state.addSide(3, PrepSlot(monday, MealSlot.LUNCH)) {} }
        screen.assertNothingWrittenIntoTheWeekStepped()

        screen.state.show(monday)
        stepAwayDuring(screen) { screen.state.generate(lunch, GenerateRequest()) }
        screen.assertNothingWrittenIntoTheWeekStepped()
    }

    @Test
    fun choosingARecipeAsksForTheSharesAndStandardMealsAgainThoughThePickerClosedFirst() = runTest {
        val server = server(lunch)
        server.recipeAnswer = weekOf(monday, lunch.copy(title = "Rice"))
        val screen = screen(server)
        screen.state.refresh()
        server.asked.clear()

        // Closing the picker ends its coroutine, the one the choice was made in.
        lateinit var picker: Job
        picker = launch { screen.state.choose(1, MealSlot.LUNCH, 9, emptySet()) { picker.cancel() } }
        advanceUntilIdle()

        assertEquals(listOf("choose 1 LUNCH 9", "spares $monday", "standard $monday"), server.asked)
        assertEquals("Rice", screen.state.shownMeals().single().title)
    }

    @Test
    fun makingAPrepAsksForTheSharesAndStandardMealsAgainThoughTheDialogClosedFirst() = runTest {
        val server = server(lunch)
        val screen = screen(server)
        screen.state.refresh()
        server.asked.clear()

        lateinit var dialog: Job
        dialog = launch { screen.state.makePrep(PrepInput(8, monday, meals = emptyList())) { dialog.cancel() } }
        advanceUntilIdle()

        assertEquals(listOf("create prep", "spares $monday", "standard $monday"), server.asked)
    }

    @Test
    fun addingASideAsksForTheSharesAndStandardMealsAgain() = runTest {
        val server = server(lunch)
        val screen = screen(server)
        screen.state.refresh()
        server.asked.clear()

        lateinit var dialog: Job
        dialog = launch { screen.state.addSide(3, PrepSlot(monday, MealSlot.LUNCH)) { dialog.cancel() } }
        advanceUntilIdle()

        assertEquals(listOf("add side 3", "spares $monday", "standard $monday"), server.asked)
    }

    @Test
    fun aWeekPlannedOnThePlanningScreenAsksForTheSharesAndStandardMealsAgain() = runTest {
        val server = server(lunch)
        val screen = screen(server)
        screen.state.refresh()
        server.asked.clear()

        screen.state.showPlanned(weekOf(monday, lunch.copy(title = "Planned")))
        advanceUntilIdle()

        assertEquals("Planned", screen.state.shownMeals().single().title)
        assertEquals(listOf("spares $monday", "standard $monday"), server.asked)
    }

    @Test
    fun aRecipeWrittenIntoThePlanAsksForTheSharesAndStandardMealsAgain() = runTest {
        val server = server(lunch)
        val screen = screen(server)
        screen.state.refresh()
        server.asked.clear()

        screen.state.generate(lunch, GenerateRequest())
        advanceUntilIdle()

        assertEquals(listOf("generate 1 LUNCH", "spares $monday", "standard $monday"), server.asked)
    }

    @Test
    fun theStandardMealsOfferedForASkippedMealAreKeptForARecreatedScreen() = runTest {
        val server = server(lunch)
        server.standard = StandardMeals(monday, listOf(StandardMeal(5, "Eggs", MealSlot.LUNCH, 1.0, 500.0, 30.0, 4.0)))
        val screen = screen(server)
        screen.state.refresh()
        screen.state.refreshStandard()
        screen.state.toggleSkipped(lunch)
        advanceUntilIdle()
        val offer = assertNotNull(screen.state.skipped)

        val again = screen(server, place = screen.state.place)

        assertEquals(offer, again.state.skipped)
    }

    @Test
    fun aShareInTheBoxWaitsWhileItIsBeingEatenSoASecondTapCannotEatItTwice() = runTest {
        val spare = SparePortion(3, 8, "Stew", 1.0, PrepSlot(monday, MealSlot.LUNCH), monday, emptyList())
        val screen = screen(server(lunch))
        screen.state.refresh()

        screen.state.eatSpare(spare, PrepSlot(monday, MealSlot.DINNER))
        runCurrent()
        assertEquals(setOf(spare), screen.state.eating)

        advanceUntilIdle()
        assertTrue(screen.state.eating.isEmpty())
    }

    @Test
    fun aSkipWhoseWeekCannotBeFetchedAfterItShowsTheMealSkipped() = runTest {
        val server = server(lunch)
        val screen = screen(server)
        screen.state.refresh()
        server.failing["plan $monday"] = IOException("Unable to resolve host")

        screen.state.toggleSkipped(lunch)
        advanceUntilIdle()

        assertEquals(MealStatus.SKIPPED, screen.state.shownMeals().single().status)
        // The line at the bottom says the week shown may be out of date, with Retry; no snackbar says the skip failed.
        assertTrue(screen.state.loaded.refreshFailed)
        assertTrue(screen.said.isEmpty(), screen.said.toString())
    }

    // --- Issue 433: a week planned elsewhere, Lock tapped twice, and changes that outlive the screen

    @AfterTest
    fun dropWhatWasHandedOver() = PlanState.dropHandedOver()

    @Test
    fun aWeekPlannedElsewhereTakesItsTurnSoTheAnswerOfAnEarlierChangeDoesNotReplaceIt() = runTest {
        val server = server(lunch)
        val screen = screen(server)
        screen.state.refresh()
        val lock = CompletableDeferred<Unit>().also { server.held["lock 1 LUNCH true"] = it }

        screen.state.toggleLock(lunch)
        runCurrent()
        // The week is planned on the planning screen while the lock is on its way; the server made the lock first.
        screen.state.showPlanned(weekOf(monday, lunch.copy(title = "Planned", locked = true)))
        lock.complete(Unit)
        advanceUntilIdle()

        assertEquals("Planned", screen.state.shownMeals().single().title, "the newer plan stays")
    }

    @Test
    fun lockTappedTwiceBeforeTheFirstAnswerSendsLockTwiceAndLeavesTheMealLocked() = runTest {
        val server = server(lunch)
        val screen = screen(server)
        screen.state.refresh()
        server.asked.clear()
        val first = CompletableDeferred<Unit>().also { server.held["lock 1 LUNCH true"] = it }

        // Both taps on the button as it was drawn, "Lock": the first answer is not in yet. The owner decided the meal stays locked.
        screen.state.toggleLock(lunch)
        runCurrent()
        screen.state.toggleLock(lunch)
        first.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf("lock 1 LUNCH true", "lock 1 LUNCH true"), server.asked.filter { it.startsWith("lock") })
        assertTrue(screen.state.shownMeals().single().locked)
    }

    @Test
    fun aChangeStillWaitingItsTurnWhenThePlanIsLeftIsSentAllTheSame() = runTest {
        val server = server(lunch)
        val memory = ScreenMemory()
        val left = Job(coroutineContext[Job])
        val screen = screen(server, memory, scope = CoroutineScope(coroutineContext + left))
        screen.state.refresh()
        server.asked.clear()
        val lock = CompletableDeferred<Unit>().also { server.held["lock 1 LUNCH true"] = it }

        screen.state.toggleLock(lunch)
        runCurrent()
        screen.state.reroll(lunch)
        // Back right after the tap: the screen is gone, the lock on its way and the reroll waiting behind it.
        left.cancel()
        lock.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf("lock 1 LUNCH true", "reroll 1 LUNCH"), server.asked, "both are sent; what follows them is the screen's")
        assertTrue(screen.said.isEmpty())
        // Kept for the Plan opened again, which starts from it.
        val meal = screen(server, memory).state.shownMeals().single()
        assertEquals("Swapped", meal.title)
        assertTrue(meal.locked)
    }

    @Test
    fun thePlanOpenedAgainWhileItsChangesAreOnTheirWayAsksForTheWeekAfterThem() = runTest {
        val server = server(lunch)
        val memory = ScreenMemory()
        val changes = ChangeQueue(this)
        val left = Job(coroutineContext[Job])
        val first = screen(server, memory, scope = CoroutineScope(coroutineContext + left), changes = changes)
        first.state.refresh()
        val lock = CompletableDeferred<Unit>().also { server.held["lock 1 LUNCH true"] = it }
        first.state.toggleLock(lunch)
        runCurrent()
        left.cancel()

        val again = screen(server, memory, changes = changes)
        assertTrue(again.state.busy, "the line says a change is on its way")
        launch { again.state.refresh() }
        advanceTimeBy(1_000)
        assertEquals(1, server.asked.count { it == "plan $monday" }, "the week is not asked for before the lock is in")
        lock.complete(Unit)
        advanceUntilIdle()

        assertTrue(again.state.shownMeals().single().locked)
    }

    /** Saves [state] as Android does and makes it again with [create], as a re-created activity does. */
    private fun remade(state: PlanState, create: (PlanState.Place) -> PlanState): PlanState {
        val saver = PlanState.saver(create)
        val saved = assertNotNull(with(saver) { SaverScope { true }.save(state) })
        return assertNotNull(saver.restore(saved))
    }

    /** Taps Lock, which [server] never answers, and then Reroll and Move behind it, on a screen whose client goes with [activity]. */
    private fun TestScope.threeTaps(server: FakeServer, activity: Job, memory: ScreenMemory = ScreenMemory()): Screen {
        val gone = CoroutineScope(coroutineContext + activity)
        val screen = screen(server, memory, scope = gone, changes = ChangeQueue(gone))
        server.held["lock 1 LUNCH true"] = CompletableDeferred()
        screen.state.toggleLock(lunch)
        runCurrent()
        screen.state.reroll(lunch)
        screen.state.move(lunch, 3)
        return screen
    }

    @Test
    fun theTapsStillWaitingWhenTheActivityIsMadeAgainAreSentByThePlanMadeAgainButNotTheOneThatRan() = runTest {
        val server = server(lunch)
        val activity = Job(coroutineContext[Job])
        val before = threeTaps(server, activity)

        before.state.handOver()
        activity.cancel()
        val again = remade(before.state) { place -> screen(server, place = place).state }
        again.sendHandedOver()
        advanceUntilIdle()

        // The lock may have reached the server before its client went: it is not sent twice.
        assertEquals(listOf("lock 1 LUNCH true", "reroll 1 LUNCH", "move 1 3"), server.asked.filter { it.split(" ").size > 2 })
        assertEquals("Swapped", again.shownMeals().single().title)
    }

    @Test
    fun tapsHandedOverThatNoPlanTookAreDroppedAndNeverSentLater() = runTest {
        val server = server(lunch)
        val activity = Job(coroutineContext[Job])
        val before = threeTaps(server, activity)

        before.state.handOver()
        activity.cancel()
        // The app was made again without the Plan (the login screen in front, say): what it had waiting is dropped.
        PlanState.dropHandedOver()
        val later = remade(before.state) { place -> screen(server, place = place).state }
        later.sendHandedOver()
        advanceUntilIdle()

        assertEquals(listOf("lock 1 LUNCH true"), server.asked)
    }

    @Test
    fun aTapHandedOverForAWeekNoLongerShownGoesToThatWeekNotToTheOneShown() = runTest {
        val server = server(lunch)
        val memory = ScreenMemory()
        val activity = Job(coroutineContext[Job])
        val before = threeTaps(server, activity, memory)
        // Stepped to the week after before the phone turned: the Plan made again shows that one.
        before.state.show(nextMonday)

        before.state.handOver()
        activity.cancel()
        val again = remade(before.state) { place -> screen(server, memory, place = place).state }
        again.sendHandedOver()
        advanceUntilIdle()

        assertEquals(nextMonday, again.weekStart)
        assertEquals(Load.Loading, again.plan, "nothing of the week before is written into it")
        again.show(monday)
        assertEquals("Swapped", again.shownMeals().single().title, "its own week has it")
    }

    /**
     * An activity of the app, as the test makes it: the Plan's [screen], which ends as Android makes the activity again, and
     * the app's queue of the Plan's [changes], in a scope of its own that lets the change on its way end then ([turn]).
     */
    private class Activity(test: TestScope, earlier: List<Job> = emptyList()) {
        val screen = Job(test.coroutineContext[Job])
        private val queue = Job(test.coroutineContext[Job])
        val changes = ChangeQueue(CoroutineScope(test.coroutineContext + queue), earlier)

        /**
         * Android makes the activity again: the Plan hands over what waits, its screen ends and its queue is released; what
         * was on its way is for the queue of the activity made again.
         */
        fun turn(plan: PlanState): List<Job> {
            plan.handOver()
            screen.cancel()
            return changes.release()
        }

        /** The app is gone for good. */
        fun end() {
            screen.cancel()
            queue.cancel()
        }
    }

    private fun TestScope.planIn(activity: Activity, server: FakeServer, place: PlanState.Place = PlanState.start(monday, null)) =
        screen(server, place = place, scope = CoroutineScope(coroutineContext + activity.screen), changes = activity.changes).state

    @Test
    fun afterTwoTurnsWithTwoLocksOnTheirWayThePlanShowsWhatTheServerHasOnceAllIsAnswered() = runTest {
        val mondayLunch = lunch.copy(day = 0)
        val tuesdayLunch = lunch.copy(day = 1)
        val server = FakeServer(mutableMapOf(monday to weekOf(monday, mondayLunch, tuesdayLunch), nextMonday to weekOf(nextMonday)))
        val frozenServer = Job(coroutineContext[Job])
        server.serverScope = CoroutineScope(coroutineContext + frozenServer)
        val thawMonday = CompletableDeferred<Unit>().also { server.frozen["lock 0 LUNCH true"] = it }
        val thawTuesday = CompletableDeferred<Unit>().also { server.frozen["lock 1 LUNCH true"] = it }
        val first = Activity(this)
        val before = planIn(first, server)
        before.refresh()

        // The server is frozen: Monday's lock reaches it, Tuesday's waits its turn.
        before.toggleLock(mondayLunch)
        runCurrent()
        before.toggleLock(tuesdayLunch)
        // The phone turns: the Plan made again loads its week and sends Tuesday's lock.
        val second = Activity(this, first.turn(before))
        val middle = remade(before) { place -> planIn(second, server, place) }
        launch { middle.refresh() }
        middle.sendHandedOver()
        runCurrent()
        // And back, while both locks are still on the frozen server (issue 433, found on the emulator).
        val third = Activity(this, second.turn(middle))
        val last = remade(middle) { place -> planIn(third, server, place) }
        launch { last.refresh() }
        last.sendHandedOver()
        advanceTimeBy(1_000)
        thawMonday.complete(Unit)
        thawTuesday.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf(true, true), server.weeks().getValue(monday).days.single().meals.map { it.locked }, "the server has both")
        assertEquals(listOf(true, true), (last.plan as Load.Ready).value.days.single().meals.map { it.locked }, "and the Plan shows both")
        assertEquals(listOf("lock 0 LUNCH true", "lock 1 LUNCH true"), server.asked.filter { it.startsWith("lock") }, "each lock is sent once")
        listOf(first, second, third).forEach { it.end() }
        frozenServer.cancel()
    }

    @Test
    fun aRecipeChosenBehindWhatWasOnItsWayAtOneTurnIsNotHandedOnAtTheNextAndThePlanMadeAgainWaitsForIt() = runTest {
        val server = server(lunch)
        val frozenServer = Job(coroutineContext[Job])
        server.serverScope = CoroutineScope(coroutineContext + frozenServer)
        server.recipeAnswer = weekOf(monday, lunch.copy(title = "Rice"))
        val thaw = CompletableDeferred<Unit>().also { server.frozen["lock 1 LUNCH true"] = it }
        val first = Activity(this)
        val before = planIn(first, server)
        before.refresh()
        before.toggleLock(lunch)
        runCurrent()

        // The phone turns with the lock on the frozen server; the Plan made again waits for it, and so does a recipe chosen there.
        val second = Activity(this, first.turn(before))
        val middle = remade(before) { place -> planIn(second, server, place) }
        launch { runCatching { middle.choose(1, MealSlot.LUNCH, 9, emptySet()) {} } }
        runCurrent()
        // It turns again before the lock is answered. A dialog's choice is not handed on: only the Plan's taps are. In the app it
        // then fails on the client that goes with the turn (issue 457); this fake has no closed client, so here it is made.
        val third = Activity(this, second.turn(middle))
        val last = remade(middle) { place -> planIn(third, server, place) }
        launch { last.refresh() }
        last.sendHandedOver()
        thaw.complete(Unit)
        advanceUntilIdle()

        assertTrue(server.asked.count { it == "choose 1 LUNCH 9" } <= 1, "the Plan made again does not send it")
        assertEquals(server.weeks().getValue(monday).days, (last.plan as Load.Ready).value.days, "it shows what the server has once all is answered")
        listOf(first, second, third).forEach { it.end() }
        frozenServer.cancel()
    }

    @Test
    fun aTapTheServerMadeThoughItsAnswerDidNotComeInTimeIsNotSaidToHaveFailedAndTheWeekIsAskedForAgain() = runTest {
        val server = server(lunch)
        val screen = screen(server)
        screen.state.refresh()
        server.asked.clear()
        // The server swaps the meal, but answers after the app's 30 seconds (issue 437).
        server.tooLate += "reroll 1 LUNCH"

        screen.state.reroll(lunch)
        advanceUntilIdle()

        val askedAgain = listOf("plan $monday", "spares $monday", "standard $monday")
        assertEquals(listOf("reroll 1 LUNCH") + askedAgain + askedAgain, server.asked)
        assertEquals("Swapped", screen.state.shownMeals().single().title, "the week as the server has it")
        assertEquals(listOf("No answer from the server. This page shows what is saved now."), screen.said)
        assertFalse(screen.state.busy)
    }

    @Test
    fun aTapWithoutAnAnswerOnAPlanOpenedBehindChangesOnTheirWayAsksForTheWeekWithoutWaitingForItsOwnTurn() = runTest(timeout = 10.seconds) {
        val server = server(lunch)
        // A change of the Plan left before is still on its way as the Plan is opened again: its first load waits for it.
        val earlier = CompletableDeferred<Unit>()
        val leftBehind = launch { earlier.await() }
        val changes = ChangeQueue(this, listOf(leftBehind))
        val screen = screen(server, changes = changes)
        server.tooLate += "reroll 1 LUNCH"

        screen.state.reroll(lunch)
        earlier.complete(Unit)
        // Asking for the week through the Plan's own load would wait for this very turn, and this would never return.
        changes.afterThoseMade {}
        advanceUntilIdle()

        assertEquals("Swapped", screen.state.shownMeals().single().title)
        assertEquals(listOf("No answer from the server. This page shows what is saved now."), screen.said)
    }

    @Test
    fun aSwapTheServerMakesOnlyAfterReadingTheFirstAskingIsShownAllTheSame() = runTest {
        val server = server(lunch)
        val screen = screen(server)
        screen.state.refresh()
        // The server takes up the swap and the asking at once after a freeze, and reads the week before it writes it.
        server.landsLate += "reroll 1 LUNCH"

        screen.state.reroll(lunch)
        advanceUntilIdle()

        assertEquals("Swapped", screen.state.shownMeals().single().title, "the week as the server has it")
        assertEquals(listOf("No answer from the server. This page shows what is saved now."), screen.said)
    }

    @Test
    fun aWeekThatCannotBeAskedForAgainIsSaidAtOnceWithoutWaitingForWhatIsBesideIt() = runTest(timeout = 10.seconds) {
        val server = server(lunch)
        val screen = screen(server)
        screen.state.refresh()
        server.asked.clear()
        server.tooLate += "reroll 1 LUNCH"
        server.failing["plan $monday"] = IOException("Unable to resolve host")
        // The shares in the box would never be answered: the Plan must not wait for them once it cannot be refreshed anyway.
        server.held["spares $monday"] = CompletableDeferred()

        screen.state.reroll(lunch)
        advanceUntilIdle()

        assertEquals(listOf("reroll 1 LUNCH", "plan $monday"), server.asked)
        assertEquals(listOf("No answer from the server. The change may have been saved; this page could not be refreshed."), screen.said)
        assertFalse(screen.state.busy)
    }

    @Test
    fun aDialogsChangeWithoutAnAnswerClosesTheDialogAndThePlanShowsWhatIsSaved() = runTest {
        val server = server(lunch)
        val screen = screen(server)
        screen.state.refresh()
        server.asked.clear()
        server.tooLate += "create prep"
        var closed = false

        val forDialog = screen.state.makePrep(PrepInput(8, monday, meals = emptyList())) { closed = true }
        advanceUntilIdle()

        assertNull(forDialog, "nothing for the dialog to say: it is not offered again, as the prep may be made")
        assertTrue(closed)
        val askedAgain = listOf("plan $monday", "spares $monday", "standard $monday")
        assertEquals(listOf("create prep") + askedAgain + askedAgain, server.asked)
        assertEquals(listOf("No answer from the server. This page shows what is saved now."), screen.said)
    }
}
