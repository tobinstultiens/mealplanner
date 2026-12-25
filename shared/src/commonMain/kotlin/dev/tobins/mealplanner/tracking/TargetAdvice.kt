package dev.tobins.mealplanner.tracking

import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.TargetBasis
import dev.tobins.mealplanner.api.TargetSuggestion
import dev.tobins.mealplanner.api.TargetWait
import dev.tobins.mealplanner.api.WeightLog
import dev.tobins.mealplanner.targets.TargetCalculator
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The advice on the calorie target, from what was measured (issue 800). What was eaten and what the weight did over the same
 * days give what the body uses a day, and that minus the goal is the target. It never takes for granted that the target was
 * eaten, so without enough logged days or weighings there is no advice. Days are counted from any fixed origin.
 */
object TargetAdvice {
    /** The days that must be there for any advice: this many up to yesterday, as today is not over. */
    private const val PERIOD_DAYS = 14

    /** The most days looked at: older ones say too little of what the body uses now. */
    const val LONGEST_PERIOD_DAYS = 28

    /** How many of the last [PERIOD_DAYS] must be logged in full. */
    const val FULL_DAYS_NEEDED = 10

    /** How many weighings they must have: every other day. */
    private const val WEIGHINGS_NEEDED = 7

    /** How many days old the last full day and the last weighing may be; longer ago is no longer tracking. */
    private const val SLACK_DAYS = 3

    private const val WEEK = 7

    /** The most the target goes up or down at a time. */
    const val MAX_STEP_KCAL = 250

    /**
     * How many days must be logged in full after the target moved before another one is suggested: until then the weeks
     * measured are those that led to the move, and would lead to the next one (issue 826).
     */
    private const val FULL_DAYS_AFTER_A_MOVE = 7

    /** A smaller change than this is not worth making, however sure the measurement is. */
    private const val MIN_CHANGE_KCAL = 100

    /**
     * How many standard errors off the use may be: a smaller change than that is not suggested. Two leave a right
     * target alone on some 93 days of a hundred, however much the weight jumps, and still find one that is 350 kcal off within
     * four weeks for most people (`TargetAdviceSimulationTest`).
     */
    private const val STANDARD_ERRORS = 2.0

    /**
     * The least a weight is taken to jump from day to day, in kg (one standard deviation), whatever the weighings say: a few of
     * them can lie on a straight line by chance, which would make a wrong answer look certain.
     */
    private const val LEAST_SCATTER_KG = 0.2

    /** Suggested targets are whole fifties. */
    private const val STEP_KCAL = 50

    /**
     * What the last weeks say of the target: what that rests on, another target if there is one to suggest, and the way
     * up to the minimum where that suggestion cannot be said to fit the goal better ([WeightLog.toMinimum]).
     */
    data class Advice(val basis: TargetBasis, val suggestion: TargetSuggestion?, val toMinimum: TargetSuggestion? = null)

    /**
     * What was eaten and used a day over the same days, what was eaten a day in the last two weeks of them, and the standard
     * error of the use: how far off it typically is.
     */
    private class Measured(val eatenKcal: Double, val eatenLatelyKcal: Double, val usedKcal: Double, val errorKcal: Double)

    /**
     * What the weight lost a week over the last two weeks, negative when it gained: the straight line that fits the weighings
     * best. Null unless they have [WEIGHINGS_NEEDED] that reach from their first days ([SLACK_DAYS]) to their last. This
     * morning's weighing is one of them, as it shows what yesterday did.
     */
    fun lossPerWeek(weighings: List<Weighing>, today: Long): Double? {
        val start = today - PERIOD_DAYS
        val period = weighings.filter { it.day in start..today }.sortedBy { it.day }
        if (period.size < WEIGHINGS_NEEDED || period.first().day > start + SLACK_DAYS || period.last().day < today - SLACK_DAYS) return null
        val shares = slopeShares(period)
        return -WEEK * period.indices.sumOf { shares[it] * period[it].kg }
    }

