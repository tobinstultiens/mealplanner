package dev.tobins.mealplanner.app.plan

import dev.tobins.mealplanner.api.DailyTargets
import dev.tobins.mealplanner.api.DayView
import dev.tobins.mealplanner.api.LogEntry
import dev.tobins.mealplanner.api.LogTextInput
import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.MealStatus
import dev.tobins.mealplanner.api.PlanDay
import dev.tobins.mealplanner.api.PlannedMeal
import dev.tobins.mealplanner.api.RecipeSummary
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What Today loads, sends and shows while that runs or fails, without drawing it. */
@OptIn(ExperimentalCoroutinesApi::class)
class TodayStateTest {
    private val monday = "2026-11-16"
    private val wednesday = "2026-11-18"
    private val thursday = "2026-11-19"
    private val nextTuesday = "2026-11-24"
    private val lunch = PlannedMeal(2, MealSlot.LUNCH, 7, "Chicken", 1.0, 600.0, 40.0)

    private fun dayOf(date: String, vararg meals: PlannedMeal, extras: List<LogEntry> = emptyList()) = DayView(
        date, monday, 2, DailyTargets(2000, 120), meals.toList(), extras, 0.0, 0.0, meals.sumOf { it.kcal }, meals.sumOf { it.proteinG },
    )

    private val standardMeal = StandardMeal(21, "Oats", MealSlot.LUNCH, 1.0, 400.0, 20.0, 8.0)

    /** A server that answers after [latency] ms and remembers what it was asked, in order. */
    private class FakeServer(var dayAnswer: (String) -> DayView) : TodayServer {
        val asked = mutableListOf<String>()
        var latency = 100L

        /** The call, by its name, that fails with this; the others go on answering. */
        val failing = mutableMapOf<String, Exception>()
        var standard: StandardMeals? = null
        var chosen: StandardChosen? = null
        var recipes = emptyList<RecipeSummary>()
        val logged = mutableListOf<LogEntry>()
        val retyped = mutableListOf<Pair<Long, LogTextInput>>()

        /**
         * While set, a call waits for it before it reaches the server, as one the client has not sent yet (it waits for a
         * connection); a call whose caller stops waiting before then never reaches the server.
         */
        var unsent: CompletableDeferred<Unit>? = null

        /** What a marking the server made does to the day it answers. */
        var onStatus: (MealStatus) -> Unit = {}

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

        private suspend fun <T> call(name: String, answer: () -> T): T {
            unsent?.await()
            asked += name
            delay(latency)
            failing[name]?.let { throw it }
            if (name in landsLate) {
                landing = { answer() }
                throw HttpRequestTimeoutException("http://server/$name", 30_000)
            }
            return answer().also { if (name in tooLate) throw HttpRequestTimeoutException("http://server/$name", 30_000) }
        }

        override suspend fun day(date: String) = call("day $date") { dayAnswer(date).also { land() } }
        override suspend fun standardMeals(weekStart: String) = call("standard $weekStart") { standard }
        override suspend fun myRecipes() = call("recipes") { recipes }
        override suspend fun setMealStatus(weekStart: String, day: Int, slot: MealSlot, status: MealStatus) =
            call("status $weekStart $day $slot $status") { onStatus(status) }
        override suspend fun chooseStandard(weekStart: String, day: Int, slot: MealSlot, recipeId: Long, eaten: Boolean) =
            call("choose $day $slot $recipeId eaten=$eaten") {
                chosen ?: StandardChosen(WeekPlan(weekStart, DailyTargets(2000, 120), emptyList<PlanDay>(), emptyList()))
            }
        override suspend fun deleteLog(id: Long) = call("delete $id") { Unit }
        override suspend fun logFood(entry: LogEntry) = call("log") { logged += entry; dayAnswer(entry.date) }
        override suspend fun retypeLog(id: Long, text: LogTextInput) = call("retype $id") { retyped += id to text; dayAnswer("2026-11-18") }
    }

    private class Screen(val server: FakeServer, val state: TodayState, val said: MutableList<String>, val memory: ScreenMemory)

    /** A screen on [wednesday], today, whose [say] shows each sentence for 4 seconds, as a snackbar does. */
    private fun TestScope.screen(server: FakeServer, memory: ScreenMemory = ScreenMemory(), place: TodayState.Place = TodayState.start(wednesday)): Screen {
        val said = mutableListOf<String>()
        return Screen(server, TodayState(server, this, ChangeQueue(this), memory, { Strings.English }, { said += it; delay(4000) }, place), said, memory)
    }

    private fun server(vararg meals: PlannedMeal) = FakeServer { dayOf(it, *meals) }

    private fun TodayState.shownMeals() = (day as Load.Ready).value.meals

