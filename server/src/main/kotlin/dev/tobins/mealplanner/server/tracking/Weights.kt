package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.api.WeightEntry
import dev.tobins.mealplanner.api.WeightLog
import dev.tobins.mealplanner.server.accounts.Profiles
import dev.tobins.mealplanner.tracking.Weighing
import dev.tobins.mealplanner.tracking.WeightTrend
import java.time.LocalDate

/**
 * What was weighed: the weighings with their trend and the targets they suggest, and the profile's weight, which follows
 * the newest weighing.
 */
class Weights(private val store: TrackingStore, private val profiles: Profiles) {
    fun weights(): WeightLog {
        val entries = WeightTrend.withTrend(
            store.weighings().map { WeightEntry(it.date, it.kg) },
            dayOf = { LocalDate.parse(it).toEpochDay() },
        )
        val loss = WeightTrend.lossPerWeek(entries.map { Weighing(LocalDate.parse(it.date).toEpochDay(), it.kg) })
        val profile = profiles.profile()
        val targets = profiles.state().targets
        return WeightLog(
            entries = entries,
            actualKgPerWeek = loss,
            suggestion = if (loss != null && profile != null && targets != null) WeightTrend.suggest(profile, targets, loss) else null,
        )
    }

    /**
     * Records a weighing (a second one for the same day replaces the first). The newest weighing is
     * the profile's weight, which the targets follow: a weighing for an earlier day leaves the profile alone.
     */
    fun setWeight(date: String, kg: Double): WeightLog {
        val day = parseDate(date)
        require(kg in 30.0..300.0) { "kg must be between 30 and 300" }
        store.writing {
            store.upsertWeight(day.toString(), kg)
            if (isNewest(day)) followNewestWeighing()
        }
        return weights()
    }

    /**
     * Removes a weighing. Removing the newest one takes its effect back: the profile's weight becomes
     * that of the newest weighing left. Removing an older one changes nothing. When it was the only
     * one the profile keeps its weight: what it was before the first weighing is not stored.
     */
    fun deleteWeight(date: String): WeightLog {
        val day = parseDate(date)
        store.writing {
            val wasNewest = isNewest(day)
            store.deleteWeight(day.toString())
            if (wasNewest) followNewestWeighing()
        }
        return weights()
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
        profiles.profile()?.takeIf { it.weightKg != newest.kg }?.let { profiles.save(it.copy(weightKg = newest.kg)) }
    }
}
