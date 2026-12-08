package dev.tobins.mealplanner.app.prices

import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.OffersState
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.app.ScreenMemory
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.failureSentence
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the offers screen loads, sends and shows while that runs or fails, without drawing it. */
@OptIn(ExperimentalCoroutinesApi::class)
class OffersScreenStateTest {
    private fun offer(title: String) = Offer(Store.AH, title, deal = "25% korting", validFrom = "2026-11-23", validUntil = "2026-11-29")

    private val stale = OffersState(listOf(offer("Rice")), emptyList())
    private val fresh = OffersState(listOf(offer("Rice"), offer("Oats")), emptyList())

    /** A server that answers after 100 ms with [shown], or with [fetched] once the stores were asked, and remembers each call. */
    private class FakeServer(var shown: OffersState, val fetched: OffersState) : OffersServer {
        val asked = mutableListOf<String>()
        val failing = mutableMapOf<String, Exception>()

        /** The calls, by name, that are made but answered after the client's limit, which fails them as it does on every platform. */
        val tooLate = mutableSetOf<String>()

        private suspend fun <T> call(name: String, answer: () -> T): T {
            asked += name
            delay(100)
            failing[name]?.let { throw it }
            return answer().also { if (name in tooLate) throw HttpRequestTimeoutException("http://server/$name", 240_000) }
        }

        override suspend fun offers(date: String) = call("offers $date") { shown }
        override suspend fun refreshOffers() = call("refresh") { fetched.also { shown = it } }
    }

    private class Screen(val state: OffersScreenState, val said: MutableList<String>, val memory: ScreenMemory)

    /** A screen whose [say] shows each sentence for 4 seconds, as a snackbar does. */
    private fun TestScope.screen(server: FakeServer, memory: ScreenMemory = ScreenMemory()): Screen {
        val said = mutableListOf<String>()
        return Screen(OffersScreenState(server, this, memory) { said += it; delay(4000) }, said, memory)
    }

    private val Screen.shown get() = (state.offers as Load.Ready).value

    @Test
    fun theOffersOfTodayLoadAndAreKeptForTheScreenThatComesBack() = runTest {
        val server = FakeServer(stale, fresh)
        val screen = screen(server)
        assertEquals(Load.Loading, screen.state.offers)

        screen.state.refresh("2026-11-24")

        assertEquals(stale, screen.shown)
        assertEquals(listOf("offers 2026-11-24"), server.asked)
        // A screen that comes back starts from what was shown, and asks again behind it.
        assertEquals(stale, (screen(FakeServer(fresh, fresh), screen.memory).state.offers as Load.Ready).value)
    }

    @Test
    fun offersThatCannotBeLoadedAtAllAreShownAsFailedAndLoadAgainOnRetry() = runTest {
        val server = FakeServer(stale, fresh).apply { failing["offers 2026-11-24"] = AppError("Not now") }
        val screen = screen(server)

        screen.state.refresh("2026-11-24")
        assertEquals(Load.Failed("Not now"), screen.state.offers)
        assertEquals(0, screen.state.reloads)

        server.failing.clear()
        screen.state.reload()
        screen.state.refresh("2026-11-24")

        assertEquals(1, screen.state.reloads)
        assertEquals(stale, screen.shown)
    }

    @Test
    fun aFailedRefreshKeepsTheOffersShownAndSaysSoBesideThem() = runTest {
        val server = FakeServer(stale, fresh)
        val screen = screen(server)
        screen.state.refresh("2026-11-24")
        server.failing["offers 2026-11-24"] = IOException("Unable to resolve host")

        screen.state.refresh("2026-11-24")

        assertEquals(stale, screen.shown)
        assertTrue(screen.state.loaded.refreshFailed)
        assertTrue(screen.said.isEmpty(), "the line at the bottom says it, not a snackbar")
    }

    @Test
    fun fetchingFromTheStoresWaitsForTheAnswerThenLoadsTheOffersAgain() = runTest {
        val server = FakeServer(stale, fresh)
        val screen = screen(server)
        screen.state.refresh("2026-11-24")

        screen.state.fetchFromStores()
        assertTrue(screen.state.refreshing)
        advanceTimeBy(50)
        assertTrue(screen.state.refreshing, "the stores have not answered yet")
        assertEquals(0, screen.state.reloads)
        advanceUntilIdle()

        assertFalse(screen.state.refreshing)
        assertEquals(1, screen.state.reloads, "the screen loads the offers again, which shows the new ones")
        screen.state.refresh("2026-11-24")
        assertEquals(fresh, screen.shown)
        assertEquals(listOf("offers 2026-11-24", "refresh", "offers 2026-11-24"), server.asked)
        assertTrue(screen.said.isEmpty())
    }

    @Test
    fun aFailedFetchSaysSoKeepsTheOffersShownAndLoadsAgainWhenTheSentenceIsGone() = runTest {
        val server = FakeServer(stale, fresh).apply { failing["refresh"] = AppError("The store did not answer") }
        val screen = screen(server)
        screen.state.refresh("2026-11-24")

        screen.state.fetchFromStores()
        advanceTimeBy(1000)

        assertEquals(listOf(failureSentence(Load.Failed("The store did not answer"), PricesMsg.REFRESH_FAILED)), screen.said)
        assertTrue(screen.state.refreshing, "the button waits while the sentence shows")
        assertEquals(stale, screen.shown)
        advanceUntilIdle()
        assertFalse(screen.state.refreshing)
        assertEquals(1, screen.state.reloads)
    }

    @Test
    fun aFetchFromTheStoresWithoutAnAnswerInItsFourMinutesShowsTheOffersTheServerHasAndSaysSo() = runTest {
        val server = FakeServer(stale, fresh)
        val screen = screen(server)
        screen.state.refresh("2026-11-24")
        // The server fetches the offers, but answers after the app's four minutes (issue 437).
        server.tooLate += "refresh"

        screen.state.fetchFromStores()
        advanceTimeBy(1000)

        assertEquals(listOf("offers 2026-11-24", "refresh", "offers 2026-11-24", "offers 2026-11-24"), server.asked)
        assertEquals(fresh, screen.shown, "the offers as the server has them, before it is said")
        assertEquals(listOf("No answer from the server. This page shows what is saved now."), screen.said)
    }
}