    @Test
    fun aDayLoadsAndIsKeptForTheScreenThatComesBack() = runTest {
        val screen = screen(server(lunch))
        assertEquals(Load.Loading, screen.state.day)

        screen.state.refresh()

        assertEquals(listOf(lunch), screen.state.shownMeals())
        assertEquals(listOf("day $wednesday"), screen.server.asked)
        // A screen that comes back starts from what was shown, and asks again behind it.
        val back = screen(screen.server, screen.memory)
        assertEquals(listOf(lunch), back.state.shownMeals())
    }

    @Test
    fun aDayThatCannotBeLoadedAtAllIsShownAsFailed() = runTest {
        val server = server(lunch).apply { failing["day $wednesday"] = AppError("Set up your profile first.") }
        val screen = screen(server)

        screen.state.refresh()

        assertEquals(Load.Failed("Set up your profile first."), screen.state.day)
    }

    @Test
    fun aFailedRefreshKeepsTheDayShownAndSaysSoBesideIt() = runTest {
        val server = server(lunch)
        val screen = screen(server)
        screen.state.refresh()
        server.failing["day $wednesday"] = IOException("Unable to resolve host")

        screen.state.refresh()

        assertEquals(listOf(lunch), screen.state.shownMeals())
        assertTrue(screen.state.loaded.refreshFailed)
        assertTrue(screen.said.isEmpty(), "the line at the bottom says it, not a snackbar")
    }

    @Test
    fun steppingToAnotherDayShowsItsOwnLoad() = runTest {
        val screen = screen(server(lunch))
        screen.state.refresh()

        screen.state.show(thursday)

        assertEquals(thursday, screen.state.date)
        assertEquals(Load.Loading, screen.state.day, "nothing is known of that day yet")
        screen.state.refresh()
        assertEquals(listOf("day $wednesday", "day $thursday"), screen.server.asked)
        assertEquals(listOf(lunch), screen.state.shownMeals())
    }

    @Test
    fun theStandardMealsOfTheShownWeekAreLoadedAndForgottenWhenAnotherWeekIsShown() = runTest {
        val server = server(lunch).apply { standard = StandardMeals(monday, listOf(standardMeal)) }
        val screen = screen(server)

        screen.state.refreshStandard()
        assertEquals(listOf(standardMeal), screen.state.standard?.meals)
        assertEquals(listOf("standard $monday"), server.asked)

        screen.state.show(thursday)
        assertEquals(listOf(standardMeal), screen.state.standard?.meals, "the same week keeps them")
        screen.state.show(nextTuesday)
        assertNull(screen.state.standard)
        assertEquals("2026-11-23", screen.state.week)
    }

    @Test
    fun aFailedLoadOfTheStandardMealsKeepsThoseShown() = runTest {
        val server = server(lunch).apply { standard = StandardMeals(monday, listOf(standardMeal)) }
        val screen = screen(server)
        screen.state.refreshStandard()
        server.failing["standard $monday"] = IOException("Unable to resolve host")

        screen.state.refreshStandard()

        assertEquals(listOf(standardMeal), screen.state.standard?.meals)
        assertTrue(screen.said.isEmpty())
    }

    @Test
    fun myRecipesAreLoadedForTheirPhotosAndAFailureSaysNothing() = runTest {
        val server = server(lunch)
        val screen = screen(server)
        assertNull(screen.state.myRecipes)
        server.failing["recipes"] = IOException("Unable to resolve host")

        screen.state.loadMyRecipes()
        assertNull(screen.state.myRecipes)
        server.failing.clear()
        screen.state.loadMyRecipes()

        assertEquals(emptyList(), screen.state.myRecipes)
        assertTrue(screen.said.isEmpty())
    }

    @Test
    fun theDayShownFollowsTodayWhenItMovesOnOnlyIfItWasToday() = runTest {
        val following = screen(server(lunch))
        assertFalse(following.state.followToday(wednesday), "the same day moves nothing")

        assertTrue(following.state.followToday(thursday))
        assertEquals(thursday, following.state.date)
        assertEquals(TodayState.Place(thursday, thursday), following.state.place)

        // A day the person stepped to stays where it is.
        val stepped = screen(server(lunch))
        stepped.state.show(monday)
        assertTrue(stepped.state.followToday(thursday))
        assertEquals(monday, stepped.state.date)
        assertEquals(thursday, stepped.state.today)
    }

    @Test
    fun theDayTheFoodScreenAnsweredIsShownAndKept() = runTest {
        val screen = screen(server(lunch))
        val answered = dayOf(wednesday, lunch, extras = listOf(LogEntry(5, wednesday, "Apple", 80.0, 0.0)))

        screen.state.showDay(answered)

        assertEquals(Load.Ready(answered), screen.state.day)
        assertEquals(answered, screen.memory.recall<DayView>("day:$wednesday"))
    }

