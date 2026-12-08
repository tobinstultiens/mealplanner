package dev.tobins.mealplanner.app.recipes

import androidx.compose.runtime.saveable.SaverScope
import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.MealStatus
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeKeeps
import dev.tobins.mealplanner.api.RecipeKind
import dev.tobins.mealplanner.api.RecipeSettings
import dev.tobins.mealplanner.api.RecipeSource
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.api.RecipeTopping
import dev.tobins.mealplanner.api.Routines
import dev.tobins.mealplanner.api.StandardSwitch
import dev.tobins.mealplanner.api.ToppingInput
import dev.tobins.mealplanner.app.ScreenMemory
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.ui.ChangeQueue
import dev.tobins.mealplanner.app.ui.Load
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the recipe page loads, sends and shows while that runs or fails, without drawing it. */
@OptIn(ExperimentalCoroutinesApi::class)
class RecipeStateTest {
    private fun summary(added: Boolean = true, inRotation: Boolean = true) = RecipeSummary(
        4, "Pasta", "Dinner", emptyList(), 2, RecipeSource.COOKING_SITE, RecipeKind.MEAL, plannable = true, added = added, inRotation = inRotation,
    )

    private fun detail(summary: RecipeSummary = summary()) = RecipeDetail(summary, emptyList(), "Boil.", emptyList())

    /** A server that answers after [latency] ms with the recipe it holds, changed by what it is asked, and remembers what it was asked. */
    private class FakeServer(var held: RecipeDetail) : RecipeServer {
        val asked = mutableListOf<String>()
        var latency = 100L

        /** The call, by its name, that fails with this; the others go on answering. */
        val failing = mutableMapOf<String, Exception>()
        var routines = Routines()
        var staples = emptyList<String>()

        /** The calls, by name, that are made but whose answer is lost on the way back, as when the app gives up waiting first. */
        val lostAnswers = mutableSetOf<String>()

        /** The calls, by name, that are made but whose answer comes after the client's limit, which fails them as it does on every platform. */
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
         * The calls, by name, whose answer is read when they are asked but arrives this many ms later than the others', as
         * one held up on its way back while a change sent after it is answered first.
         */
        val lateBy = mutableMapOf<String, Long>()

        /** The calls, by name, whose answer waits until the test completes this; the first such call waits, the later ones do not. */
        val holding = mutableMapOf<String, CompletableDeferred<Unit>>()

        /** How many calls ran at once, at most: one when every change waited for the one before it. */
        var mostAtOnce = 0
        private var running = 0

        private suspend fun <T> call(name: String, answer: () -> T): T {
            asked += name
            running++
            mostAtOnce = maxOf(mostAtOnce, running)
            try {
                delay(latency)
                holding.remove(name)?.await()
                failing[name]?.let { throw it }
                if (name in landsLate) {
                    landing = { answer() }
                    throw HttpRequestTimeoutException("http://server/$name", 30_000)
                }
                val answered = answer()
                lateBy[name]?.let { delay(it) }
                if (name in tooLate) throw HttpRequestTimeoutException("http://server/$name", 30_000)
                return answered.also { if (name in lostAnswers) throw IOException("timeout") }
            } finally {
                running--
            }
        }

        private fun change(change: (RecipeSummary) -> RecipeSummary) = held.copy(summary = change(held.summary)).also { held = it }

        override suspend fun recipe(id: Long) = call("recipe $id") { held.also { land() } }
        override suspend fun routines() = call("routines") { routines }
        override suspend fun setRecipeAdded(id: Long, added: Boolean, inRotation: Boolean) =
            call("added $added $inRotation") { change { it.copy(added = added, inRotation = inRotation) } }
        override suspend fun setMealStatus(weekStart: String, day: Int, slot: MealSlot, status: MealStatus) {
            call("status $weekStart $day $slot $status") {}
        }
        override suspend fun deleteRecipe(id: Long) = call("delete $id") {}
        override suspend fun rateRecipe(id: Long, rating: Int?) = call("rate $rating") { change { it.copy(rating = rating) } }
        override suspend fun setRecipeRotation(id: Long, inRotation: Boolean) = call("rotation $inRotation") { change { it.copy(inRotation = inRotation) } }
        override suspend fun setStandardMeal(id: Long, standard: Boolean) =
            call("standard $standard") { StandardSwitch(change { it.copy(standardMeal = standard) }, staples) }
        override suspend fun updateRecipeSettings(id: Long, settings: RecipeSettings) =
            call("settings ${settings.mealSlots}") { change { it.copy(kind = settings.kind, mealSlots = settings.mealSlots) } }
        override suspend fun setRecipeKeeps(id: Long, keeps: RecipeKeeps) =
            call("keeps ${keeps.days} ${keeps.vacuumDays}") { change { it.copy(keepsDays = keeps.days, keepsVacuumDays = keeps.vacuumDays) } }
        override suspend fun setRecipeToppings(id: Long, toppings: List<ToppingInput>) =
            call("toppings ${toppings.size}") { held.copy(toppings = toppings.map { RecipeTopping(it.ingredientId, "Topping ${it.ingredientId}", it.grams) }).also { held = it } }
        override suspend fun saveRoutines(routines: Routines) = call("save routines") { routines.also { this.routines = it } }
    }

