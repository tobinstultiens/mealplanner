package dev.tobins.mealplanner.app.recipes

import androidx.compose.runtime.saveable.SaverScope
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeKind
import dev.tobins.mealplanner.api.RecipeSource
import dev.tobins.mealplanner.api.RecipeSummary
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
        override suspend fun setRecipeAdded(id: Long, added: Boolean, inRotation: Boolean) =
            call("added $added $inRotation") { change { it.copy(added = added, inRotation = inRotation) } }
        override suspend fun deleteRecipe(id: Long) = call("delete $id") {}
        override suspend fun rateRecipe(id: Long, rating: Int?) = call("rate $rating") { change { it.copy(rating = rating) } }
        override suspend fun setRecipeRotation(id: Long, inRotation: Boolean) = call("rotation $inRotation") { change { it.copy(inRotation = inRotation) } }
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

    @Test
    fun aRecipeLoadsAndIsKeptForThePageThatComesBack() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        assertEquals(Load.Loading, page.state.recipe)

        page.state.refresh()

        assertEquals("Pasta", page.state.shown().title)
        assertEquals(listOf("recipe 4"), server.asked)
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

        page.state.add()
        runCurrent()
        assertTrue(page.state.busy, "a line shows it is on its way")
        advanceUntilIdle()

        assertEquals(listOf("added true true"), server.asked)
        assertTrue(page.state.shown().added)
        assertTrue(page.state.shown().inRotation, "a recipe added from its page is in the rotation")
        assertEquals(listOf("“Pasta” added" to 0), page.voice.announced)
        assertFalse(page.state.busy)
    }

    @Test
    fun undoingTheAddingPutsTheRecipeBackInTheBank() = runTest {
        val server = FakeServer(detail(summary(added = false)))
        val page = page(server, voice = FakeVoice().apply { undoTapped = true })
        page.state.refresh()
        server.asked.clear()

        page.state.add()
        advanceUntilIdle()

        assertEquals(listOf("added true true", "added false true"), server.asked)
        assertFalse(page.state.shown().added)
    }

    @Test
    fun removingARecipeShowsTheAnswerAndOffersUndo() = runTest {
        val server = FakeServer(detail(summary(inRotation = false)))
        val page = page(server)
        page.state.refresh()
        server.asked.clear()

        page.state.putBack()
        advanceUntilIdle()

        assertFalse(page.state.shown().added)
        assertEquals(listOf("“Pasta” is back in the bank"), page.voice.offered)
        assertEquals(listOf("added false true"), server.asked, "no undo was tapped")
    }

    @Test
    fun undoingTheRemovalAddsTheRecipeAgainAsItWas() = runTest {
        val server = FakeServer(detail(summary(inRotation = false)))
        val page = page(server, voice = FakeVoice().apply { undoTapped = true })
        page.state.refresh()
        server.asked.clear()

        page.state.putBack()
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

        page.state.add()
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

        page.state.putBack()
        advanceUntilIdle()

        assertTrue(page.state.shown().added)
        assertEquals(listOf("Could not remove: It is in this week's plan."), page.voice.said)
        assertTrue(page.voice.offered.isEmpty())
    }

    @Test
    fun aSecondAddWhileTheFirstRunsSendsNothingMoreAndWhatIsTappedAfterItIsSentInTurn() = runTest {
        val server = FakeServer(detail(summary(added = false)))
        val page = page(server)
        page.state.refresh()
        server.asked.clear()

        page.state.add()
        runCurrent()
        page.state.add()
        page.state.putBack()
        page.state.rate(4)
        advanceUntilIdle()
        // The second adding finds the recipe mine already; the removal and the rating go after the first, one at a time.
        assertEquals(listOf("added true true", "added false true", "rate 4"), server.asked)
        assertEquals(1, server.mostAtOnce)
        assertEquals(listOf("“Pasta” added" to 0), page.voice.announced)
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
    fun theRotationIsSavedWhileALineShowsItIsOnItsWay() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()

        page.state.setInRotation(false)
        runCurrent()
        assertTrue(page.state.busy)
        advanceUntilIdle()
        assertFalse(page.state.shown().inRotation)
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
    fun theRatingIsSaved() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()

        page.state.rate(4)
        advanceUntilIdle()
        assertEquals(4, page.state.shown().rating)
        assertFalse(page.state.busy)
    }

    @Test
    fun aChangeStillWaitingItsTurnWhenThePageIsLeftIsSentAllTheSameAndNothingIsOfferedOnIt() = runTest {
        val server = FakeServer(detail(summary(added = false)))
        val memory = ScreenMemory()
        val screen = Job(coroutineContext[Job])
        val page = page(server, memory, scope = CoroutineScope(coroutineContext + screen))
        page.state.refresh()
        server.asked.clear()

        page.state.add()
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
        val rotation = CompletableDeferred<Unit>().also { server.holding["rotation false"] = it }
        first.state.setInRotation(false)
        runCurrent()
        left.cancel()

        // Opened again at once, and a rating given before the rotation is in.
        val again = page(server, memory, changes = changes)
        launch { again.state.refresh() }
        runCurrent()
        again.state.rate(3)
        advanceTimeBy(1_000)
        assertEquals(1, server.asked.count { it == "recipe 4" }, "the recipe is not asked for before the rotation is in")
        rotation.complete(Unit)
        advanceUntilIdle()

        assertFalse(again.state.shown().inRotation, "the rating's answer has the rotation made before it")
        assertEquals(3, again.state.shown().rating)
    }

    @Test
    fun aRatingThatCannotBeSavedSaysSo() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()
        server.failing["rate 4"] = IOException("Unable to resolve host")

        page.state.rate(4)
        advanceUntilIdle()

        assertEquals(listOf("Could not save the rating: the server could not be reached."), page.voice.said)
        assertNull(page.state.shown().rating, "the recipe stays as it was")
    }

    @Test
    fun aChangeTappedWhileAnotherRunsIsSentAfterItHasEndedInTheOrderTappedForEveryControl() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()
        server.asked.clear()

        page.state.rate(2)
        runCurrent()
        page.state.setInRotation(false)
        page.state.putBack()
        runCurrent()
        assertTrue(page.state.busy, "a line shows that changes are on their way")
        advanceUntilIdle()

        assertEquals(listOf("rate 2", "rotation false", "added false true"), server.asked)
        assertEquals(1, server.mostAtOnce, "one change at a time")
        with(page.state.shown()) {
            assertEquals(2, rating)
            assertFalse(added)
        }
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

        assertEquals(listOf("rate 2", "recipe 4", "rotation false"), server.asked, "the recipe asked for again after a lost answer")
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

        page.state.putBack()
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
    fun theUndoOnOfferIsKeptWithTheTimeItHasLeftAndOfferedAgainForThatTime() = runTest {
        val server = FakeServer(detail(summary(added = false)))
        val memory = ScreenMemory()
        val page = page(server, memory, voice = FakeVoice(shownFor = Long.MAX_VALUE))
        page.state.refresh()

        page.state.add()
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

        assertEquals(listOf("recipe 4", "added false true"), server.asked)
        assertFalse(page.shown().added, "the answer to the undo, not the older recipe")
    }

    @Test
    fun aNewUndoTakesThePlaceOfOneThatShows() = runTest {
        val server = FakeServer(detail())
        val voice = FakeVoice(shownFor = Long.MAX_VALUE)
        val page = page(server, voice = voice)
        page.state.refresh()

        page.state.putBack()
        advanceTimeBy(1_000)
        page.state.add()
        advanceTimeBy(1_000)
        runCurrent()

        assertEquals(1, voice.showing)
        assertEquals(UndoOffer.Added("Pasta", 0, 9_100), page.state.offered)
    }

    @Test
    fun aChangeMadeFromADialogOrMenuThatClosesAtOnceIsStillSentInItsTurn() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()
        server.asked.clear()

        page.state.rate(2)
        runCurrent()
        // The menu's choices, in a coroutine of their own that ends as the menu closes, while the rating is still on its way.
        val closing = launch {
            page.state.setInRotation(false)
            page.state.putBack()
        }
        runCurrent()
        closing.cancel()
        advanceUntilIdle()

        assertEquals(listOf("rate 2", "rotation false", "added false true"), server.asked)
        assertFalse(page.state.shown().added)
    }

    @Test
    fun aChangeWaitingBehindOneWhoseAnswerWasLostIsWorkedOutFromWhatTheServerHasThen() = runTest {
        val server = FakeServer(detail(summary(added = false)))
        val page = page(server)
        page.state.refresh()
        server.asked.clear()
        // The server adds it, but the app gives up waiting for the answer.
        server.lostAnswers += "added true true"

        page.state.add()
        runCurrent()
        page.state.add()
        advanceUntilIdle()

        // Asked again before the second is worked out: the recipe is mine on the server, so the second sends nothing.
        assertEquals(listOf("added true true", "recipe 4"), server.asked)
        assertTrue(page.state.shown().added)
        assertEquals(1, page.voice.said.size)
    }

    @Test
    fun aChangeTheServerMadeThoughItsAnswerDidNotComeInTimeIsNotSaidToHaveFailedAndThePageShowsWhatTheServerHas() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()
        server.asked.clear()
        // The server saves the rating, but answers after the app's 30 seconds (issue 437).
        server.tooLate += "rate 4"

        page.state.rate(4)
        advanceUntilIdle()

        assertEquals(listOf("rate 4", "recipe 4", "recipe 4"), server.asked)
        assertEquals(4, page.state.shown().rating, "the rating the server has")
        assertEquals(listOf("No answer from the server. This page shows what is saved now."), page.voice.said)
        assertFalse(page.state.loaded.refreshFailed)
        assertFalse(page.state.busy)
    }

    @Test
    fun aRatingTheServerMakesOnlyAfterReadingTheFirstAskingIsShownAllTheSame() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()
        server.asked.clear()
        // The server takes up the change and the asking at once after a freeze, and reads the recipe before it writes it.
        server.landsLate += "rate 3"

        page.state.rate(3)
        advanceUntilIdle()

        assertEquals(3, page.state.shown().rating, "the rating the server has")
        assertEquals(listOf("No answer from the server. This page shows what is saved now."), page.voice.said)
    }

    @Test
    fun everythingAChangeCanAlterOnThePageIsShownAsTheServerHasItAfterNoAnswer() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()
        server.tooLate += "rate 4"
        // What the server has by then, also of what the page did not change: the rotation.
        val now = server.held.summary.copy(inRotation = false)
        server.held = server.held.copy(summary = now)

        page.state.rate(4)
        advanceUntilIdle()

        assertEquals(now.copy(rating = 4), page.state.shown())
        assertEquals(listOf("No answer from the server. This page shows what is saved now."), page.voice.said)
    }

    @Test
    fun aChangeWithoutAnAnswerWhoseRecipeCannotBeAskedForAgainSaysSoAndKeepsWhatWasShown() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()
        server.asked.clear()
        server.tooLate += "rate 4"
        server.failing["recipe 4"] = IOException("Unable to resolve host")

        page.state.rate(4)
        advanceUntilIdle()

        assertEquals(listOf("rate 4", "recipe 4"), server.asked)
        assertNull(page.state.shown().rating, "what was shown stays")
        assertTrue(page.state.loaded.refreshFailed, "the line says it may be out of date")
        assertEquals(listOf("No answer from the server. The change may have been saved; this page could not be refreshed."), page.voice.said)
        assertFalse(page.state.busy)
    }

    @Test
    fun theUndoOnOfferIsSavedOnlyAsTheActivityIsMadeAgainNotAsThePageIsCoveredOrTheAppGoesBehind() = runTest {
        val server = FakeServer(detail(summary(added = false)))
        val page = page(server, voice = FakeVoice(shownFor = Long.MAX_VALUE))
        page.state.refresh()
        page.state.add()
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
        assertEquals(listOf("rate 5", "rate 3", "recipe 4"), server.asked.drop(1))
        queue.cancel()
    }

    @Test
    fun aChangeThatCouldNotConnectIsSaidAsNotReachedNotAsMaybeMade() = runTest {
        val server = FakeServer(detail())
        val page = page(server)
        page.state.refresh()
        server.failing["rate 4"] = ConnectTimeoutException("Connect timeout has expired", null)

        page.state.rate(4)
        advanceUntilIdle()

        assertEquals(listOf("Could not save the rating: the server could not be reached."), page.voice.said)
        assertNull(page.state.shown().rating)
    }
}