    @Test
    fun aMealMarkedIsSentForItsDayAndTheDayIsAskedForAgain() = runTest {
        val server = server(lunch)
        val screen = screen(server)
        screen.state.refresh()
        server.asked.clear()

        screen.state.setStatus((screen.state.day as Load.Ready).value, lunch, MealStatus.EATEN)
        advanceUntilIdle()

        assertEquals(listOf("status $monday 2 LUNCH EATEN"), server.asked)
        assertEquals(1, screen.state.reloads)
        // The load keyed by that counter shows what the server now says.
        server.dayAnswer = { dayOf(it, lunch.copy(status = MealStatus.EATEN)) }
        screen.state.refresh()
        assertEquals(MealStatus.EATEN, screen.state.shownMeals().single().status)
    }

    @Test
    fun aChangeThatFailsSaysWhyKeepsTheDayAndStillAsksAgain() = runTest {
        val server = server(lunch)
        val screen = screen(server)
        screen.state.refresh()
        server.failing["status $monday 2 LUNCH SKIPPED"] = IOException("Unable to resolve host")

        screen.state.setStatus((screen.state.day as Load.Ready).value, lunch, MealStatus.SKIPPED)
        advanceUntilIdle()

        // Never the exception's own text: a plain reason.
        assertEquals(listOf("The server could not be reached."), screen.said)
        assertEquals(listOf(lunch), screen.state.shownMeals())
        assertEquals(1, screen.state.reloads)
    }

    @Test
    fun foodTypedIsLoggedOnTheShownDayAndAnEntryIsRetypedOrRemoved() = runTest {
        val server = server(lunch)
        val screen = screen(server)
        val entry = LogEntry(9, wednesday, "Toast", 200.0, 6.0)

        screen.state.logFood("Apple", 80.0, 0.5)
        screen.state.retype(entry, "Toast and jam", 260.0, 7.0)
        screen.state.removeLog(9)
        advanceUntilIdle()

        assertEquals(listOf(LogEntry(date = wednesday, description = "Apple", kcal = 80.0, proteinG = 0.5)), server.logged)
        assertEquals(listOf(9L to LogTextInput("Toast and jam", 260.0, 7.0)), server.retyped)
        assertEquals(listOf("log", "retype 9", "delete 9"), server.asked)
        assertEquals(3, screen.state.reloads)
    }

    @Test
    fun aRefusedLogEntryIsSaidWithTheServersOwnWords() = runTest {
        val server = server(lunch).apply { failing["log"] = AppError("That is too much.") }
        val screen = screen(server)

        screen.state.logFood("Cake", 99999.0, 0.0)
        advanceUntilIdle()

        assertEquals(listOf("That is too much."), screen.said)
    }

    @Test
    fun aStandardMealIsChosenAsEatenForTodayAndAPastDayButNotForALaterOne() = runTest {
        val server = server(lunch)
        val screen = screen(server)
        val today = dayOf(wednesday, lunch)

        screen.state.pickStandard(today, lunch, standardMeal)
        advanceUntilIdle()
        screen.state.pickStandard(dayOf(thursday, lunch), lunch, standardMeal)
        advanceUntilIdle()

        assertEquals(listOf("choose 2 LUNCH 21 eaten=true", "choose 2 LUNCH 21 eaten=false"), server.asked)
        assertFalse(screen.state.placing)
        assertEquals(2, screen.state.reloads)
    }

    @Test
    fun aSecondStandardMealWhileOneIsSentIsRefusedAndWhatBecameAStapleIsSaid() = runTest {
        val server = server(lunch).apply { chosen = StandardChosen(WeekPlan(monday, DailyTargets(2000, 120), emptyList(), emptyList()), listOf("Rice", "Oil")) }
        val screen = screen(server)
        val today = dayOf(wednesday, lunch)

        screen.state.pickStandard(today, lunch, standardMeal)
        // The first is on its way: the chips wait, and a tap on one is dropped.
        testScheduler.runCurrent()
        assertTrue(screen.state.placing)
        screen.state.pickStandard(today, lunch, standardMeal)
        advanceUntilIdle()

        assertEquals(listOf("choose 2 LUNCH 21 eaten=true"), server.asked)
        assertEquals(listOf("Back among the staples, to restock: Rice, Oil"), screen.said)
        assertFalse(screen.state.placing)
    }

