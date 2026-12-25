package dev.tobins.mealplanner.tracking

import dev.tobins.mealplanner.api.DailyTargets
import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.TargetBasis
import dev.tobins.mealplanner.api.TargetSuggestion
import dev.tobins.mealplanner.targets.TargetCalculator
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * The advice on the calorie target, from what was measured (issue 800). What was eaten a day and what the weight did over
 * the same two weeks give what the body uses a day, and that minus the goal is the target. It never takes for granted that
 * the target was eaten, so without enough logged days or weighings there is no advice. Days are counted from any fixed origin.
 */
object TargetAdvice {
    /** The days looked at: this many up to yesterday, as today is not over. */
    const val PERIOD_DAYS = 14

    /** How many of those days must be logged in full. */
    const val FULL_DAYS_NEEDED = 10

    /** How many weighings the two weeks must have: every other day. */
    private const val WEIGHINGS_NEEDED = 7

    /** How many days old the last full day and the last weighing may be; longer ago is no longer tracking. */
    private const val SLACK_DAYS = 3

    /** How much a weighing of the two weeks before counts, against one of the two weeks themselves (see [lossPerWeek]). */
    private const val EARLIER_WEIGHT = 0.25

    /** The most the target goes up or down at a time. */
    private const val MAX_STEP_KCAL = 250

    /** A smaller change than this is not worth making: it is within what two weeks can tell. */
    private const val MIN_CHANGE_KCAL = 100

    /** Suggested targets are whole fifties. */
    private const val STEP_KCAL = 50

    /**
     * What the weight lost a week over the two weeks, positive when losing; null unless they have [WEIGHINGS_NEEDED]
     * weighings that reach from their first days ([SLACK_DAYS]) to their last. This morning's weighing is one of them: it
     * shows what yesterday did.
     *
     * It is the slope of the straight line that fits the weighings best, wherever in the two weeks they are. The smoothed
     * trend ([WeightTrend.smooth]) is no good for it, as it lags: two weeks after the first weighing it shows half of the
     * loss, which would lower everyone's target. A line through two weeks alone swings by hundreds of kcal with the water in
     * the body, so the weighings of the two weeks before steady it, counting a quarter each (`TargetAdviceTest` has the numbers). They count only as far as they go on without a pause, so what was weighed before a break has no say.
     */
    fun lossPerWeek(weighings: List<Weighing>, today: Long): Double? {
        val start = today - PERIOD_DAYS
        val period = weighings.filter { it.day in start..today }.sortedBy { it.day }
        if (period.size < WEIGHINGS_NEEDED || period.first().day > start + SLACK_DAYS || period.last().day < today - SLACK_DAYS) return null

        val earlier = mutableListOf<Weighing>()
        var next = period.first().day
        for (weighing in weighings.filter { it.day in start - PERIOD_DAYS until start }.sortedByDescending { it.day }) {
            if (next - weighing.day > SLACK_DAYS) break
            earlier += weighing
            next = weighing.day
        }
        return -7 * slope(period.map { it to 1.0 } + earlier.map { it to EARLIER_WEIGHT })
    }

    /** The kg a day of the straight line closest to the weighings, each with how much it counts. */
    private fun slope(weighings: List<Pair<Weighing, Double>>): Double {
        val total = weighings.sumOf { (_, counts) -> counts }
        val meanDay = weighings.sumOf { (weighing, counts) -> counts * weighing.day } / total
        val meanKg = weighings.sumOf { (weighing, counts) -> counts * weighing.kg } / total
        return weighings.sumOf { (weighing, counts) -> counts * (weighing.day - meanDay) * (weighing.kg - meanKg) } /
            weighings.sumOf { (weighing, counts) -> counts * (weighing.day - meanDay) * (weighing.day - meanDay) }
    }

    /**
     * What the two weeks before [today] say. [eatenByDay] is the kcal of each day of the diary that has entries; an entry
     * without known calories adds nothing to its day, as everywhere in the diary. A day is full from half of the calories
     * the formula says keep the weight: less is a day that was logged in part.
     */
    fun basis(profile: Profile, eatenByDay: Map<Long, Double>, lossPerWeek: Double?, today: Long): TargetBasis {
        val fullDayKcal = ceil(TargetCalculator.maintenanceKcal(profile) / 2.0).toInt()
        val full = eatenByDay.filter { (day, kcal) -> day in today - PERIOD_DAYS until today && kcal >= fullDayKcal }
        val eaten = full.values.takeIf { it.isNotEmpty() }?.average()
        val foodMissing = full.size < FULL_DAYS_NEEDED || full.keys.max() < today - SLACK_DAYS
        return TargetBasis(
            fullDays = full.size,
            fullDaysNeeded = FULL_DAYS_NEEDED,
            fullDayKcal = fullDayKcal,
            foodMissing = foodMissing,
            weighingsMissing = lossPerWeek == null,
            eatenKcal = eaten?.roundToInt(),
            usedKcal = if (eaten == null || foodMissing || lossPerWeek == null) null else (eaten + kcalPerDay(lossPerWeek)).roundToInt(),
        )
    }

    /**
     * The target that fits what the body uses and the goal, as a step from the one in use: at most [MAX_STEP_KCAL], never
     * past what was measured, never below the minimum for the profile, and none under [MIN_CHANGE_KCAL].
     *
     * A lower one is also no more than [MAX_STEP_KCAL] below what was eaten. Who ate well over the target is not helped by
     * a lower one, and who just took a lower one gets the next step once the diary shows it is followed, instead of being
     * walked down in one evening by the same two weeks.
     */
    fun suggest(profile: Profile, targets: DailyTargets, basis: TargetBasis, lossPerWeek: Double): TargetSuggestion? {
        val eaten = basis.eatenKcal ?: return null
        val used = basis.usedKcal ?: return null
        val current = targets.kcal
        val measured = ((used - kcalPerDay(profile.goalKgPerWeek)) / STEP_KCAL).roundToInt() * STEP_KCAL
        // The limits are rounded towards the target in use, so that a whole fifty never goes past them.
        val stepped = if (measured < current) {
            val lowest = maxOf(current, eaten) - MAX_STEP_KCAL
            maxOf(measured, ceil(lowest / STEP_KCAL.toDouble()).toInt() * STEP_KCAL).coerceAtMost(current)
        } else {
            minOf(measured, (current + MAX_STEP_KCAL) / STEP_KCAL * STEP_KCAL)
        }
        val suggested = stepped.coerceAtLeast(TargetCalculator.minimumKcal(profile.sex))
        if (abs(suggested - current) < MIN_CHANGE_KCAL) return null
        return TargetSuggestion(current, suggested, lossPerWeek, profile.goalKgPerWeek)
    }

    /** Whether losing [lossPerWeek] is the goal, within what two weeks of weighings can tell. */
    fun isOnGoal(profile: Profile, lossPerWeek: Double): Boolean = abs(profile.goalKgPerWeek - lossPerWeek) < ON_GOAL_KG_PER_WEEK

    private const val ON_GOAL_KG_PER_WEEK = 0.2

    /** The calories a day that [kgPerWeek] of body weight stands for. */
    private fun kcalPerDay(kgPerWeek: Double): Double = kgPerWeek * TargetCalculator.KCAL_PER_KG / 7
}
