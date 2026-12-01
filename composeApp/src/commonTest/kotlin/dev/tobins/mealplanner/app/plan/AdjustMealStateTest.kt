package dev.tobins.mealplanner.app.plan

import dev.tobins.mealplanner.api.AddOn
import dev.tobins.mealplanner.api.MealLine
import dev.tobins.mealplanner.api.MealLineChange
import dev.tobins.mealplanner.api.MealLines
import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.app.ScreenMemory
import dev.tobins.mealplanner.app.recipes.MealPlace
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.ui.Load
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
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

/** What the Adjust screen loads, sends and shows while that runs or fails, without drawing it. */
@OptIn(ExperimentalCoroutinesApi::class)
class AdjustMealStateTest {
    private val place = MealPlace("2026-11-16", 2, MealSlot.DINNER)
    private val rice = MealLine(1, "Rice", 100.0, recipeGrams = 100.0)
    private val beef = MealLine(2, "Beef", 150.0, recipeGrams = 150.0)
    private val cheese = AddOn(3, "Cheese", 30.0)

    /**
     * A server that keeps the changes it was sent and answers the meal with them, as the real one does; it answers after
     * [latency] ms and remembers when each save began and ended.
     */
    private class FakeServer(private val place: MealPlace, private val lines: List<MealLine>) : AdjustMealServer {
        val asked = mutableListOf<String>()
        var latency = 100L
        var changes = emptyList<MealLineChange>()
        var addOns = emptyList<AddOn>()

        /** The call, by its name, that fails with this; the others go on answering. */
        val failing = mutableMapOf<String, Exception>()
            /** The calls, by name, that are made but answered after the client's limit, which fails them as it does on every platform. */
            val tooLate = mutableSetOf<String>()

        private suspend fun <T> call(name: String, answer: () -> T): T {
            asked += name
            delay(latency)
            failing[name]?.let { throw it }
            return answer().also { if (name.startsWith("adjust")) asked += "$name ended" }.also { if (name in tooLate) throw HttpRequestTimeoutException("http://server/$name", 30_000) }
        }

        private fun meal(): MealLines {
            val shown = lines.map { line ->
                changes.firstOrNull { it.ingredientId == line.ingredientId }?.let { line.copy(grams = it.grams, changed = true) } ?: line
            } + changes.filter { change -> lines.none { it.ingredientId == change.ingredientId } }
                .map { MealLine(it.ingredientId, "Added ${it.ingredientId}", it.grams, fromRecipe = false, changed = true) }
            return MealLines(place.weekStart, place.day, place.slot, 7, "Rice bowl", 1.0, shown, 800.0, 40.0, 3.0, adjusted = changes.isNotEmpty())
        }

        override suspend fun mealLines(weekStart: String, day: Int, slot: MealSlot) = call("lines $weekStart $day $slot") { meal() }
        override suspend fun addOns(recipeId: Long) = call("addOns $recipeId") { addOns }
        override suspend fun adjustMeal(weekStart: String, day: Int, slot: MealSlot, changes: List<MealLineChange>) =
            call("adjust ${changes.map { it.ingredientId to it.grams }}") { this.changes = changes; meal() }
    }

    private class Screen(
        val server: FakeServer,
        val state: AdjustMealState,
        val said: MutableList<String>,
        val undoOffered: MutableList<String>,
        val memory: ScreenMemory,
    ) {
        /** The sentences whose Undo the person taps. */
        val tapped = mutableSetOf<String>()
    }

    /** A screen whose snackbar shows each sentence for 4 seconds. */
    private fun TestScope.screen(server: FakeServer = FakeServer(place, listOf(rice, beef)), memory: ScreenMemory = ScreenMemory()): Screen {
        val said = mutableListOf<String>()
        val offered = mutableListOf<String>()
        lateinit var screen: Screen
        val state = AdjustMealState(
            server, this, memory, place,
            say = { said += it; delay(4000) },
            offerUndo = { offered += it; delay(1000); it in screen.tapped },
        )
        screen = Screen(server, state, said, offered, memory)
        return screen
    }

    private fun AdjustMealState.shown() = (lines as Load.Ready).value