    /**
     * The sentences the page said, and what it announced, with the answer a person gives to "Undo" after [shownFor] ms;
     * [showing] counts the offers of "Undo" on screen now.
     */
    private class FakeVoice(val shownFor: Long = 4000) : RecipeVoice {
        val said = mutableListOf<String>()
        val announced = mutableListOf<Pair<String, Int>>()
        val offered = mutableListOf<String>()
        var undoTapped = false
        var showing = 0
        override val undoMillis = 10_000L

        override suspend fun say(sentence: String) {
            said += sentence
            delay(shownFor)
        }

        override suspend fun announceAdded(message: String, unlinked: Int): Boolean {
            announced += message to unlinked
            return answer()
        }

        override suspend fun offerUndo(message: String): Boolean {
            offered += message
            return answer()
        }

        private suspend fun answer(): Boolean {
            showing++
            try {
                delay(shownFor)
                return undoTapped
            } finally {
                showing--
            }
        }
    }

    private class Page(val server: FakeServer, val state: RecipeState, val voice: FakeVoice, val memory: ScreenMemory)

    /** A page of recipe 4 in [scope], which ends as the person leaves it; its [changes] run in the test's own scope, as the app's outlive a page. */
    private fun TestScope.page(
        server: FakeServer,
        memory: ScreenMemory = ScreenMemory(),
        voice: FakeVoice = FakeVoice(),
        scope: CoroutineScope = this,
        changes: ChangeQueue = ChangeQueue(this),
    ) = Page(server, RecipeState(server, scope, changes, memory, 4, { Strings.English }, voice), voice, memory)

    private fun RecipeState.shown() = (recipe as Load.Ready).value.summary

    private fun RecipeState.toppings() = (recipe as Load.Ready).value.toppings

    @Test
    fun aRecipeLoadsWithTheRoutinesAndIsKeptForThePageThatComesBack() = runTest {
        val server = FakeServer(detail())
        server.routines = Routines(breakfast = 4)
        val page = page(server)
        assertEquals(Load.Loading, page.state.recipe)
        assertNull(page.state.routines)

        page.state.refresh()

        assertEquals("Pasta", page.state.shown().title)
        assertEquals(Routines(breakfast = 4), page.state.routines)
        assertEquals(listOf("recipe 4", "routines"), server.asked)
        // A page that comes back starts from what was shown and asks again behind it.
        assertEquals("Pasta", page(server, page.memory).state.shown().title)
    }

    @Test
    fun aRefreshThatFailsKeepsTheRecipeShownAndTellsThroughTheNoticeNotASnackbar() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()
        server.failing["recipe 4"] = IOException("Unable to resolve host")

        page.state.refresh()

