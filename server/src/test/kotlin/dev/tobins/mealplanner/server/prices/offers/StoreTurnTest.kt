package dev.tobins.mealplanner.server.prices.offers

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * One store's turn (issue 687), on the test's clock: every call takes [CALL] of it and the pause is [PAUSE], so each
 * time below is exact. Nothing sleeps and nothing reaches a store.
 */
class StoreTurnTest {
    /** A call as the store saw it: who made it, and when it started and ended, in the test's milliseconds. */
    private data class Call(val who: String, val start: Long, val end: Long)

    private val calls = mutableListOf<Call>()

    private fun TestScope.turn() = StoreTurn(Duration.ofMillis(PAUSE), testScheduler.timeSource)

    /** One call to the store in [turn], taking [takes]; it fails at its end when [fails]. */
    private suspend fun TestScope.ask(turn: StoreTurn, who: String, takes: Long = CALL, fails: Boolean = false) = turn.call {
        val start = currentTime
        delay(takes)
        calls += Call(who, start, currentTime)
        check(!fails) { "The store does not answer" }
    }

    /** The weekly lookup as the turn sees it: [count] calls in a row, each as soon as the one before answered. */
    private fun TestScope.run(turn: StoreTurn, count: Int, from: Long = 0) = launch(StoreTurn.Background) {
        delay(from)
        repeat(count) { ask(turn, "run $it") }
    }

    /** One call of a background run, asked at [at]. */
    private fun TestScope.background(turn: StoreTurn, who: String, at: Long) = launch(StoreTurn.Background) {
        delay(at)
        ask(turn, who)
    }

    /** A person asking at [at], [count] calls in a row (a comparison's products one after the other). */
    private fun TestScope.person(turn: StoreTurn, who: String, at: Long, count: Int = 1) = launch {
        delay(at)
        repeat(count) { ask(turn, if (count == 1) who else "$who $it") }
    }

    private fun startOf(who: String) = calls.single { it.who == who }.start

    @Test
    fun callsOfPeopleAndOfTheRunNeverOverlapAndEachStartsThePauseAfterTheOneBeforeEnded() = runTest {
        val turn = turn()
        run(turn, 20)
        person(turn, "comparison", at = 300, count = 5)
        person(turn, "other comparison", at = 1_234, count = 3)
        person(turn, "label", at = 4_100)
        advanceUntilIdle()

        assertEquals(29, calls.size)
        assertEquals(0, calls.first().start, "the first call goes at once")
        for ((before, after) in calls.zipWithNext()) {
            assertEquals(before.end + PAUSE, after.start, "${after.who} after ${before.who}: one at a time, the pause between")
        }
    }

    @Test
    fun aPersonAskingDuringTheRunsCallGoesRightAfterItNotAfterTheRun() = runTest {
        val turn = turn()
        run(turn, 20)
        // The run's fourth call is in flight from 2100 to 2300.
        person(turn, "label", at = 2_200)
        advanceUntilIdle()

        assertEquals(2_300 + PAUSE, startOf("label"))
        assertEquals(listOf("run 3", "label", "run 4"), calls.map { it.who }.subList(3, 6))
    }

    @Test
    fun aPersonAskingDuringThePauseAfterTheRunsCallGoesNext() = runTest {
        val turn = turn()
        run(turn, 20)
        // The run's fourth call ended at 2300; its pause ends at 2800.
        person(turn, "label", at = 2_550)
        advanceUntilIdle()

        assertEquals(2_800, startOf("label"))
        assertEquals(listOf("run 3", "label", "run 4"), calls.map { it.who }.subList(3, 6))
    }

    @Test
    fun aComparisonsCallsFollowEachOtherWhileTheRunWaits() = runTest {
        val turn = turn()
        run(turn, 20)
        person(turn, "comparison", at = 100, count = StoreTurn.MAX_AHEAD)
        advanceUntilIdle()

        val order = calls.map { it.who }
        assertEquals(listOf("run 0") + List(StoreTurn.MAX_AHEAD) { "comparison $it" } + "run 1", order.take(StoreTurn.MAX_AHEAD + 2))
    }

