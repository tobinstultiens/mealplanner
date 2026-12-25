package dev.tobins.mealplanner.tracking

import dev.tobins.mealplanner.api.WeightEntry
import kotlin.math.pow

/** A weighing on a day counted from any fixed origin. */
data class Weighing(val day: Long, val kg: Double)

object WeightTrend {
    /** Share of the previous trend value kept per day: about ten days of memory. */
    private const val DAILY_RETENTION = 0.9

    /**
     * Exponentially smoothed weight: each weighing pulls the trend a tenth of the way
     * per day elapsed, which hides daily water-weight swings. [weighings] must be sorted by day.
     */
    fun smooth(weighings: List<Weighing>): List<Double> {
        val trend = ArrayList<Double>(weighings.size)
        for ((index, weighing) in weighings.withIndex()) {
            if (index == 0) {
                trend += weighing.kg
            } else {
                val days = (weighing.day - weighings[index - 1].day).coerceAtLeast(1)
                val pull = 1 - DAILY_RETENTION.pow(days.toInt())
                trend += trend.last() + pull * (weighing.kg - trend.last())
            }
        }
        return trend
    }

    /** [entries] with their trend filled in; [dayOf] turns an ISO date into a day number. */
    fun withTrend(entries: List<WeightEntry>, dayOf: (String) -> Long): List<WeightEntry> {
        val sorted = entries.sortedBy { dayOf(it.date) }
        val trend = smooth(sorted.map { Weighing(dayOf(it.date), it.kg) })
        return sorted.mapIndexed { index, entry -> entry.copy(trendKg = trend[index]) }
    }
}