        assertEquals("Pasta", page.state.shown().title)
        assertTrue(page.state.loaded.refreshFailed)
        assertTrue(page.voice.said.isEmpty())
    }

    @Test
    fun aRecipeThatCannotBeLoadedAtAllIsShownAsFailedAndTheRetryAsksAgain() = runTest {
        val server = FakeServer(detail())
        server.failing["recipe 4"] = AppError("There is no such recipe.")
        val page = page(server)

        page.state.refresh()
        assertEquals(Load.Failed("There is no such recipe."), page.state.recipe)

        server.failing.clear()
        page.state.reload()
        assertEquals(1, page.state.reloads)
        page.state.refresh()
        assertEquals("Pasta", page.state.shown().title)
    }

    @Test
    fun takingARecipeIntoMyRecipesShowsTheAnswerAndAnnouncesIt() = runTest {
        val server = FakeServer(detail(summary(added = false)))
        val page = page(server)
        page.state.refresh()
        server.asked.clear()

        page.state.add(inRotation = false)
        runCurrent()
        assertTrue(page.state.busy, "a line shows it is on its way")
        advanceUntilIdle()

        assertEquals(listOf("added true false"), server.asked)
        assertTrue(page.state.shown().added)
        assertFalse(page.state.shown().inRotation, "the planner was told not to pick it")
        assertEquals(listOf("“Pasta” added" to 0), page.voice.announced)
        assertFalse(page.state.busy)
    }

    @Test
    fun undoingTheAddingPutsTheRecipeBackInTheBank() = runTest {
        val server = FakeServer(detail(summary(added = false)))
        val page = page(server, voice = FakeVoice().apply { undoTapped = true })
        page.state.refresh()
        server.asked.clear()

        page.state.add(inRotation = true)
        advanceUntilIdle()

        assertEquals(listOf("added true true", "added false true"), server.asked)
        assertFalse(page.state.shown().added)
    }

    @Test
    fun removingARecipeShowsTheAnswerRemembersWhatItWasAndOffersUndo() = runTest {
        val server = FakeServer(detail(summary(inRotation = false)))
        val page = page(server)
        page.state.refresh()
        server.asked.clear()
        var remembered: Boolean? = null

        page.state.putBack { remembered = it }
        advanceUntilIdle()

        assertFalse(page.state.shown().added)
        assertEquals(false, remembered)
        assertEquals(listOf("“Pasta” is back in the bank"), page.voice.offered)
        assertEquals(listOf("added false true"), server.asked, "no undo was tapped")
    }

    @Test
    fun undoingTheRemovalAddsTheRecipeAgainAsItWas() = runTest {
        val server = FakeServer(detail(summary(inRotation = false)))
        val page = page(server, voice = FakeVoice().apply { undoTapped = true })
        page.state.refresh()
        server.asked.clear()

        page.state.putBack {}
        advanceUntilIdle()

        assertEquals(listOf("added false true", "added true false"), server.asked)
        assertTrue(page.state.shown().added)
        assertFalse(page.state.shown().inRotation)
    }

    @Test
    fun aFailedAddingKeepsWhatWasShownAndSaysSo() = runTest {
        val server = FakeServer(detail(summary(added = false)))
        val page = page(server)
        page.state.refresh()
        server.failing["added true true"] = IOException("Unable to resolve host")

        page.state.add(inRotation = true)
        advanceUntilIdle()

        assertFalse(page.state.shown().added, "the recipe stays as it was")
        assertEquals(listOf("Could not add: the server could not be reached."), page.voice.said)
        assertTrue(page.voice.announced.isEmpty())
        assertFalse(page.state.busy)
    }

    @Test
    fun aRecipeThatIsPlannedSaysSoWhenPutBackAndStays() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()
        server.failing["added false true"] = AppError("It is in this week's plan.")
        var remembered: Boolean? = null

        page.state.putBack { remembered = it }
        advanceUntilIdle()

        assertTrue(page.state.shown().added)
        assertNull(remembered)
        assertEquals(listOf("Could not remove: It is in this week's plan."), page.voice.said)
        assertTrue(page.voice.offered.isEmpty())
    }

    @Test
    fun aSecondAddWhileTheFirstRunsSendsNothingMoreAndWhatIsTappedAfterItIsSentInTurn() = runTest {
        val server = FakeServer(detail(summary(added = false)))
        val page = page(server)
        page.state.refresh()
        server.asked.clear()

        page.state.add(inRotation = true)
        runCurrent()
        page.state.add(inRotation = true)
        page.state.putBack {}
        page.state.markEaten(MealPlace("2026-11-16", 1, MealSlot.DINNER)) {}
        advanceUntilIdle()
        // The second adding finds the recipe mine already; the removal and the meal go after the first, one at a time.
        assertEquals(listOf("added true true", "added false true", "status 2026-11-16 1 DINNER EATEN"), server.asked)
        assertEquals(1, server.mostAtOnce)
        assertEquals(listOf("“Pasta” added" to 0), page.voice.announced)
    }

    @Test
    fun theMealTheRecipeWasOpenedFromIsMarkedEatenOrTheFailureIsSaid() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        val place = MealPlace("2026-11-16", 2, MealSlot.DINNER)
        var eaten = false

        page.state.markEaten(place) { eaten = true }
        advanceUntilIdle()
        assertTrue(eaten)
        assertEquals(listOf("status 2026-11-16 2 DINNER EATEN"), server.asked)

        eaten = false
        server.failing["status 2026-11-16 2 DINNER EATEN"] = IOException("Unable to resolve host")
        page.state.markEaten(place) { eaten = true }
        advanceUntilIdle()
        assertFalse(eaten)
        assertEquals(listOf("Could not mark the meal as eaten: the server could not be reached."), page.voice.said)
    }

    @Test
    fun deletingLeavesThePageWhenItIsGoneAndSaysWhyWhenItIsNot() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()
        var left = false
        server.failing["delete 4"] = AppError("It is in this week's plan.")

        page.state.delete { left = true }
        advanceUntilIdle()
        assertFalse(left)
        assertEquals(listOf("Could not delete: It is in this week's plan."), page.voice.said)
        assertEquals("Pasta", page.state.shown().title, "the recipe stays")

        server.failing.clear()
        page.state.delete { left = true }
        advanceUntilIdle()
        assertTrue(left)
    }

    @Test
    fun theRotationTheKeepsAndTheStandardMealAreSavedWhileALineShowsTheyAreOnTheirWay() = runTest {
        val server = FakeServer(detail())
        server.staples = listOf("rice")
        val page = page(server)
        page.state.refresh()

        page.state.setInRotation(false)
        runCurrent()
        assertTrue(page.state.busy)
        advanceUntilIdle()
        assertFalse(page.state.shown().inRotation)

        page.state.setKeeps { RecipeKeeps(days = 3, vacuumDays = 5) }
        advanceUntilIdle()
        assertEquals(3, page.state.shown().keepsDays)
        assertEquals(5, page.state.shown().keepsVacuumDays)

        page.state.setStandard(true)
        advanceUntilIdle()
        assertTrue(page.state.shown().standardMeal)
        assertEquals(listOf("rice"), page.state.standardMarked?.addedStaples)

        page.state.setStandard(false)
        advanceUntilIdle()
        assertNull(page.state.standardMarked)
        assertFalse(page.state.busy)
    }

    @Test
    fun aFailedRotationKeepsWhatWasShownAndSaysSo() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()
        server.failing["rotation false"] = IOException("Unable to resolve host")

        page.state.setInRotation(false)
        advanceUntilIdle()

        assertTrue(page.state.shown().inRotation)
        assertEquals(listOf("Could not change the rotation: the server could not be reached."), page.voice.said)
        assertFalse(page.state.busy)
    }

    @Test
    fun theRatingTheSettingsAndTheRoutinesAreSaved() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()

        page.state.rate(4)
        page.state.planAs(MealSlot.LUNCH, on = true)
        page.state.setRoutine(MealSlot.SNACK, pinned = true)
        advanceUntilIdle()
        assertEquals(4, page.state.shown().rating)
        assertEquals(listOf(MealSlot.LUNCH), page.state.shown().mealSlots)
        assertEquals(Routines(snack = 4), page.state.routines)
        assertFalse(page.state.busy)
    }

    @Test
    fun theToppingsAreSavedAndTheAnswerIsShownOrTheFailureSaid() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()

        page.state.setTopping(9, 20.0)
        advanceUntilIdle()
        assertEquals(listOf("recipe 4", "routines", "toppings 1"), server.asked)
        assertTrue(page.voice.said.isEmpty())

        server.failing["toppings 0"] = IOException("Unable to resolve host")
        page.state.removeTopping(9)
        advanceUntilIdle()
        assertEquals("Pasta", page.state.shown().title)
        assertEquals(1, page.voice.said.size)
    }

    @Test
    fun aChangeStillWaitingItsTurnWhenThePageIsLeftIsSentAllTheSameAndNothingIsOfferedOnIt() = runTest {
        val server = FakeServer(detail(summary(added = false)))
        val memory = ScreenMemory()
        val screen = Job(coroutineContext[Job])
        val page = page(server, memory, scope = CoroutineScope(coroutineContext + screen))
        page.state.refresh()
        server.asked.clear()

        page.state.add(inRotation = true)
        runCurrent()
        page.state.rate(5)
        // Back right after the tap: the adding is on its way and the rating waits behind it (issue 433).
        screen.cancel()
        advanceUntilIdle()

        assertEquals(listOf("added true true", "rate 5"), server.asked)
        assertTrue(page.voice.announced.isEmpty(), "no Undo is offered on a page that is gone")
        // Kept for the recipe opened again, which starts from it.
        val again = page(server, memory).state.shown()
        assertTrue(again.added)
        assertEquals(5, again.rating)
    }

    @Test
    fun aDeletionAnsweredAfterThePageWasLeftDoesNotCloseTheScreenThePersonWentTo() = runTest {
        val server = FakeServer(detail())
        val screen = Job(coroutineContext[Job])
        val page = page(server, scope = CoroutineScope(coroutineContext + screen))
        page.state.refresh()
        var closed = false

        page.state.delete { closed = true }
        runCurrent()
        screen.cancel()
        advanceUntilIdle()

        assertEquals("delete 4", server.asked.last())
        assertFalse(closed)
    }

    @Test
    fun theRecipeOpenedAgainWhileItsChangesAreOnTheirWayAsksForItAfterThemAndBuildsOnThem() = runTest {
        val server = FakeServer(detail())
        val memory = ScreenMemory()
        val changes = ChangeQueue(this)
        val left = Job(coroutineContext[Job])
        val first = page(server, memory, scope = CoroutineScope(coroutineContext + left), changes = changes)
        first.state.refresh()
        val topping = CompletableDeferred<Unit>().also { server.holding["toppings 1"] = it }
        first.state.setTopping(1, 10.0)
        runCurrent()
        left.cancel()

        // Opened again at once, and another topping chosen before the first is in.
        val again = page(server, memory, changes = changes)
        launch { again.state.refresh() }
        runCurrent()
        again.state.setTopping(2, 20.0)
        advanceTimeBy(1_000)
        assertEquals(1, server.asked.count { it == "recipe 4" }, "the recipe is not asked for before the first topping is in")
        topping.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf(1L, 2L), again.state.toppings().map { it.ingredientId }, "the second builds on the first")
        assertEquals(listOf(1L, 2L), server.held.toppings.map { it.ingredientId })
    }

    @Test
    fun aRatingThePlannerSettingsOrTheRoutinesThatCannotBeSavedSaySo() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()
        listOf("rate 4", "settings [LUNCH]", "save routines").forEach { server.failing[it] = IOException("Unable to resolve host") }

        page.state.rate(4)
        page.state.planAs(MealSlot.LUNCH, on = true)
        page.state.setRoutine(MealSlot.SNACK, pinned = true)
        advanceUntilIdle()

        assertEquals(
            listOf(
                "Could not save the rating: the server could not be reached.",
                "Could not change which meals it is planned as: the server could not be reached.",
                "Could not save the breakfast or snack of every day: the server could not be reached.",
            ),
            page.voice.said,
        )
        assertNull(page.state.shown().rating, "the recipe stays as it was")
        assertTrue(page.state.shown().mealSlots.isEmpty())
        assertEquals(Routines(), page.state.routines)
    }

    @Test
    fun aChangeTappedWhileAnotherRunsIsSentAfterItHasEndedInTheOrderTappedForEveryControl() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()
        server.asked.clear()

        page.state.rate(2)
        runCurrent()
        page.state.planAs(MealSlot.LUNCH, on = true)
        page.state.setInRotation(false)
        page.state.setStandard(true)
        page.state.setKeeps { it.copy(days = 3) }
        page.state.setRoutine(MealSlot.BREAKFAST, pinned = true)
        page.state.setTopping(9, 20.0)
        runCurrent()
        assertTrue(page.state.busy, "a line shows that changes are on their way")
        advanceUntilIdle()

        assertEquals(listOf("rate 2", "settings [LUNCH]", "rotation false", "standard true", "keeps 3 null", "save routines", "toppings 1"), server.asked)
        assertEquals(1, server.mostAtOnce, "one change at a time")
        with(page.state.shown()) {
            assertEquals(2, rating)
            assertEquals(listOf(MealSlot.LUNCH), mealSlots)
            assertFalse(inRotation)
            assertTrue(standardMeal)
            assertEquals(3, keepsDays)
        }
        assertEquals(listOf(9L), page.state.toppings().map { it.ingredientId })
        assertEquals(Routines(breakfast = 4), page.state.routines)
        assertTrue(page.voice.said.isEmpty())
        assertFalse(page.state.busy)
    }

    @Test
    fun aFirstChangeThatFailsSaysSoAndTheOneTappedAfterItIsStillSent() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()
        server.asked.clear()
        server.failing["rate 2"] = IOException("Unable to resolve host")

        page.state.rate(2)
        runCurrent()
        page.state.setInRotation(false)
        advanceUntilIdle()

        assertEquals(listOf("rate 2", "recipe 4", "routines", "rotation false"), server.asked, "the recipe asked for again after a lost answer")
        assertEquals(1, server.mostAtOnce)
        assertNull(page.state.shown().rating)
        assertFalse(page.state.shown().inRotation)
        assertEquals(listOf("Could not save the rating: the server could not be reached."), page.voice.said)
    }

    @Test
    fun aChangeThatEndsAfterThePageWasLeftOrAnotherRecipeOpenedWritesNothingIntoTheRecipeShownThen() = runTest {
        val server = FakeServer(detail())
        val memory = ScreenMemory()
        val left = Job(coroutineContext[Job])
        val first = page(server, memory, scope = CoroutineScope(coroutineContext + left))
        first.state.refresh()
        first.state.rate(5)
        runCurrent()
        left.cancel()
        // The rating is still sent (issue 433); the same recipe opened again shows what the server has, and the page that
        // was left says nothing.
        val again = page(server, memory)
        again.state.refresh()
        advanceUntilIdle()
        assertEquals(5, again.state.shown().rating)
        assertTrue(first.voice.said.isEmpty())

        // Another recipe opened while a change of this one runs keeps its own; the answer goes to the recipe it was made for.
        again.state.rate(3)
        runCurrent()
        val soupServer = FakeServer(detail(summary().copy(id = 7, title = "Soup")))
        val soup = RecipeState(soupServer, this, ChangeQueue(this), memory, 7, { Strings.English }, FakeVoice())
        soup.refresh()
        advanceUntilIdle()
        assertEquals("Soup", soup.shown().title)
        assertNull(soup.shown().rating)
        assertEquals(3, page(server, memory).state.shown().rating, "kept for the recipe it was made for")
    }

    @Test
    fun aChangeMadeWhileTheRecipeIsDeletedIsNotSentOnceTheRecipeIsGone() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()
        server.asked.clear()
        var left = false

        page.state.delete { left = true }
        runCurrent()
        page.state.rate(3)
        advanceUntilIdle()

        assertTrue(left)
        assertEquals(listOf("delete 4"), server.asked, "a deleted recipe has nothing to rate")
        assertTrue(page.voice.said.isEmpty())
    }

    @Test
    fun aChangeMadeWhileADeletionThatFailsRunsIsSentAfterIt() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()
        server.asked.clear()
        server.failing["delete 4"] = AppError("It is in this week's plan.")
        var left = false

        page.state.delete { left = true }
        runCurrent()
        page.state.rate(3)
        advanceUntilIdle()

        assertFalse(left)
        assertEquals(listOf("delete 4", "rate 3"), server.asked)
        assertEquals(1, server.mostAtOnce)
        assertEquals(3, page.state.shown().rating)
        assertEquals(listOf("Could not delete: It is in this week's plan."), page.voice.said)
    }

    @Test
    fun aChangeMadeWhileTheRecipeIsPutBackIsSentAfterItForTheRecipeNowInTheBank() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()
        server.asked.clear()

        page.state.putBack {}
        runCurrent()
        page.state.rate(3)
        advanceUntilIdle()

        assertEquals(listOf("added false true", "rate 3"), server.asked)
        assertEquals(1, server.mostAtOnce)
        assertFalse(page.state.shown().added, "the answer of the rating is the bank's recipe")
        assertEquals(3, page.state.shown().rating)
        assertEquals(listOf("“Pasta” is back in the bank"), page.voice.offered)
    }

    @Test
    fun twoChoicesMadeQuicklyOfTheMealsTheKeepsTheToppingsOrTheRoutinesBothCount() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()

        page.state.planAs(MealSlot.LUNCH, on = true)
        page.state.planAs(MealSlot.DINNER, on = true)
        page.state.setKeeps { it.copy(days = 3) }
        page.state.setKeeps { it.copy(vacuumDays = 5) }
        page.state.setTopping(9, 20.0)
        page.state.setTopping(10, 30.0)
        page.state.setRoutine(MealSlot.BREAKFAST, pinned = true)
        page.state.setRoutine(MealSlot.SNACK, pinned = true)
        advanceUntilIdle()

        // Each was worked out from the answer to the one before it, not from what the page showed when it was tapped.
        assertEquals(listOf(MealSlot.LUNCH, MealSlot.DINNER), page.state.shown().mealSlots)
        assertEquals(3, page.state.shown().keepsDays)
        assertEquals(5, page.state.shown().keepsVacuumDays)
        assertEquals(listOf(9L, 10L), page.state.toppings().map { it.ingredientId })
        assertEquals(Routines(breakfast = 4, snack = 4), page.state.routines)
    }

    @Test
    fun aChoiceAfterOneThatFailedDoesNotCarryTheFailedOneAlong() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()
        server.asked.clear()
        server.failing["settings [LUNCH]"] = IOException("Unable to resolve host")

        page.state.planAs(MealSlot.LUNCH, on = true)
        page.state.planAs(MealSlot.DINNER, on = true)
        advanceUntilIdle()

        assertEquals(listOf("settings [LUNCH]", "recipe 4", "routines", "settings [DINNER]"), server.asked)
        assertEquals(listOf(MealSlot.DINNER), page.state.shown().mealSlots)
        assertEquals(listOf("Could not change which meals it is planned as: the server could not be reached."), page.voice.said)
    }

    @Test
    fun theUndoOnOfferIsKeptWithTheTimeItHasLeftAndOfferedAgainForThatTime() = runTest {
        val server = FakeServer(detail(summary(added = false)))
        val memory = ScreenMemory()
        val page = page(server, memory, voice = FakeVoice(shownFor = Long.MAX_VALUE))
        page.state.refresh()

        page.state.add(inRotation = true)
        advanceTimeBy(100 + 4_000)
        runCurrent()
        val kept = page.state.offered
        assertEquals(UndoOffer.Added("Pasta", 0, 6_000), kept, "a long snackbar's 10 s, 4 s of them gone")

        // The activity is made again: a new page offers the same "Undo" for the time it had left.
        val voice = FakeVoice(shownFor = Long.MAX_VALUE)
        val again = RecipeState(server, this, ChangeQueue(this), memory, 4, { Strings.English }, voice, kept)
        again.offerKept()
        runCurrent()
        assertEquals(listOf("“Pasta” added" to 0), voice.announced)
        advanceTimeBy(5_900)
        assertEquals(1, voice.showing)
        advanceTimeBy(200)
        assertEquals(0, voice.showing, "gone when the 10 s are up")
        assertNull(again.offered)
    }

    @Test
    fun theUndoOfferedAgainTakesTheAddingBackThoughTheRecipeHasNotLoadedAgainYet() = runTest {
        val server = FakeServer(detail(summary(added = true)))
        val voice = FakeVoice().apply { undoTapped = true }
        val page = RecipeState(server, this, ChangeQueue(this), ScreenMemory(), 4, { Strings.English }, voice, UndoOffer.Added("Pasta", 0, 6_000))

        page.offerKept()
        advanceUntilIdle()

        assertEquals(listOf("added false true"), server.asked)
        assertFalse(page.shown().added)
    }

    @Test
    fun theRecipeLoadedAgainThatAnswersAfterTheUndoOfferedAgainDoesNotPutTheAddingBack() = runTest {
        // The turned phone's screen asks for the recipe again and offers the kept "Undo", which the person taps at once. The
        // load was read before the undo was made but answers after it (issue 439).
        val server = FakeServer(detail(summary(added = true)))
        server.lateBy["recipe 4"] = 1_000
        val voice = FakeVoice(shownFor = 50).apply { undoTapped = true }
        val page = RecipeState(server, this, ChangeQueue(this), ScreenMemory(), 4, { Strings.English }, voice, UndoOffer.Added("Pasta", 0, 6_000))

        launch { page.refresh() }
        page.offerKept()
        advanceUntilIdle()

        assertEquals(listOf("recipe 4", "added false true", "routines"), server.asked)
        assertFalse(page.shown().added, "the answer to the undo, not the older recipe")
    }

    @Test
    fun theRoutinesLoadedAgainDoNotUndoARoutineSavedWhileTheyWereOnTheirWay() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()
        server.lateBy["routines"] = 1_000

        launch { page.state.refresh() }
        advanceTimeBy(150)
        page.state.setRoutine(MealSlot.BREAKFAST, pinned = true)
        advanceUntilIdle()

        assertEquals(Routines(breakfast = 4), page.state.routines, "the answer to the pinning, not the routines read before it")
    }

    @Test
    fun aNewUndoTakesThePlaceOfOneThatShows() = runTest {
        val server = FakeServer(detail())
        val voice = FakeVoice(shownFor = Long.MAX_VALUE)
        val page = page(server, voice = voice)
        page.state.refresh()

        page.state.putBack {}
        advanceTimeBy(1_000)
        page.state.add(inRotation = false)
        advanceTimeBy(1_000)
        runCurrent()

        assertEquals(1, voice.showing)
        assertEquals(UndoOffer.Added("Pasta", 0, 9_100), page.state.offered)
    }

    @Test
    fun theMealsAndTheRoutinesAreWorkedOutFromWhatTheRecipeHasThen() {
        val meal = summary().copy(mealSlots = listOf(MealSlot.LUNCH))
        assertEquals(RecipeSettings(RecipeKind.MEAL, listOf(MealSlot.LUNCH, MealSlot.DINNER)), meal.settingsWith(MealSlot.DINNER, on = true))
        assertEquals(RecipeSettings(RecipeKind.MEAL, listOf(MealSlot.LUNCH)), meal.settingsWith(MealSlot.LUNCH, on = true))
        assertEquals(RecipeSettings(RecipeKind.COMPONENT, emptyList()), meal.settingsWith(MealSlot.LUNCH, on = false))
        // A building block's slots do not count: choosing one makes it a meal of that slot only.
        val block = meal.copy(kind = RecipeKind.COMPONENT)
        assertEquals(RecipeSettings(RecipeKind.MEAL, listOf(MealSlot.DINNER)), block.settingsWith(MealSlot.DINNER, on = true))

        assertEquals(Routines(breakfast = 4, snack = 7), Routines(breakfast = 2, snack = 7).pinning(4, MealSlot.BREAKFAST, pinned = true))
        assertEquals(Routines(snack = 7), Routines(breakfast = 4, snack = 7).pinning(4, MealSlot.BREAKFAST, pinned = false))
        assertEquals(Routines(breakfast = 2), Routines(breakfast = 2).pinning(4, MealSlot.BREAKFAST, pinned = false), "another recipe's stays")
    }

    @Test
    fun aChangeMadeFromADialogOrMenuThatClosesAtOnceIsStillSentInItsTurn() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()
        server.asked.clear()

        page.state.rate(2)
        runCurrent()
        // The topping's dialog, the keeping time's menu and the routine's chip, each in a coroutine of its own that ends
        // as it closes, while the rating is still on its way.
        val closing = launch {
            page.state.setTopping(9, 20.0)
            page.state.setKeeps { it.copy(days = 3) }
            page.state.setRoutine(MealSlot.SNACK, pinned = true)
        }
        runCurrent()
        closing.cancel()
        advanceUntilIdle()

        assertEquals(listOf("rate 2", "toppings 1", "keeps 3 null", "save routines"), server.asked)
        assertEquals(listOf(9L), page.state.toppings().map { it.ingredientId })
        assertEquals(3, page.state.shown().keepsDays)
        assertEquals(Routines(snack = 4), page.state.routines)
    }

    @Test
    fun aChangeWaitingBehindOneWhoseAnswerWasLostIsWorkedOutFromWhatTheServerHasThen() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()
        server.asked.clear()
        // The server keeps it 3 days, but the app gives up waiting for the answer.
        server.lostAnswers += "keeps 3 null"

        page.state.setKeeps { it.copy(days = 3) }
        runCurrent()
        page.state.setKeeps { it.copy(vacuumDays = 5) }
        advanceUntilIdle()

        // Asked again before the second is worked out: it keeps the 3 days the server has, and the page shows what it has.
        assertEquals(listOf("keeps 3 null", "recipe 4", "routines", "keeps 3 5"), server.asked)
        assertEquals(3, page.state.shown().keepsDays)
        assertEquals(5, page.state.shown().keepsVacuumDays)
        assertEquals(listOf("Could not save how long it keeps."), page.voice.said)
    }

    @Test
    fun aChangeTheServerMadeThoughItsAnswerDidNotComeInTimeIsNotSaidToHaveFailedAndThePageShowsWhatTheServerHas() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()
        server.asked.clear()
        // The server saves the topping, but answers after the app's 30 seconds (issue 437).
        server.tooLate += "toppings 1"

        page.state.setTopping(9, 20.0)
        advanceUntilIdle()

        assertEquals(listOf("toppings 1", "recipe 4", "routines", "recipe 4", "routines"), server.asked)
        assertEquals(listOf(9L), page.state.toppings().map { it.ingredientId }, "the topping the server has")
        assertEquals(listOf("No answer from the server. This page shows what is saved now."), page.voice.said)
        assertFalse(page.state.loaded.refreshFailed)
        assertFalse(page.state.busy)
    }

    @Test
    fun aKeepingTimeTheServerMakesOnlyAfterReadingTheFirstAskingIsShownAllTheSame() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()
        server.asked.clear()
        // The server takes up the change and the asking at once after a freeze, and reads the recipe before it writes it.
        server.landsLate += "keeps 3 null"

        page.state.setKeeps { it.copy(days = 3) }
        advanceUntilIdle()

        assertEquals(3, page.state.shown().keepsDays, "the keeping time the server has")
        assertEquals(listOf("No answer from the server. This page shows what is saved now."), page.voice.said)
    }

    @Test
    fun everythingAChangeCanAlterOnThePageIsShownAsTheServerHasItAfterNoAnswer() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()
        server.tooLate += "rate 4"
        // What the server has by then, also of what the page did not change: rotation, standard meal, the meals it is
        // planned as, the keeping times, the toppings and the routines.
        val now = server.held.summary.copy(inRotation = false, standardMeal = true, mealSlots = listOf(MealSlot.LUNCH), keepsDays = 2, keepsVacuumDays = 5)
        server.held = server.held.copy(summary = now, toppings = listOf(RecipeTopping(9, "Topping 9", 20.0)))
        server.routines = Routines(snack = 4)

        page.state.rate(4)
        advanceUntilIdle()

        assertEquals(now.copy(rating = 4), page.state.shown())
        assertEquals(listOf(9L), page.state.toppings().map { it.ingredientId })
        assertEquals(Routines(snack = 4), page.state.routines)
        assertEquals(listOf("No answer from the server. This page shows what is saved now."), page.voice.said)
    }

    @Test
    fun aRecipeThatCannotBeAskedForAgainIsSaidAtOnceWithoutWaitingForTheRoutines() = runTest(timeout = 10.seconds) {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()
        server.asked.clear()
        server.tooLate += "toppings 1"
        server.failing["recipe 4"] = IOException("Unable to resolve host")
        // The routines would never be answered: the page must not wait for them once it cannot be refreshed anyway.
        server.holding["routines"] = CompletableDeferred()

        page.state.setTopping(9, 20.0)
        advanceUntilIdle()

        assertEquals(listOf("toppings 1", "recipe 4"), server.asked)
        assertEquals(listOf("No answer from the server. The change may have been saved; this page could not be refreshed."), page.voice.said)
        assertFalse(page.state.busy)
    }

    @Test
    fun aChangeWithoutAnAnswerWhoseRecipeCannotBeAskedForAgainSaysSoAndKeepsWhatWasShown() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()
        server.tooLate += "toppings 1"
        server.failing["recipe 4"] = IOException("Unable to resolve host")

        page.state.setTopping(9, 20.0)
        advanceUntilIdle()

        assertEquals(emptyList(), page.state.toppings(), "what was shown stays")
        assertTrue(page.state.loaded.refreshFailed, "the line says it may be out of date")
        assertEquals(listOf("No answer from the server. The change may have been saved; this page could not be refreshed."), page.voice.said)
    }

    @Test
    fun theUndoOnOfferIsSavedOnlyAsTheActivityIsMadeAgainNotAsThePageIsCoveredOrTheAppGoesBehind() = runTest {
        val server = FakeServer(detail(summary(added = false)))
        val page = page(server, voice = FakeVoice(shownFor = Long.MAX_VALUE))
        page.state.refresh()
        page.state.add(inRotation = true)
        advanceTimeBy(1_000)
        assertNotNull(page.state.offered)
        var recreating = false
        val saver = RecipeState.saver({ recreating }) { error("only saved here") }

        // Covered by the editor, or behind another app: the "Undo" of now is over when the person comes back (issue 433).
        assertNull(with(saver) { SaverScope { true }.save(page.state) })
        recreating = true
        assertNotNull(with(saver) { SaverScope { true }.save(page.state) })
    }

    @Test
    fun aChangeThatLosesItsConnectionOnARecipeOpenedAgainWhoseFirstLoadWasLeftAsksAgainWithoutWaitingForItself() = runTest {
        val server = FakeServer(detail())
        val memory = ScreenMemory()
        val queue = Job(coroutineContext[Job])
        val changes = ChangeQueue(CoroutineScope(coroutineContext + queue))
        val left = Job(coroutineContext[Job])
        val first = page(server, memory, scope = CoroutineScope(coroutineContext + left), changes = changes)
        first.state.refresh()
        val rating = CompletableDeferred<Unit>().also { server.holding["rate 5"] = it }
        first.state.rate(5)
        runCurrent()
        left.cancel()

        // Opened again while the rating is on its way: its first load waits its turn, and a rating is tapped behind it.
        val shown = Job(coroutineContext[Job])
        val again = page(server, memory, scope = CoroutineScope(coroutineContext + shown), changes = changes)
        launch(shown) { again.state.refresh() }
        runCurrent()
        server.failing["rate 3"] = IOException("Unable to resolve host")
        again.state.rate(3)
        runCurrent()
        // The first load is left before its turn came (the app went behind another and came back), and the rating's
        // connection is lost: the page asks for the recipe again from inside that change (issue 433, review of PR 453).
        shown.cancel()
        rating.complete(Unit)
        advanceUntilIdle()

        assertFalse(changes.busy, "the queue ends: a change never waits for itself")
        assertEquals(listOf("rate 5", "rate 3", "recipe 4"), server.asked.drop(2).filter { !it.startsWith("routines") })
        queue.cancel()
    }

    @Test
    fun aChangeThatCouldNotConnectIsSaidAsNotReachedNotAsMaybeMade() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()
        server.failing["toppings 1"] = ConnectTimeoutException("Connect timeout has expired", null)

        page.state.setTopping(9, 20.0)
        advanceUntilIdle()

        assertEquals(listOf("Could not save the toppings: the server could not be reached."), page.voice.said)
        assertEquals(emptyList(), page.state.toppings())
    }
}
