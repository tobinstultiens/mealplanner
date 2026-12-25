package dev.tobins.mealplanner.tracking

import kotlin.test.Test
import kotlin.test.assertEquals

class WeightTrendTest {
    @Test
    fun trendStartsAtTheFirstWeighingAndDampsNoise() {
        val weighings = listOf(Weighing(0, 90.0), Weighing(1, 91.0), Weighing(2, 89.0))
        val trend = WeightTrend.smooth(weighings)

        assertEquals(90.0, trend[0])
        assertEquals(90.1, trend[1], absoluteTolerance = 1e-9)
        assertEquals(89.99, trend[2], absoluteTolerance = 1e-9)
    }

    @Test
    fun aGapOfSeveralDaysPullsTheTrendFurther() {
        val trend = WeightTrend.smooth(listOf(Weighing(0, 90.0), Weighing(7, 88.0)))
        // 1 - 0.9^7 of the way from 90 to 88
        assertEquals(90 - 2 * (1 - 0.4782969), trend[1], absoluteTolerance = 1e-6)
    }
}
