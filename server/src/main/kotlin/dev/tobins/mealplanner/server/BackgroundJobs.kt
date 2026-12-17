package dev.tobins.mealplanner.server

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.slf4j.LoggerFactory
import java.time.Instant
import kotlin.time.Duration

private val log = LoggerFactory.getLogger("dev.tobins.mealplanner.server.BackgroundJobs")

/**
 * Runs [block], and logs a failure as a warning instead of passing it on: the jobs of the server run
 * unattended, and one that throws out of its coroutine would end the schedule it is in (issue 285), or the server's
 * whole scope when it was started on its own. A cancellation is passed on, so that stopping the server still stops the job.
 */
suspend fun logged(what: String, block: suspend () -> Unit) {
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.warn("$what failed: ${e.message}")
    }
}

/**
 * Runs [round] now and then again every [every], until cancelled. A round that fails is logged ([logged])
 * and the next one runs at its time as if it had not.
 */
suspend fun repeatEvery(every: Duration, what: String, round: suspend () -> Unit) {
    while (true) {
        logged(what, round)
        delay(every)
    }
}

/**
 * Runs [round] each time [night] has waited (until the hour of the next night, [untilHour]; a test says when), until
 * cancelled. A round that fails is logged ([logged]) and the next night's runs as if it had not.
 */
suspend fun repeatNightly(night: suspend () -> Unit, what: String, round: suspend () -> Unit) {
    while (true) {
        night()
        logged(what, round)
    }
}

/** Waits until the next [hour]:00 in the server's zone ([nextAt]). */
suspend fun untilHour(hour: Int) {
    val now = Instant.now()
    delay(java.time.Duration.between(now, nextAt(hour, now)).toMillis())
}

/**
 * The first [hour]:00 in the server's zone ([SERVER_ZONE]) after [after]. On the night the clocks go forward an hour
 * that does not exist is the one after it; on the night they go back, the first of the two.
 */
fun nextAt(hour: Int, after: Instant): Instant {
    val day = after.atZone(SERVER_ZONE).toLocalDate()
    return generateSequence(day) { it.plusDays(1) }.map { it.atTime(hour, 0).atZone(SERVER_ZONE).toInstant() }.first { it.isAfter(after) }
}