    @Test
    fun aStandardMealThatIsRefusedSaysSoAndFreesTheChips() = runTest {
        val server = server(lunch).apply { failing["choose 2 LUNCH 21 eaten=true"] = AppError("That slot is taken.") }
        val screen = screen(server)

        screen.state.pickStandard(dayOf(wednesday, lunch), lunch, standardMeal)
        advanceUntilIdle()

        assertEquals(listOf("That slot is taken."), screen.said)
        assertFalse(screen.state.placing)
    }

    @Test
    fun aMarkingNotSentYetWhenThePhoneTurnsReachesTheServerOnceAndTodayMadeAgainShowsIt() = runTest {
        var dinnerStatus = MealStatus.PLANNED
        val dinner = PlannedMeal(2, MealSlot.DINNER, 9, "Stew", 1.0, 700.0, 40.0)
        val server = FakeServer { dayOf(it, dinner.copy(status = dinnerStatus)) }
        server.onStatus = { dinnerStatus = it }
        // The activity's screen, and the app's queue of Today's changes, which lets what is on its way end at a turn.
        val screen = Job(coroutineContext[Job])
        val queue = Job(coroutineContext[Job])
        val changes = ChangeQueue(CoroutineScope(coroutineContext + queue))
        val before = TodayState(server, CoroutineScope(coroutineContext + screen), changes, ScreenMemory(), { Strings.English }, { delay(4000) }, TodayState.start(wednesday))
        before.refresh()
        val shown = (before.day as Load.Ready).value

        // The client has not sent the marking yet (a change of the Plan on its way, issue 433) when the phone turns.
        val connection = CompletableDeferred<Unit>().also { server.unsent = it }
        before.setStatus(shown, dinner, MealStatus.SKIPPED)
        runCurrent()
        screen.cancel()
        val again = TodayState(server, this, ChangeQueue(this, changes.release()), ScreenMemory(), { Strings.English }, { delay(4000) }, before.place)
        launch { again.refresh() }
        runCurrent()
        connection.complete(Unit)
        advanceUntilIdle()

        assertEquals(1, server.asked.count { it.startsWith("status") }, "it reaches the server once")
        assertEquals(MealStatus.SKIPPED, again.shownMeals().single().status, "and Today shows what the server has")
        queue.cancel()
    }

    @Test
    fun theSentenceThatTheDayShowsWhatIsSavedComesOnlyOnceTheDayShowsIt() = runTest {
        var skipped = false
        val server = FakeServer { dayOf(it, if (skipped) lunch.copy(status = MealStatus.SKIPPED) else lunch) }
        server.onStatus = { skipped = true }
        // The server takes up the marking and the asking at once after a freeze, and reads the day before it writes it.
        server.landsLate += "status $monday 2 LUNCH SKIPPED"
        val shownWhenSaid = mutableListOf<MealStatus?>()
        lateinit var state: TodayState
        state = TodayState(server, this, ChangeQueue(this), ScreenMemory(), { Strings.English }, { sentence ->
            shownWhenSaid += (state.day as? Load.Ready)?.value?.meals?.single()?.status
            assertEquals("No answer from the server. This page shows what is saved now.", sentence)
            delay(4000)
        }, TodayState.start(wednesday))
        state.refresh()

        state.setStatus(dayOf(wednesday, lunch), lunch, MealStatus.SKIPPED)
        advanceUntilIdle()

        assertEquals(listOf<MealStatus?>(MealStatus.SKIPPED), shownWhenSaid, "skipped on the page as the sentence shows")
    }

    @Test
    fun aMarkingTheServerMadeWithoutAnAnswerInTimeShowsTheDayAsItIsWithoutWaitingForItself() = runTest(timeout = 10.seconds) {
        var skipped = false
        val server = FakeServer { dayOf(it, if (skipped) lunch.copy(status = MealStatus.SKIPPED) else lunch) }
        server.onStatus = { skipped = true }
        // The server marks it, but answers after the app's 30 seconds (issue 437).
        server.tooLate += "status $monday 2 LUNCH SKIPPED"
        // Today is made again while a change of the Today before is on its way: its own load waits for every change on its way.
        val changes = ChangeQueue(this)
        val earlier = CompletableDeferred<Unit>()
        changes.alongside { earlier.await() }
        val said = mutableListOf<String>()
        val state = TodayState(server, this, changes, ScreenMemory(), { Strings.English }, { said += it; delay(4000) }, TodayState.start(wednesday))

        state.setStatus(dayOf(wednesday, lunch), lunch, MealStatus.SKIPPED)
        earlier.complete(Unit)
        // Asking for the day through Today's own load would wait for this very change, and this would never return.
        changes.afterThoseMade {}
        advanceUntilIdle()

        assertEquals(MealStatus.SKIPPED, state.shownMeals().single().status, "the day as the server has it")
        assertEquals(listOf("No answer from the server. This page shows what is saved now."), said)
    }
}
