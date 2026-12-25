package dev.tobins.mealplanner.tracking

import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.TargetBasis
import dev.tobins.mealplanner.api.TargetSuggestion
import dev.tobins.mealplanner.targets.TargetCalculator
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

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

    /** How much a weighing of the two weeks before counts, against one of the two weeks themselves (see [rate]). */
    private const val EARLIER_WEIGHT = 0.25

    /** The most the target goes up or down at a time. */
    private const val MAX_STEP_KCAL = 250

    /** A smaller change than this is not worth making, however sure the measurement is. */
    private const val MIN_CHANGE_KCAL = 100

    /**
     * How many standard errors off the use may be: a smaller change than that is not suggested. Two leave a right
     * target alone on some 93 days of a hundred, however much the weight jumps, and still find one that is 350 kcal off within
     * four weeks for most people (`TargetAdviceTest`).
     */
    private const val STANDARD_ERRORS = 2.0

    /**
     * The least a weight is taken to jump from day to day, in kg (one standard deviation), whatever the weighings say: a few of
     * them can lie on a straight line by chance, which would make a wrong answer look certain.
     */
    private const val LEAST_SCATTER_KG = 0.2

    /** Suggested targets are whole fifties. */
    private const val STEP_KCAL = 50

    /** What the weight lost a week, negative when it gained, and the standard error of that: how far off it typically is. */
    data class Rate(val lossKgPerWeek: Double, val errorKgPerWeek: Double)

    /** What the last two weeks say of the target: what that rests on, and another target if there is one to suggest. */
    data class Advice(val basis: TargetBasis, val suggestion: TargetSuggestion?)

    /**
     * What the weight did over the two weeks; null unless they have [WEIGHINGS_NEEDED] weighings that reach from their first
     * days ([SLACK_DAYS]) to their last. This morning's weighing is one of them: it shows what yesterday did.
     *
     * It is the slope of the straight line that fits the weighings best, wherever in the two weeks they are. The smoothed
     * trend ([WeightTrend.smooth]) is no good for it, as it lags: two weeks after the first weighing it shows half of the
     * loss, which would lower everyone's target. A line through two weeks alone swings by hundreds of kcal with the water in
     * the body, so the weighings of the two weeks before steady it, counting a quarter each (`TargetAdviceTest` has the
     * numbers). They count only as far as they go on without a pause, so what was weighed before a break has no say.
     */
    fun rate(weighings: List<Weighing>, today: Long): Rate? {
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
        return line(period.map { it to 1.0 } + earlier.map { it to EARLIER_WEIGHT })
    }

    /** The straight line closest to the weighings, each with how much it counts: its slope, and by their scatter around it how sure that is. */
    private fun line(weighings: List<Pair<Weighing, Double>>): Rate {
        val total = weighings.sumOf { (_, counts) -> counts }
        val meanDay = weighings.sumOf { (weighing, counts) -> counts * weighing.day } / total
        val meanKg = weighings.sumOf { (weighing, counts) -> counts * weighing.kg } / total
        val spread = weighings.sumOf { (weighing, counts) -> counts * square(weighing.day - meanDay) }
        val slope = weighings.sumOf { (weighing, counts) -> counts * (weighing.day - meanDay) * (weighing.kg - meanKg) } / spread

        // Two weighings are used up by the line itself, which always fits two points.
        val scatter = sqrt(weighings.sumOf { (weighing, _) -> square(weighing.kg - meanKg - slope * (weighing.day - meanDay)) } / (weighings.size - 2))
        val error = max(scatter, LEAST_SCATTER_KG) * sqrt(weighings.sumOf { (weighing, counts) -> square(counts * (weighing.day - meanDay)) }) / spread
        return Rate(lossKgPerWeek = -7 * slope, errorKgPerWeek = 7 * error)
    }

    /**
     * What the two weeks before [today] say of the target of [profile]. [eatenByDay] is the kcal of each day of the diary that
     * has entries; an entry without known calories adds nothing to its day, as everywhere in the diary. A day is full from
     * half of the calories the formula says keep the weight: less is a day that was logged in part.
     */
    fun of(profile: Profile, eatenByDay: Map<Long, Double>, rate: Rate?, today: Long): Advice {
        val fullDayKcal = ceil(TargetCalculator.maintenanceKcal(profile) / 2.0).toInt()
        val full = eatenByDay.filter { (day, kcal) -> day in today - PERIOD_DAYS until today && kcal >= fullDayKcal }
        val counted = TargetBasis(
            fullDays = full.size,
            fullDaysNeeded = FULL_DAYS_NEEDED,
            fullDayKcal = fullDayKcal,
            foodMissing = full.size < FULL_DAYS_NEEDED || full.keys.max() < today - SLACK_DAYS,
            weighingsMissing = rate == null,
            eatenKcal = full.values.takeIf { it.isNotEmpty() }?.average()?.roundToInt(),
        )
        val eaten = counted.eatenKcal
        if (counted.foodMissing || rate == null || eaten == null) return Advice(counted, null)

        val current = TargetCalculator.targets(profile).kcal
        val used = eaten + kcalPerDay(rate.lossKgPerWeek)
        val margin = STANDARD_ERRORS * hypot(kcalPerDay(rate.errorKgPerWeek), averageError(full.values))
        val fitting = max(used - kcalPerDay(profile.goalKgPerWeek), TargetCalculator.minimumKcal(profile.sex).toDouble())
        val off = abs(fitting - current)
        val sure = off >= margin
        return Advice(
            // Unsure when a change worth making is lost in the margin, or when even a whole step would be.
            counted.copy(usedKcal = used.roundToInt(), marginKcal = margin.roundToInt(), unsure = !sure && (off >= MIN_CHANGE_KCAL || margin > MAX_STEP_KCAL)),
            step(current, fitting, eaten, profile).takeIf { sure && abs(it - current) >= MIN_CHANGE_KCAL }
                ?.let { TargetSuggestion(current, it, rate.lossKgPerWeek, profile.goalKgPerWeek) },
        )
    }

    /** The standard error of the average of the full days, for the days that were not logged: none when all were. */
    private fun averageError(full: Collection<Double>): Double {
        val mean = full.average()
        val variance = full.sumOf { square(it - mean) } / (full.size - 1)
        return sqrt(variance / full.size * (1 - full.size / PERIOD_DAYS.toDouble()))
    }

    /**
     * The target one step from [current] towards the [fitting] one: at most [MAX_STEP_KCAL], never past what was measured
     * and never below the minimum for the profile.
     *
     * A lower one is also no more than [MAX_STEP_KCAL] below what was [eaten]. Who ate well over the target is not helped by
     * a lower one, and who just took a lower one gets the next step once the diary shows it is followed, instead of being
     * walked down in one evening by the same two weeks.
     */
    private fun step(current: Int, fitting: Double, eaten: Int, profile: Profile): Int {
        val measured = (fitting / STEP_KCAL).roundToInt() * STEP_KCAL
        // The limits are rounded towards the target in use, so that a whole fifty never goes past them.
        val stepped = if (measured < current) {
            val lowest = max(current, eaten) - MAX_STEP_KCAL
            max(measured, ceil(lowest / STEP_KCAL.toDouble()).toInt() * STEP_KCAL).coerceAtMost(current)
        } else {
            min(measured, (current + MAX_STEP_KCAL) / STEP_KCAL * STEP_KCAL)
        }
        return stepped.coerceAtLeast(TargetCalculator.minimumKcal(profile.sex))
    }

    /** Whether losing [lossPerWeek] is the goal, as nearly as two weeks of weighings can tell. */
    fun isOnGoal(profile: Profile, lossPerWeek: Double): Boolean = abs(profile.goalKgPerWeek - lossPerWeek) < ON_GOAL_KG_PER_WEEK

    private const val ON_GOAL_KG_PER_WEEK = 0.2

    /** The calories a day that [kgPerWeek] of body weight stands for. */
    private fun kcalPerDay(kgPerWeek: Double): Double = kgPerWeek * TargetCalculator.KCAL_PER_KG / 7

    private fun square(value: Double): Double = value * value
}
