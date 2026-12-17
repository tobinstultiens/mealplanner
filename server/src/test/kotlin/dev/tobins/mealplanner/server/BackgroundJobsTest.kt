package dev.tobins.mealplanner.server

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeout
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.milliseconds

/** The loops of the server's background jobs (issue 285): one failed round never ends the schedule; the night's hour (issue 690). */
class BackgroundJobsTest {
    @Test
    fun aRoundThatFailsIsFollowedByTheNextOne() = runBlocking {
        val third = CompletableDeferred<Unit>()
        var rounds = 0
        val job = launch {
            repeatEvery(10.milliseconds, "Test round") {
                rounds++
                if (rounds == 1) error("the first round fails")
                if (rounds == 2) throw IllegalStateException("so does the second")
                third.complete(Unit)
            }
        }
        withTimeout(30_000) { third.await() }
        job.cancel()
        assertEquals(3, rounds)
    }

    @Test
    fun aCancellationStillStopsTheLoop() = runBlocking {
        val job = launch { repeatEvery(10.milliseconds, "Test round") { } }
        job.cancel()
        job.join()
        assertEquals(true, job.isCancelled)
        assertFailsWith<CancellationException> { logged("Test") { throw CancellationException("stop") } }
        Unit
    }

    @Test
    fun aNightlyJobRunsOnceEachNightAndOneThatFailsIsFollowedByTheNextNights() = runBlocking {
        val nights = Channel<Unit>()
        val rounds = Channel<Int>(Channel.UNLIMITED)
        var round = 0
        val job = launch {
            repeatNightly({ nights.receive() }, "Test night") {
                rounds.send(++round)
                if (round == 1) error("the first night fails")
            }
        }
        repeat(3) { nights.send(Unit) }
        val ran = withTimeout(30_000) { List(3) { rounds.receive() } }
        job.cancel()
        assertEquals(listOf(1, 2, 3), ran)
    }

    @Test
    fun theNextNightIsTheNextTimeItsHourComesInAmsterdam() {
        // 03:59 and 04:00 in winter (UTC+1): today's 04:00, then tomorrow's.
        assertEquals(Instant.parse("2026-12-18T03:00:00Z"), nextAt(4, Instant.parse("2026-12-18T02:59:00Z")))
        assertEquals(Instant.parse("2026-12-19T03:00:00Z"), nextAt(4, Instant.parse("2026-12-18T03:00:00Z")))
        // In summer (UTC+2).
        assertEquals(Instant.parse("2027-07-01T02:00:00Z"), nextAt(4, Instant.parse("2027-06-30T12:00:00Z")))
        // The clocks go forward at 02:00 on 28 March 2027: there is no 02:30, so 02:00 is 03:00 summer time.
        assertEquals(Instant.parse("2027-03-28T01:00:00Z"), nextAt(2, Instant.parse("2027-03-27T23:00:00Z")))
        // They go back at 03:00 on 31 October 2027: 02:00 comes twice, and the first is taken.
        assertEquals(Instant.parse("2027-10-31T00:00:00Z"), nextAt(2, Instant.parse("2027-10-30T22:00:00Z")))
    }

    @Test
    fun aFailedJobDoesNotKeepTheOneAfterItFromRunning() = runBlocking {
        var second = false
        logged("First") { error("down") }
        logged("Second") { second = true }
        assertEquals(true, second)
    }
}