    /**
     * What the weeks before [today] say of the target of [profile]. [eatenByDay] is the kcal of each day of the diary that
     * has entries; an entry without known calories adds nothing to its day, as everywhere in the diary. A day is full from
     * half of the calories the formula says keep the weight: less is a day that was logged in part. [targetSetOn] is the
     * day the account's own save of the profile last moved the calorie target in use, whatever it changed (the goal, the
     * weight, a target of one's own); null when that is not known. For the two weeks after it, another target waits for
     * [FULL_DAYS_AFTER_A_MOVE] full days, but for the way up to the minimum. That way up is there for any target under the
     * minimum once enough is logged and weighed, however small or unsure the difference: the app never advises a lower one.
     */
    fun of(profile: Profile, eatenByDay: Map<Long, Double>, weighings: List<Weighing>, today: Long, targetSetOn: Long? = null): Advice {
        val fullDayKcal = ceil(TargetCalculator.maintenanceKcal(profile) / 2.0).toInt()
        val full = eatenByDay.filter { (day, kcal) -> day < today && kcal >= fullDayKcal }
        val lately = full.filterKeys { it >= today - PERIOD_DAYS }
        val counted = TargetBasis(
            fullDays = lately.size,
            fullDaysNeeded = FULL_DAYS_NEEDED,
            fullDayKcal = fullDayKcal,
            foodMissing = lately.size < FULL_DAYS_NEEDED || lately.keys.max() < today - SLACK_DAYS,
            weighingsMissing = lossPerWeek(weighings, today) == null,
        )
        if (counted.foodMissing || counted.weighingsMissing) return Advice(counted, null)

        val weeks = weeksTracked(full.keys, weighings.map { it.day }.toSet(), today)
        val measured = measure(full, weighings, today - weeks * WEEK, today)
        val loss = (measured.usedKcal - measured.eatenKcal) / kcalPerDay(1.0)

        val current = TargetCalculator.targets(profile).kcal
        val margin = STANDARD_ERRORS * measured.errorKcal
        val wanted = measured.usedKcal - kcalPerDay(profile.goalKgPerWeek)
        val minimum = TargetCalculator.minimumKcal(profile.sex)
        val fitting = max(wanted, minimum.toDouble())
        val off = abs(fitting - current)
        val sure = off >= margin
        val towards = (fitting / STEP_KCAL).roundToInt() * STEP_KCAL
        // The figure the card shows for these two weeks, days not logged guessed, so that a step held by it adds up.
        val eatenLately = measured.eatenLatelyKcal
        val due = step(current, towards, eatenLately, profile).takeIf { sure && abs(it - current) >= MIN_CHANGE_KCAL }
        val movedLately = targetSetOn?.takeIf { it > today - PERIOD_DAYS }
        val sinceMove = movedLately?.let { moved -> full.filterKeys { it > moved }.values }
        val waits = sinceMove != null && sinceMove.size < FULL_DAYS_AFTER_A_MOVE
        // Under the minimum nothing waits, but only the way up to it.
        val step = if (waits) minimum.takeIf { due != null && current < minimum } else due
        // The minimum comes before the size of a step, so from a target under it this can be more than one: it is not called one.
        val raisedToMinimum = current < minimum && step == minimum
        // A suggestion that waits, or a lower target that is worth it and sure but held back by what was eaten.
        val held = step == null && (due != null || sure && current - towards >= MIN_CHANGE_KCAL)
        // "Fits your goal better" takes a sure measurement, and a goal that asks for something nearer to the minimum than to the target.
        val fitsBetter = due != null && wanted > (current + minimum) / 2.0
        val toMinimum = TargetSuggestion(current, minimum, loss, profile.goalKgPerWeek).takeIf { current < minimum && !fitsBetter }
        return Advice(
            counted.copy(
                weeks = weeks,
                eatenKcal = measured.eatenKcal.roundToInt(),
                lossKgPerWeek = loss,
                usedKcal = measured.usedKcal.roundToInt(),
                marginKcal = margin.roundToInt(),
                // Unsure when a change worth making is lost in the margin, or when even a whole step would be.
                unsure = !sure && (off >= MIN_CHANGE_KCAL || margin > MAX_STEP_KCAL),
                wait = if (held) waitReason(current, lower = towards < current, sinceMove) else null,
                minimumKcal = minimum.takeIf { wanted < it || raisedToMinimum },
            ),
            step?.let {
                TargetSuggestion(
                    current, it, loss, profile.goalKgPerWeek,
                    fittingKcal = towards.takeIf { _ -> it != towards && !raisedToMinimum },
                    eatenLatelyKcal = eatenLately.roundToInt().takeIf { _ -> it != towards && towards < current && eatenLately > current },
                )
            },
            toMinimum,
        )
    }

    /**
     * Why another target waits, with [sinceMove] the full days since a target that moved in the last two weeks, null
     * when it did not. Such a target is not yet in what was measured, unless a [lower] one waits and those days were eaten
     * over it: by as much as holds back a lower one. A target that did not move lately only holds back a lower one, which
     * is for what was eaten.
     */
    private fun waitReason(current: Int, lower: Boolean, sinceMove: Collection<Double>?): TargetWait {
        if (sinceMove == null) return TargetWait.EATING_MORE
        val eatenOver = sinceMove.isNotEmpty() && sinceMove.average() > current + MAX_STEP_KCAL - MIN_CHANGE_KCAL
        return if (lower && eatenOver) TargetWait.EATING_MORE else TargetWait.NOT_IN_DIARY_YET
    }