    @Test
    fun callsOfTheSameKindGoInTheOrderTheyCameIn() = runTest {
        val turn = turn()
        person(turn, "first", at = 0)
        // While the first is in flight, the run's and people's calls come mixed.
        val asking = listOf("run a", "person a", "run b", "person b", "person c", "run c")
        asking.forEachIndexed { i, who ->
            if (who.startsWith("run")) background(turn, who, at = 10L + i) else person(turn, who, at = 10L + i)
        }
        advanceUntilIdle()

        assertEquals(listOf("first", "person a", "person b", "person c", "run a", "run b", "run c"), calls.map { it.who })
    }

    @Test
    fun theRunGetsACallAfterAtMostMaxAheadOfPeoplesCallsHoweverManyKeepAsking() = runTest {
        val turn = turn()
        person(turn, "first", at = 0)
        run(turn, 3, from = 10)
        // Three people who keep asking, each a new call as soon as the one before answered.
        for (who in listOf("a", "b", "c")) person(turn, who, at = 20, count = 30)
        advanceUntilIdle()

        val order = calls.map { it.who }
        val runCalls = order.indices.filter { order[it].startsWith("run") }
        assertEquals(3, runCalls.size)
        assertEquals(1 + StoreTurn.MAX_AHEAD, runCalls.first(), "after the first and MAX_AHEAD people's calls")
        for ((before, after) in runCalls.zipWithNext()) {
            assertEquals(StoreTurn.MAX_AHEAD, after - before - 1, "people's calls between two of the run's")
        }
        assertEquals(1 + 3 + 90, calls.size, "everyone's calls are made")
    }

    @Test
    fun aWaitingCallThatIsCancelledLeavesTheLineAndHoldsUpNobody() = runTest {
        val turn = turn()
        person(turn, "first", at = 0)
        val left = person(turn, "left", at = 100)
        person(turn, "second", at = 200)
        background(turn, "run", at = 300)
        delay(600)
        left.cancel()
        advanceUntilIdle()

        assertEquals(listOf("first", "second", "run"), calls.map { it.who })
        assertEquals(CALL + PAUSE, startOf("second"))
    }

    @Test
    fun aCallCancelledWhileItWaitsOutThePauseHandsTheTurnOnWhenThePauseEnds() = runTest {
        val turn = turn()
        person(turn, "first", at = 0)
        val left = person(turn, "left", at = 10)
        person(turn, "second", at = 20)
        // "left" is next and waits out the pause from 200 to 700.
        delay(400)
        left.cancel()
        advanceUntilIdle()

        assertEquals(listOf("first", "second"), calls.map { it.who })
        assertEquals(CALL + PAUSE, startOf("second"))
    }

    @Test
    fun aCallThatFailsEndsItsTurnAndThePauseFollowsIt() = runTest {
        val turn = turn()
        val failed = async { runCatching { ask(turn, "failing", fails = true) } }
        person(turn, "next", at = 10)
        advanceUntilIdle()

        assertFailsWith<IllegalStateException> { failed.await().getOrThrow() }
        assertEquals(CALL + PAUSE, startOf("next"))
    }

    @Test
    fun aCallCancelledWhileItRunsEndsItsTurnAndThePauseFollowsIt() = runTest {
        val turn = turn()
        val left = person(turn, "left", at = 0)
        person(turn, "next", at = 10)
        delay(100)
        left.cancel()
        advanceUntilIdle()

        assertEquals(listOf("next"), calls.map { it.who }, "the call cut off is not counted as answered")
        assertEquals(100 + PAUSE, startOf("next"))
    }

    @Test
    fun aCallAfterAQuietSpellGoesAtOnce() = runTest {
        val turn = turn()
        person(turn, "first", at = 0)
        person(turn, "later", at = 5_000)
        advanceUntilIdle()

        assertEquals(5_000, startOf("later"))
        assertTrue(calls.all { it.end - it.start == CALL })
    }

    private companion object {
        const val CALL = 200L
        const val PAUSE = 500L
    }
}