    @Test
    fun theMealsLinesLoadAndAreKeptForTheScreenThatComesBack() = runTest {
        val screen = screen()
        assertEquals(Load.Loading, screen.state.lines)

        screen.state.refresh()

        assertEquals(listOf(rice, beef), screen.state.shown().lines)
        assertEquals(7L, screen.state.recipeId)
        assertEquals(listOf("lines ${place.weekStart} 2 DINNER"), screen.server.asked)
        val back = screen(screen.server, screen.memory)
        assertEquals(listOf(rice, beef), back.state.shown().lines)
    }

    @Test
    fun aMealThatCannotBeLoadedAtAllIsShownAsFailedAndAFailedRefreshKeepsTheLines() = runTest {
        val failed = screen(FakeServer(place, listOf(rice)).apply { failing["lines ${place.weekStart} 2 DINNER"] = AppError("Not planned.") })
        failed.state.refresh()
        assertEquals(Load.Failed("Not planned."), failed.state.lines)

        val kept = screen()
        kept.state.refresh()
        kept.server.failing["lines ${place.weekStart} 2 DINNER"] = IOException("Unable to resolve host")
        kept.state.refresh()
        assertEquals(listOf(rice, beef), kept.state.shown().lines)
        assertTrue(kept.state.loaded.refreshFailed)
        assertTrue(kept.said.isEmpty(), "the line at the bottom says it, not a snackbar")
    }

    @Test
    fun theMealWaitsForItsAddOnsAndShowsWithoutThemWhenTheyCannotBeLoaded() = runTest {
        val server = FakeServer(place, listOf(rice, beef)).apply { addOns = listOf(cheese) }
        val screen = screen(server)
        assertTrue(screen.state.addOnsAnswered, "nothing is asked before the recipe is known")

        screen.state.refresh()
        assertFalse(screen.state.addOnsAnswered)
        screen.state.loadAddOns(7)
        assertTrue(screen.state.addOnsAnswered)
        assertEquals(listOf(cheese), screen.state.addOns)

        // A failure is no reason to keep the meal back: it shows with no chips.
        val without = screen(FakeServer(place, listOf(rice)).apply { failing["addOns 7"] = IOException("Unable to resolve host") })
        without.state.refresh()
        without.state.loadAddOns(7)
        assertTrue(without.state.addOnsAnswered)
        assertEquals(emptyList(), without.state.addOns)
        assertTrue(without.said.isEmpty())
    }

    @Test
    fun anEditSendsTheWholeListAndShowsTheMealTheServerAnswersWhileBusyIsUp() = runTest {
        val screen = screen()
        screen.state.refresh()
        screen.server.asked.clear()

        screen.state.setAmount(1, 80.0)
        runCurrent()
        assertTrue(screen.state.busy, "the buttons are off while it is sent")
        advanceUntilIdle()

        assertFalse(screen.state.busy)
        assertEquals(listOf("adjust [(1, 80.0)]", "adjust [(1, 80.0)] ended"), screen.server.asked)
        assertEquals(80.0, screen.state.shown().lines.first { it.ingredientId == 1L }.grams)
        // The answer is what a screen coming back starts from.
        assertEquals(80.0, screen(screen.server, screen.memory).state.shown().lines.first().grams)
    }

    @Test
    fun theEditsAreMadeFromTheMealTheEditsBeforeLeftAndOneAfterAnotherAreNeverSentTogether() = runTest {
        val screen = screen()
        screen.state.refresh()
        screen.server.asked.clear()

        screen.state.setAmount(1, 80.0)
        screen.state.leaveOut(beef, "Beef left out")
        advanceUntilIdle()

        assertEquals(
            listOf(
                "adjust [(1, 80.0)]", "adjust [(1, 80.0)] ended",
                "adjust [(1, 80.0), (2, 0.0)]", "adjust [(1, 80.0), (2, 0.0)] ended",
            ),
            screen.server.asked,
        )
        assertEquals(listOf(MealLineChange(1, 80.0), MealLineChange(2, 0.0)), screen.server.changes)
    }

    @Test
    fun aFailedSaveKeepsTheMealSaysWhyAndFreesTheButtons() = runTest {
        val screen = screen()
        screen.state.refresh()
        screen.server.failing["adjust [(1, 80.0)]"] = IOException("Unable to resolve host")

        screen.state.setAmount(1, 80.0)
        advanceUntilIdle()

        // Never the exception's own text: a plain reason.
        assertEquals(listOf("The server could not be reached."), screen.said)
        assertEquals(100.0, screen.state.shown().lines.first().grams)
        assertFalse(screen.state.busy)
        assertTrue(screen.undoOffered.isEmpty())
    }