    /**
     * How many weeks can be measured: four or three when the ones before the last two were tracked as well as those must be,
     * the same share of [full] days and of days [weighed] and no pause in either, and else two.
     */
    private fun weeksTracked(full: Set<Long>, weighed: Set<Long>, today: Long): Int {
        val lastTwoWeeks = today - PERIOD_DAYS
        return listOf(LONGEST_PERIOD_DAYS / WEEK, 3).firstOrNull { weeks ->
            val earlier = today - weeks * WEEK until lastTwoWeeks
            earlier.count { it in full } * PERIOD_DAYS >= FULL_DAYS_NEEDED * earlier.count() &&
                earlier.count { it in weighed } * PERIOD_DAYS >= WEIGHINGS_NEEDED * earlier.count() &&
                earlier.all { day -> (day..day + SLACK_DAYS).let { next -> next.any { it in full } && next.any { it in weighed } } }
        } ?: (PERIOD_DAYS / WEEK)
    }

    /**
     * What the body used a day from [start] to yesterday. What was eaten until a weighing is taken out of it, as the weight it
     * would have added; what is left goes down in a straight line, by what the body uses. So a change in what is eaten is not
     * taken for a change in what is used, and older weeks can count in full. They matter: the water in the body alone puts the use
     * of two weeks hundreds of kcal off, and that of four weeks less than half as much.
     *
     * A day that was not logged in full counts as the average of the [full] days up to a week from it. That is a guess, and
     * how far off it may be is part of the error, with the scatter of the weighings around the line.
     */
    private fun measure(full: Map<Long, Double>, weighings: List<Weighing>, start: Long, today: Long): Measured {
        val days = (start until today).toList()
        val period = weighings.filter { it.day in start..today }
        val around = days.map { day -> days.filter { it != day && abs(it - day) <= WEEK }.mapNotNull { full[it] } }
        val eaten = days.mapIndexed { index, day -> full[day] ?: around[index].average() }

        val eatenUntil = eaten.runningFold(0.0) { sum, kcal -> sum + kcal }
        val left = period.map { it.kg - eatenUntil[(it.day - start).toInt()] / TargetCalculator.KCAL_PER_KG }
        val shares = slopeShares(period)
        val slope = period.indices.sumOf { shares[it] * left[it] }

        val meanDay = period.map { it.day }.average()
        val meanLeft = left.average()
        // Two weighings are used up by the line itself, which always fits two points.
        val scatter = sqrt(period.indices.sumOf { square(left[it] - meanLeft - slope * (period[it].day - meanDay)) } / (period.size - 2))
        val weighingError = TargetCalculator.KCAL_PER_KG * max(scatter, LEAST_SCATTER_KG) * sqrt(shares.sumOf { square(it) })

        // How far the full days are from the average around them says how far off a guessed day may be.
        val guess = around.map { 1 + 1.0 / it.size }
        val daySpread = days.indices.filter { days[it] in full }.map { square(eaten[it] - around[it].average()) / guess[it] }.average()
        // A day's kcal is in every weighing after it, so it has their shares in the slope.
        val guessed = days.indices.filter { days[it] !in full }
            .sumOf { index -> guess[index] * square(period.indices.filter { period[it].day > days[index] }.sumOf { shares[it] }) }
        return Measured(eaten.average(), eaten.takeLast(PERIOD_DAYS).average(), -slope * TargetCalculator.KCAL_PER_KG, hypot(weighingError, sqrt(guessed * daySpread)))
    }

    /** What each of the weighings adds to the slope (a day) of the straight line closest to them, for each unit of its value. */
    private fun slopeShares(weighings: List<Weighing>): List<Double> {
        val meanDay = weighings.map { it.day }.average()
        val spread = weighings.sumOf { square(it.day - meanDay) }
        return weighings.map { (it.day - meanDay) / spread }
    }

    /**
     * The target one step from [current] towards the [measured] one, which is the one that fits in whole fifties: at most
     * [MAX_STEP_KCAL], never past what was measured and never below the minimum for the profile. The minimum wins: a target
     * of one's own under it goes to it at once, however far that is.
     *
     * A lower one is also no more than [MAX_STEP_KCAL] below what was [eaten] in the last two weeks: who ate well over the
     * target is not helped by a lower one. That does not keep the same weeks from giving one step after another, which is
     * what the wait after a move is for (see [of]).
     */
    private fun step(current: Int, measured: Int, eaten: Double, profile: Profile): Int {
        // The limits are rounded towards the target in use, so that a whole fifty never goes past them.
        val stepped = if (measured < current) {
            val lowest = max(current.toDouble(), eaten) - MAX_STEP_KCAL
            max(measured, ceil(lowest / STEP_KCAL).toInt() * STEP_KCAL).coerceAtMost(current)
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
