package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.app.HealthWeighing
import dev.tobins.mealplanner.app.HealthWeightStatus
import dev.tobins.mealplanner.app.HealthWeightSettings
import dev.tobins.mealplanner.app.healthWeightDaysDone
import dev.tobins.mealplanner.app.saveHealthWeightDaysDone
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/** How far back the import reaches: Health Connect gives an app that much older data without a permission of its own. */
internal const val HEALTH_WEIGHT_DAYS = 30

/**
 * Brings the weighings Health Connect holds into the weight log (issue 506), the way the owner decided: a day that has a
 * weighing in the app is never changed ("typed wins"), of several weighings on a day the first counts, the first time reaches
 * back [HEALTH_WEIGHT_DAYS] days, and the days are the device's own.
 *
 * Every run reads those days again, not only what is new since the last run: a scale's app may hand a morning weighing to
 * Health Connect hours or days later, and it still comes in. What stops the same day from coming in twice, or back after the
 * person removed it, is the list of days dealt with ([healthWeightDaysDone]): a day is on it once its weighing was brought in or
 * left alone, whatever happens to the day in the app afterwards. A day Health Connect has no weighing for is not on it.
 *
 * Nothing is read or sent unless the switch is on and Health Connect allows reading weight ([HealthWeightStatus.On]).
 */
@OptIn(ExperimentalTime::class)
internal class HealthWeightImport(
    private val settings: HealthWeightSettings,
    private val server: WeightsServer,
    private val clock: Clock = Clock.System,
    private val zone: () -> TimeZone = { TimeZone.currentSystemDefault() },
) {
    /**
     * Runs once and answers how many days it added to the log; 0 when it was not to run, found nothing new or failed: a
     * failure (Health Connect or the server not answering) is not said, and what was not brought in is tried at the next run.
     */
    suspend fun run(): Int {
        if (settings.status(settings.source.access.value) != HealthWeightStatus.On) return 0
        return try {
            bringIn()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            0
        }
    }

    private suspend fun bringIn(): Int {
        val here = zone()
        val now = clock.now()
        val today = now.toLocalDateTime(here).date
        val first = today.minus(HEALTH_WEIGHT_DAYS, DateTimeUnit.DAY)
        val storage = settings.storage
        // Days before the window are never read again: they leave the list so that it does not grow for ever.
        var done = storage.healthWeightDaysDone().filter { it >= first.toString() }.toSet()
        val firstOfDay = settings.source.weighingsSince(first.atStartOfDayIn(here))
            .filter { it.kg in PLAUSIBLE_KG && it.at <= now }
            .sortedBy { it.at }
            .groupBy { it.at.toLocalDateTime(here).date.toString() }
            .mapValues { it.value.first() }
            .toList().sortedBy { it.first }
        val new = firstOfDay.filter { it.first !in done }
        var added = 0
        if (new.isNotEmpty()) {
            val held = server.weights().entries.map { it.date }.toSet()
            try {
                for ((day, weighing) in new) {
                    if (day !in held) {
                        server.setWeight(day, weighing.rounded())
                        added++
                    }
                    done = done + day
                    // Kept day by day: a failure half-way leaves the days brought in done and the rest for the next run.
                    storage.saveHealthWeightDaysDone(done)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The server did not answer: what was added counts, the rest is tried again.
            }
        }
        storage.saveHealthWeightDaysDone(done)
        return added
    }

    /** The scale's reading to one decimal, as a scale shows it and the Progress screen shows a weight. */
    private fun HealthWeighing.rounded(): Double = (kg * 10).roundToInt() / 10.0

    private companion object {
        /** What the server takes as a weighing, as the Progress screen does when a weight is typed: nothing outside it is one. */
        val PLAUSIBLE_KG = 30.0..300.0
    }
}
