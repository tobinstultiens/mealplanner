package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.api.WeightEntry
import dev.tobins.mealplanner.api.WeightLog
import dev.tobins.mealplanner.server.accounts.Profiles
import dev.tobins.mealplanner.tracking.TargetAdvice
import dev.tobins.mealplanner.tracking.Weighing
import dev.tobins.mealplanner.tracking.WeightTrend
import java.time.LocalDate

/**
 * What was weighed: the weighings with their trend, the target they and the diary of the same days suggest
 * ([TargetAdvice]), and the profile's weight, which follows the newest weighing.
 */
class Weights(private val store: TrackingStore, private val profiles: Profiles, private val today: () -> LocalDate) {
    /** The log as it stands on the app's own day [appDay], which the diary's days go by too; on the server's today when the app names none. */
    fun weights(appDay: LocalDate? = null): WeightLog {
        val entries = WeightTrend.withTrend(
            store.weighings().map { WeightEntry(it.date, it.kg) },
            dayOf = { LocalDate.parse(it).toEpochDay() },
        )
        val day = appDay ?: today()
        val weighings = entries.map { Weighing(LocalDate.parse(it.date).toEpochDay(), it.kg) }
        val loss = TargetAdvice.lossPerWeek(weighings, day.toEpochDay())
        val profile = profiles.profile()
        val advice = profile?.let { TargetAdvice.of(it, eatenBefore(day), weighings, day.toEpochDay(), profiles.targetSetOn()?.toEpochDay()) }
        // An app up to v0.1.24 says "on your goal, keep the target" to a rate without a suggestion: it gets one only when that is so.
        // A target under the lowest advised one is never one to keep.
        val onGoal = loss != null && advice?.basis?.usedKcal != null && !advice.basis.unsure && advice.toMinimum == null &&
            TargetAdvice.isOnGoal(profile, loss)
        return WeightLog(
            entries = entries,
            actualKgPerWeek = loss.takeIf { advice?.suggestion != null || onGoal },
            suggestion = advice?.suggestion,
            lossKgPerWeek = loss,
            basis = advice?.basis,
            profileMissing = profile == null,
            toMinimum = advice?.toMinimum,
        )
    }

    /** The kcal of each day with entries in the diary among the days the advice looks at, up to the day before [day]. */
    private fun eatenBefore(day: LocalDate): Map<Long, Double> =
        store.kcalByDay(day.minusDays(TargetAdvice.LONGEST_PERIOD_DAYS.toLong()).toString(), day.minusDays(1).toString())
            .mapKeys { (date, _) -> LocalDate.parse(date).toEpochDay() }

    /**
     * Records a weighing (a second one for the same day replaces the first). The newest weighing is
     * the profile's weight, which the targets follow: a weighing for an earlier day leaves the profile alone.
     */
    fun setWeight(date: String, kg: Double, appDay: LocalDate? = null): WeightLog {
        val day = parseDate(date)
        require(kg in 30.0..300.0) { "kg must be between 30 and 300" }
        store.writing {
            store.upsertWeight(day.toString(), kg)
            if (isNewest(day)) followNewestWeighing()
        }
        return weights(appDay)
    }

    /**
     * Removes a weighing. Removing the newest one takes its effect back: the profile's weight becomes
     * that of the newest weighing left. Removing an older one changes nothing. When it was the only
     * one the profile keeps its weight: what it was before the first weighing is not stored.
     */
    fun deleteWeight(date: String, appDay: LocalDate? = null): WeightLog {
        val day = parseDate(date)
        store.writing {
            val wasNewest = isNewest(day)
            store.deleteWeight(day.toString())
            if (wasNewest) followNewestWeighing()
        }
        return weights(appDay)
    }

    /** The day of the newest weighing; null when there is none. */
    fun lastWeighed(): LocalDate? = store.weighings().lastOrNull()?.let { LocalDate.parse(it.date) }

    /** Whether there is a weighing on [day]. */
    fun weighedOn(day: LocalDate): Boolean = store.weighings().any { it.date == day.toString() }

    /** Whether there is a weighing on [day] and none after it. */
    private fun isNewest(day: LocalDate): Boolean =
        store.weighings().lastOrNull()?.date == day.toString()

    /** Makes the newest weighing the profile's weight, when there is one and a profile. */
    private fun followNewestWeighing() {
        val newest = store.weighings().lastOrNull() ?: return
        profiles.followWeight(newest.kg)
    }
}
