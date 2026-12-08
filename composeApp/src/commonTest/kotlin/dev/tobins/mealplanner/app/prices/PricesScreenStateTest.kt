package dev.tobins.mealplanner.app.prices

import dev.tobins.mealplanner.api.IngredientPrice
import dev.tobins.mealplanner.api.PricesState
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.failureSentence
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the regular prices screen loads, sends and shows while that runs or fails, without drawing it. */
@OptIn(ExperimentalCoroutinesApi::class)
class PricesScreenStateTest {
    private val rice = IngredientPrice(1, "Rice", Store.AH, "Basmati rice", packSize = "1 kg", packPrice = 2.49, eurosPerKg = 2.49)

    private fun prices(vararg lines: IngredientPrice, refreshing: Boolean = false) =
        PricesState(lines.toList(), unpriced = emptyList(), fetchedAt = "2026-11-24T08:00:00Z", refreshing = refreshing)

    /** A server that answers after 100 ms with the next of [answers] (the last one again when they run out), and remembers each call. */
    private class FakeServer(vararg answers: PricesState, val started: PricesState) : PricesServer {
        private val queue = answers.toMutableList()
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

        override suspend fun prices() = call("prices") { if (queue.size > 1) queue.removeAt(0) else queue.first() }
        override suspend fun refreshPrices() = call("refresh") { started }
    }

    private class Screen(val state: PricesScreenState, val said: MutableList<String>)

    /** A screen whose [say] shows each sentence for 4 seconds, as a snackbar does. */
    private fun TestScope.screen(server: FakeServer): Screen {
        val said = mutableListOf<String>()
        return Screen(PricesScreenState(server, this) { said += it; delay(4000) }, said)
    }

    private val Screen.shown get() = (state.prices as Load.Ready).value

    @Test
    fun thePricesLoadBehindTheSpinner() = runTest {
        val server = FakeServer(prices(rice), started = prices(rice, refreshing = true))
        val screen = screen(server)
        assertEquals(Load.Loading, screen.state.prices)

        screen.state.follow()

        assertEquals(prices(rice), screen.shown)
        assertFalse(screen.state.refreshing)
        assertEquals(listOf("prices"), server.asked)
    }

    @Test
    fun pricesThatCannotBeLoadedAreShownAsFailedAndLoadAgainOnRetry() = runTest {
        val server = FakeServer(prices(rice), started = prices(rice)).apply { failing["prices"] = AppError("Not now") }
        val screen = screen(server)

        screen.state.follow()
        assertEquals(Load.Failed("Not now"), screen.state.prices)

        server.failing.clear()
        screen.state.reload()
        screen.state.follow()

        assertEquals(1, screen.state.reloads)
        assertEquals(prices(rice), screen.shown)
    }

    @Test
    fun aLookupThatRunsIsFollowedEveryFiveSecondsUntilTheServerSaysItIsDone() = runTest {
        val server = FakeServer(prices(refreshing = true), prices(rice, refreshing = true), prices(rice), started = prices(refreshing = true))
        val screen = screen(server)

        val following = launch { screen.state.follow() }
        advanceTimeBy(150)
        assertTrue(screen.state.refreshing)
        assertEquals(1, server.asked.size)
        advanceTimeBy(5_000)
        assertEquals(2, server.asked.size, "asked again after 5 seconds")
        advanceTimeBy(100)
        assertEquals(prices(rice, refreshing = true), screen.shown)
        advanceUntilIdle()

        assertTrue(following.isCompleted)
        assertFalse(screen.state.refreshing)
        assertEquals(prices(rice), screen.shown)
        assertEquals(listOf("prices", "prices", "prices"), server.asked)
    }

    @Test
    fun aFailedCheckOnTheWayKeepsWhatWasShownAndTheNextOneTriesAgain() = runTest {
        val server = FakeServer(prices(refreshing = true), prices(rice), started = prices(refreshing = true))
        val screen = screen(server)

        val following = launch { screen.state.follow() }
        advanceTimeBy(150)
        server.failing["prices"] = AppError("Not now")
        advanceTimeBy(5_100)
        assertEquals(2, server.asked.size)
        assertEquals(prices(refreshing = true), screen.shown, "the failed check changed nothing")
        server.failing.clear()
        advanceUntilIdle()

        assertTrue(following.isCompleted)
        assertEquals(prices(rice), screen.shown)
        assertTrue(screen.said.isEmpty())
    }

    @Test
    fun startingALookupShowsWhatTheServerAnswersAndLoadsFromTheStartToFollowIt() = runTest {
        val server = FakeServer(prices(rice), started = prices(rice, refreshing = true))
        val screen = screen(server)
        screen.state.follow()

        screen.state.startLookup()
        advanceUntilIdle()

        assertEquals(prices(rice, refreshing = true), screen.shown)
        assertTrue(screen.state.refreshing)
        assertEquals(1, screen.state.reloads)
        assertEquals(listOf("prices", "refresh"), server.asked)
    }

    @Test
    fun aLookupThatCouldNotStartSaysSoAndKeepsThePricesShown() = runTest {
        val server = FakeServer(prices(rice), started = prices(rice)).apply { failing["refresh"] = AppError("Busy") }
        val screen = screen(server)
        screen.state.follow()

        screen.state.startLookup()
        advanceUntilIdle()

        assertEquals(listOf(failureSentence(Load.Failed("Busy"), PricesMsg.PRICES_START_FAILED)), screen.said)
        assertEquals(prices(rice), screen.shown)
        assertEquals(0, screen.state.reloads)
    }

    @Test
    fun aLookupStartedWithoutAnAnswerInTimeShowsThePricesTheServerHasAndFollowsThem() = runTest {
        val server = FakeServer(prices(rice), prices(rice, refreshing = true), started = prices(rice, refreshing = true))
        val screen = screen(server)
        screen.state.follow()
        // The server starts the lookup, but answers after the app's 30 seconds (issue 437).
        server.tooLate += "refresh"

        screen.state.startLookup()
        advanceTimeBy(1000)

        assertEquals(listOf("prices", "refresh", "prices", "prices"), server.asked)
        assertTrue(screen.state.refreshing, "the lookup the server runs is shown")
        assertEquals(1, screen.state.reloads, "and followed")
        assertEquals(listOf("No answer from the server. This page shows what is saved now."), screen.said)
    }
}
