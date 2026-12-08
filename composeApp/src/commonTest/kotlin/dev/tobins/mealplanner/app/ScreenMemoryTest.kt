package dev.tobins.mealplanner.app

import dev.tobins.mealplanner.app.recipes.recipe
import dev.tobins.mealplanner.app.ui.Load
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ScreenMemoryTest {
    @Test
    fun aValueIsGivenBackForItsKeyOnly() {
        val memory = ScreenMemory()
        memory.keep("plan:2026-11-16", listOf(1, 2))
        assertEquals(listOf(1, 2), memory.recall<List<Int>>("plan:2026-11-16"))
        assertNull(memory.recall<List<Int>>("plan:2026-11-23"))
    }

    @Test
    fun nothingIsGivenBackFromAMemoryMadeForAnotherLogin() {
        val first = ScreenMemory()
        first.keep("recipes", "of the first account")
        val next = ScreenMemory()
        assertNull(next.recall<String>("recipes"))
    }

    @Test
    fun theBankTheRecipesTabKeptIsWhereTheBankScreenStarts() {
        // The tab fetches the bank for its "Browse the bank" and keeps it under `bank`; the bank screen shows it at once.
        val memory = ScreenMemory()
        LoadState<List<String>>(memory, "bank").value = Load.Ready(listOf("Pancakes", "Soba salad"))
        assertEquals(Load.Ready(listOf("Pancakes", "Soba salad")), LoadState<List<String>>(memory, "bank").value)
        // My recipes are another entry: what the bank holds is not part of them.
        assertTrue(LoadState<List<String>>(memory, "recipes").value is Load.Loading)
    }

    @Test
    fun theOldestEntriesGoWhenThereAreTooMany() {
        val memory = ScreenMemory(capacity = 2)
        memory.keep("a", 1)
        memory.keep("b", 2)
        memory.keep("a", 1) // looked at again: now the newest
        memory.keep("c", 3)
        assertNull(memory.recall<Int>("b"))
        assertEquals(1, memory.recall<Int>("a"))
        assertEquals(3, memory.recall<Int>("c"))
    }

    @Test
    fun aScreenStartsFromWhatWasKeptAndKeepsWhatItLoadsNext() = runTest {
        val memory = ScreenMemory()
        assertTrue(LoadState<String>(memory, "recipes").value is Load.Loading)
        memory.keep("recipes", "old")
        val state = LoadState<String>(memory, "recipes")
        assertEquals(Load.Ready("old"), state.value)
        state.refresh { "new" }
        assertEquals(Load.Ready("new"), state.value)
        assertEquals("new", memory.recall<String>("recipes"))
    }

    @Test
    fun aFailedRefreshKeepsWhatIsShown() = runTest {
        val memory = ScreenMemory()
        memory.keep("recipes", "shown")
        val state = LoadState<String>(memory, "recipes")
        state.refresh { throw IOException("offline") }
        assertEquals(Load.Ready("shown"), state.value)
        assertEquals("shown", memory.recall<String>("recipes"))
        assertTrue(state.refreshFailed)
        state.refresh { "fresh" }
        assertEquals(false, state.refreshFailed)
    }

    @Test
    fun theFailureStaysWhileARetryIsUnderWayAndGoesOnlyWithASuccess() = runTest {
        val memory = ScreenMemory()
        memory.keep("recipes", "shown")
        val state = LoadState<String>(memory, "recipes")
        state.refresh { throw IOException("offline") }
        state.refresh {
            assertTrue(state.refreshFailed)
            assertTrue(state.refreshing)
            throw IOException("still offline")
        }
        assertTrue(state.refreshFailed)
        assertEquals(false, state.refreshing)
        state.refresh {
            assertTrue(state.refreshFailed)
            "fresh"
        }
        assertEquals(false, state.refreshFailed)
    }

    @Test
    fun aRecipeTheServerSaysIsGoneIsShownAsFailedAndForgotten() = runTest {
        val api = ApiClient(
            ServerSettings("http://localhost"),
            engine = MockEngine { respond("""{"error":"No such recipe"}""", HttpStatusCode.NotFound, headersOf(HttpHeaders.ContentType, "application/json")) },
        )
        val memory = ScreenMemory()
        memory.keep("recipe:4", "shown")
        val state = LoadState<Any>(memory, "recipe:4")
        state.refresh { api.recipe(4) }
        assertEquals(404, (state.value as Load.Failed).status)
        assertNull(memory.recall<Any>("recipe:4"))
    }

    @Test
    fun anAnswerAskedForBeforeAChangeWasShownDoesNotReplaceIt() = runTest {
        val state = LoadState<String>(ScreenMemory(), "recipe:4")
        state.refresh { "loaded" }
        val older = CompletableDeferred<String>()
        val loading = launch { state.refresh { older.await() } }
        runCurrent()

        // A change's answer is shown while the load is on its way; the load was read before the change and answers after it.
        state.value = Load.Ready("changed")
        older.complete("loaded before the change")
        loading.join()
        assertEquals(Load.Ready("changed"), state.value)
        assertFalse(state.refreshing)

        // Nor does a failure of such a load say that what is shown may be out of date.
        val lost = CompletableDeferred<Unit>()
        val failing = launch { state.refresh { lost.await(); throw IOException("offline") } }
        runCurrent()
        state.value = Load.Ready("changed again")
        lost.complete(Unit)
        failing.join()
        assertEquals(Load.Ready("changed again"), state.value)
        assertFalse(state.refreshFailed)

        // A load asked for after the change is shown.
        state.refresh { "loaded after the change" }
        assertEquals(Load.Ready("loaded after the change"), state.value)
    }

    @Test
    fun ofTwoLoadsTheOneAskedForLastIsShownThoughTheFirstAnswersLater() = runTest {
        val state = LoadState<String>(ScreenMemory(), "recipes")
        val first = CompletableDeferred<String>()
        val second = CompletableDeferred<String>()
        val loads = listOf(launch { state.refresh { first.await() } }, launch { state.refresh { second.await() } })
        runCurrent()

        second.complete("second")
        runCurrent()
        first.complete("first")
        loads.forEach { it.join() }
        assertEquals(Load.Ready("second"), state.value)
    }

    @Test
    fun aScreenWithNothingYetShowsTheFailure() = runTest {
        val state = LoadState<String>(ScreenMemory(), "recipes")
        state.refresh { throw IOException("offline") }
        assertTrue(state.value is Load.Failed)
    }

    @Test
    fun onAScreenWithNothingYetTheFirstLoadsAnswerIsShownWhenASecondStartedAfterItFails() = runTest {
        val state = LoadState<String>(ScreenMemory(), "recipes")
        val first = CompletableDeferred<String>()
        val second = CompletableDeferred<String>()
        val loads = listOf(launch { state.refresh { first.await() } }, launch { state.refresh { second.await() } })
        runCurrent()

        // The second fails first: no answer of the server, so the first one's answer is no older than what is shown.
        second.completeExceptionally(IOException("offline"))
        runCurrent()
        assertTrue(state.value is Load.Failed)
        first.complete("first")
        loads.forEach { it.join() }

        assertEquals(Load.Ready("first"), state.value)
    }

    @Test
    fun onAScreenWithNothingYetTheFirstLoadsAnswerIsShownWhenASecondStartedAfterItIsLeft() = runTest {
        val state = LoadState<String>(ScreenMemory(), "recipes")
        val first = CompletableDeferred<String>()
        val firstLoad = launch { state.refresh { first.await() } }
        val secondLoad = launch { state.refresh { CompletableDeferred<String>().await() } }
        runCurrent()

        // The second load's screen goes (another key, a recomposition) before it is answered.
        secondLoad.cancel()
        first.complete("first")
        firstLoad.join()

        assertEquals(Load.Ready("first"), state.value)
    }

    @Test
    fun aRefreshThatSucceedsEndsTheFailedLineThoughAChangesAnswerShownMeanwhileIsNewer() = runTest {
        val state = LoadState<String>(ScreenMemory(), "recipe:4")
        state.refresh { "loaded" }
        state.refresh { throw IOException("offline") }
        assertTrue(state.refreshFailed)
        val older = CompletableDeferred<String>()
        val loading = launch { state.refresh { older.await() } }
        runCurrent()

        // A change's answer is shown while the refresh is on its way; the refresh then answers, from before the change.
        state.value = Load.Ready("changed")
        older.complete("loaded before the change")
        loading.join()

        assertEquals(Load.Ready("changed"), state.value, "the older answer is not shown")
        assertFalse(state.refreshFailed, "the server answered: the line that it could not be reached goes")
    }

    @Test
    fun aRefreshSaysWhetherTheServerAnswered() = runTest {
        val state = LoadState<String>(ScreenMemory(), "recipe:4")
        assertTrue(state.refresh { "loaded" })
        assertFalse(state.refresh { throw IOException("offline") })
        assertEquals(Load.Ready("loaded"), state.value)
    }
}