    @Test
    fun aRefusedSaveIsSaidWithTheServersOwnWords() = runTest {
        val screen = screen()
        screen.state.refresh()
        screen.server.failing["adjust [(1, 6000.0)]"] = AppError("That is more than a meal can hold.")

        screen.state.setAmount(1, 6000.0)
        advanceUntilIdle()

        assertEquals(listOf("That is more than a meal can hold."), screen.said)
    }

    @Test
    fun anEditIsOfferedWithAnUndoThatTakesBackThatEditOnly() = runTest {
        val screen = screen()
        screen.state.refresh()
        screen.tapped += "Rice left out"

        screen.state.leaveOut(rice, "Rice left out")
        // While the Undo is on offer another edit is made; taking back the first leaves it.
        advanceTimeBy(500)
        screen.state.leaveOut(beef, "Beef left out")
        advanceUntilIdle()

        assertEquals(listOf("Rice left out", "Beef left out"), screen.undoOffered)
        assertEquals(listOf(MealLineChange(2, 0.0)), screen.server.changes, "the rice is back as the recipe has it, the beef stays left out")
    }

    @Test
    fun anEditMadeWhileAnUndoIsBeingSavedWaitsBehindIt() = runTest {
        val screen = screen()
        screen.state.refresh()
        screen.tapped += "Rice left out"
        screen.server.asked.clear()

        screen.state.leaveOut(rice, "Rice left out")
        // The Undo is tapped when the sentence has been showing for a second; its save is on its way now.
        advanceTimeBy(1100)
        runCurrent()
        assertTrue(screen.state.busy)
        screen.state.leaveOut(beef, "Beef left out")
        advanceUntilIdle()

        assertEquals(
            listOf(
                "adjust [(1, 0.0)]", "adjust [(1, 0.0)] ended",
                "adjust []", "adjust [] ended",
                "adjust [(2, 0.0)]", "adjust [(2, 0.0)] ended",
            ),
            screen.server.asked,
        )
    }

    @Test
    fun anUndoThatIsNotTappedSendsNothing() = runTest {
        val screen = screen()
        screen.state.refresh()
        screen.server.asked.clear()

        screen.state.reset("Back to the recipe")
        advanceUntilIdle()

        assertEquals(listOf("Back to the recipe"), screen.undoOffered)
        assertEquals(listOf("adjust []", "adjust [] ended"), screen.server.asked)
    }

    @Test
    fun anEditMadeBeforeTheMealIsLoadedIsDropped() = runTest {
        val screen = screen()

        screen.state.setAmount(1, 80.0)
        advanceUntilIdle()

        assertTrue(screen.server.asked.isEmpty())
        assertFalse(screen.state.busy)
    }

    @Test
    fun aQuickAddOnIsAddedOnTopOfWhatTheMealHasAndAPutBackIsSentWithoutAnUndo() = runTest {
        val screen = screen()
        screen.state.refresh()
        screen.server.asked.clear()

        screen.state.add(QuickAddOn(cheese, has = 0.0), "Cheese added")
        advanceUntilIdle()
        screen.state.putBack(rice)
        advanceUntilIdle()

        assertEquals(listOf("Cheese added"), screen.undoOffered, "a put back says nothing")
        assertEquals(listOf("adjust [(3, 30.0)]", "adjust [(3, 30.0)] ended", "adjust [(3, 30.0)]", "adjust [(3, 30.0)] ended"), screen.server.asked)
    }

    @Test
    fun aSaveTheServerMadeWithoutAnAnswerInTimeIsNotSaidToHaveFailedAndTheMealIsAskedForAgain() = runTest {
        val screen = screen()
        screen.state.refresh()
        screen.server.asked.clear()
        // The server saves it, but answers after the app's 30 seconds (issue 437).
        screen.server.tooLate += "adjust [(1, 80.0)]"

        screen.state.setAmount(1, 80.0)
        advanceUntilIdle()

        assertEquals(listOf("adjust [(1, 80.0)]", "adjust [(1, 80.0)] ended", "lines ${place.weekStart} 2 DINNER", "lines ${place.weekStart} 2 DINNER"), screen.server.asked)
        assertEquals(80.0, screen.state.shown().lines.first().grams, "the meal as the server has it")
        assertEquals(listOf("No answer from the server. This page shows what is saved now."), screen.said)
        assertFalse(screen.state.busy)
    }
}
