package dev.tobins.mealplanner.tracking

import dev.tobins.mealplanner.api.ActivityLevel
import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.Sex
import dev.tobins.mealplanner.api.TargetBasis
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TargetAdviceTest {
    /** The formula says 2585 kcal keep this weight, so a day is full from 1293. */
    private val profile = Profile(90.0, 180.0, 30, Sex.MALE, ActivityLevel.LIGHT, goalKgPerWeek = 0.5)

    /** The day it is; the two weeks looked at are days 86 to 99. */
    private val today = 100L
    private val period = 86L..99L

    private fun eating(kcal: Double, days: Iterable<Long> = period) = days.associateWith { kcal }

    /** A weighing a day that loses [perWeek] kg a week. */
    private fun losing(perWeek: Double, days: Iterable<Long> = 60L..100L) = days.map { Weighing(it, 90.0 - perWeek / 7 * (it - 60)) }

    private fun basisOf(eaten: Map<Long, Double>, weighings: List<Weighing>, today: Long = this.today): TargetBasis =
        TargetAdvice.of(profile, eaten, TargetAdvice.rate(weighings, today), today).basis

    private fun lossPerWeek(weighings: List<Weighing>, today: Long) = TargetAdvice.rate(weighings, today)?.lossKgPerWeek

    private fun adviceFor(target: Int, eaten: Map<Long, Double>, weighings: List<Weighing>, profile: Profile = this.profile, today: Long = this.today) =
        TargetAdvice.of(profile.copy(kcalOverride = target), eaten, TargetAdvice.rate(weighings, today), today)

    /** The suggested target of who eats [eaten] and weighs [weighings] with [target] in use; null when there is none. */
    private fun suggested(target: Int, eaten: Map<Long, Double>, weighings: List<Weighing>, profile: Profile = this.profile, today: Long = this.today): Int? =
        adviceFor(target, eaten, weighings, profile, today).suggestion?.suggestedKcal

    // --- The calculation

    @Test
    fun theUseIsWhatWasEatenPlusWhatTheWeightLost() {
        assertEquals(2550, basisOf(eating(2000.0), losing(0.5)).usedKcal, "losing uses more than was eaten")
        assertEquals(2000, basisOf(eating(2000.0), losing(0.0)).usedKcal)
        assertEquals(1780, basisOf(eating(2000.0), losing(-0.2)).usedKcal, "gaining uses less")
    }

    @Test
    fun eatingOnTargetAndLosingAsMeantKeepsTheTarget() = assertNull(suggested(2000, eating(2000.0), losing(0.5)))

    @Test
    fun eatingOverTheTargetWithAStableWeightLowersNothing() {
        // 300 kcal over a target of 2000 and no loss: the target was not eaten, so it is not what has to go down.
        assertNull(suggested(2000, eating(2300.0), losing(0.0)))
        // On a goal the target does fit: they use 2300, which minus 0.3 kg a week is 1970.
        assertNull(suggested(2000, eating(2300.0), losing(0.0), profile.copy(goalKgPerWeek = 0.3)))
    }

    @Test
    fun eatingOverTheTargetAndLosingAsMeantRaisesIt() = assertEquals(2250, suggested(2000, eating(2300.0), losing(0.5)))

    @Test
    fun eatingOnTargetAndLosingTooSlowlyLowersIt() = assertEquals(1850, suggested(2050, eating(2050.0), losing(0.3)))

    @Test
    fun eatingOnTargetAndLosingTooFastRaisesIt() = assertEquals(2200, suggested(2000, eating(2000.0), losing(0.7)))

    @Test
    fun eatingOnTargetAndGainingLowersItByNoMoreThanAStep() {
        assertEquals(1750, suggested(2000, eating(2000.0), losing(-0.2)))
        // The limit is no whole fifty: the fifty within it, not the one past it.
        assertEquals(1800, suggested(2040, eating(2040.0), losing(-0.2)))
        assertEquals(2250, suggested(2040, eating(2040.0), losing(1.0)))
    }

    @Test
    fun aTargetNeverGoesBelowTheMinimum() {
        assertEquals(1500, suggested(1650, eating(1650.0), losing(-0.2)))
        assertNull(suggested(1500, eating(1500.0), losing(0.0)), "already there")
    }

    @Test
    fun aChangeOfLessThanAHundredIsNotWorthSuggesting() {
        // Used 2550 with a goal of 550 a day: 2000 fits.
        assertNull(suggested(2050, eating(2000.0), losing(0.5)))
        assertNull(suggested(2090, eating(2000.0), losing(0.5)))
        assertEquals(2000, suggested(2100, eating(2000.0), losing(0.5)))
        assertEquals(2000, suggested(1900, eating(2000.0), losing(0.5)))
    }

    /** Taking one suggestion after the other on the same evening: the two weeks they go by stay the same. */
    @Test
    fun theSameTwoWeeksNeverLeadPastWhatTheyMeasured() {
        fun steps(target: Int, eaten: Double, loss: Double) = generateSequence(target) { suggested(it, eating(eaten), losing(loss)) }.drop(1).take(10).toList()

        assertEquals(listOf(2350), steps(2600, 2600.0, 0.0), "a lower target waits until the diary shows it is followed")
        assertEquals(listOf(2050, 2300), steps(1800, 1800.0, 1.0), "up to the 2350 that fits, within a hundred")
        // Two weeks of eating the lower target later the next step comes.
        assertEquals(2100, suggested(2350, eating(2350.0), losing(0.1)))
    }

    // --- Which days count

    @Test
    fun onlyFullDaysBeforeTodayCount() {
        val full = eating(2000.0, 90L..99L)
        assertEquals(10 to false, basisOf(full, losing(0.0)).let { it.fullDays to it.foodMissing })

        val rest = mapOf(89L to 1292.0, 85L to 2000.0, 100L to 2000.0, 101L to 2000.0)
        val basis = basisOf(full + rest, losing(0.0))
        assertEquals(1293, basis.fullDayKcal)
        assertEquals(10, basis.fullDays, "not a day logged by half, one before the two weeks, today or tomorrow")
        assertEquals(2000, basis.eatenKcal)
        assertEquals(11, basisOf(full + (89L to 1293.0), losing(0.0)).fullDays, "half of what keeps the weight is enough")
    }

    @Test
    fun nineFullDaysAreNotEnoughWhateverTheWeightDoes() {
        for (loss in listOf(-0.5, 0.0, 1.0)) {
            assertNotNull(suggested(2300, eating(2300.0, 90L..99L), losing(loss, 60L..100L)), "ten days, losing $loss")
            assertNull(suggested(2300, eating(2300.0, 91L..99L), losing(loss, 60L..100L)), "nine days, losing $loss")
        }
        val basis = basisOf(eating(2300.0, 91L..99L), losing(1.0))
        assertEquals(listOf(9, 10, null), listOf(basis.fullDays, basis.fullDaysNeeded, basis.usedKcal))
        assertTrue(basis.foodMissing && !basis.weighingsMissing)
    }

    // --- Having stopped

    @Test
    fun whoStoppedLoggingAndWeighingGetsNoAdvice() {
        val eaten = eating(2300.0, 60L..99L)
        val weighings = losing(0.0, 60L..99L)
        // The last full day and the last weighing are of day 99: three days later is still tracking, four is not.
        assertNotNull(suggested(2300, eaten, weighings, today = 102))
        assertNull(suggested(2300, eaten, weighings, today = 103))
        val basis = basisOf(eaten, weighings, today = 103)
        assertEquals(11, basis.fullDays, "enough days, but not lately")
        assertTrue(basis.foodMissing && basis.weighingsMissing)
    }

    @Test
    fun loggingWithoutWeighingOrWeighingWithoutLoggingGivesNoAdvice() {
        val stoppedWeighing = basisOf(eating(2300.0), losing(0.0, 60L..96L))
        assertTrue(stoppedWeighing.weighingsMissing && !stoppedWeighing.foodMissing)
        val stoppedLogging = basisOf(eating(2300.0, 80L..95L), losing(0.0))
        assertTrue(stoppedLogging.foodMissing && !stoppedLogging.weighingsMissing)
        assertEquals(listOf(null, null), listOf(stoppedWeighing.usedKcal, stoppedLogging.usedKcal))
        assertNull(basisOf(emptyMap(), emptyList()).eatenKcal)
    }

    @Test
    fun startingAgainGivesNoAdviceBeforeTenFullDays() {
        // Three weeks of nothing before day 90, when both start again.
        val eaten = eating(2300.0, 40L..68L) + eating(2300.0, 90L..120L)
        val weighings = losing(0.0, 40L..68L) + losing(0.0, 90L..120L)
        val first = (90L..120L).first { suggested(2300, eaten, weighings, today = it) != null }
        assertEquals(101L, first, "ten full days by day 100, and a weighing in the first days of the two weeks")
        assertTrue((90L..99L).all { basisOf(eaten, weighings, it).foodMissing })
    }

    // --- The weight's rate

    @Test
    fun theRateNeedsWeighingsAcrossTheTwoWeeks() {
        assertNull(lossPerWeek(emptyList(), today))
        assertNull(lossPerWeek(losing(0.5, 90L..100L), today), "starting later than the fourth day")
        assertNotNull(lossPerWeek(losing(0.5, 89L..100L), today))
        assertNull(lossPerWeek(losing(0.5, listOf(86L, 87L, 88L, 89L, 98L, 99L)), today), "six say little")
        assertEquals(0.5, lossPerWeek(losing(0.5, 87L..99L step 2), today)!!, 1e-9, "every other day, off the edges")
    }

    @Test
    fun weighingsFromBeforeABreakHaveNoSay() {
        val holiday = losing(0.0, 60L..80L).map { it.copy(kg = 85.0) }
        assertEquals(0.5, lossPerWeek(holiday + losing(0.5, 86L..100L), today)!!, 1e-9)
    }

    // --- How sure the measurement is

    /** Weighings on a perfect line are luck, not certainty: with few of them the margin stays wide. */
    @Test
    fun aPerfectLineIsNotCertain() {
        val daily = basisOf(eating(2000.0), losing(0.5))
        val few = basisOf(eating(2000.0), losing(0.5, 87L..99L step 2))
        assertTrue(daily.marginKcal!! in 60..100, "${daily.marginKcal}")
        assertTrue(few.marginKcal!! > 250, "seven weighings: ${few.marginKcal}")

        val advice = adviceFor(2250, eating(2000.0), losing(0.5, 87L..99L step 2))
        assertNull(advice.suggestion, "250 off, which seven weighings cannot tell")
        assertTrue(advice.basis.unsure)
        assertEquals(2000, suggested(2250, eating(2000.0), losing(0.5)), "four weeks of them can")
    }

    @Test
    fun theMarginFollowsTheScatterOfTheWeighingsAndOfWhatWasEaten() {
        fun jumping(kg: Double) = losing(0.5).mapIndexed { index, weighing -> weighing.copy(kg = weighing.kg + if (index % 2 == 0) kg else -kg) }
        val calm = basisOf(eating(2000.0), jumping(0.3)).marginKcal!!
        val wild = basisOf(eating(2000.0), jumping(0.9)).marginKcal!!
        assertEquals(3.0, wild.toDouble() / calm, 0.05)

        val uneven = (86L..95L).associateWith { if (it % 2 == 0L) 1500.0 else 2500.0 } + (97L..99L).associateWith { 2000.0 }
        assertTrue(basisOf(uneven - 86L - 87L - 88L, jumping(0.3)).marginKcal!! > calm + 20, "four days not logged could have been anything")
        assertEquals(calm, basisOf(uneven + (96L to 2000.0), jumping(0.3)).marginKcal, "every day logged leaves nothing to guess")
    }

    @Test
    fun aTargetThatFitsIsNotCalledUnsure() {
        assertEquals(false, adviceFor(2040, eating(2000.0), losing(0.5)).basis.unsure)
        // Two weeks of weighing by who jumps a lot: a whole step could hide in the margin, so nothing is said to fit.
        val jumping = losing(0.5, 86L..100L).map { it.copy(kg = it.kg + if (it.day % 2 == 0L) 0.6 else -0.6) }
        assertTrue(adviceFor(2040, eating(2000.0), jumping).let { it.suggestion == null && it.basis.unsure })
    }

    // --- Near the truth, and steady (issue 800)
    //
    // Three ways to read the rate were tried on 400 made-up people who use 2500 kcal, with 0.5 kg of water a day in their
    // weight (one standard deviation). The error of the use, on average with its spread, and how far it moves from day to day:
    //
    //                                        after weeks of weighing   moves   two weeks after the first weighing
    //   the smoothed trend, end to end            -11 +-  92 kcal       49            -293 +- 221 kcal
    //   a line through the two weeks                6 +- 251 kcal      174             -10 +- 263 kcal
    //   that line steadied by the weeks before      2 +- 105 kcal       57              -6 +- 268 kcal
    //
    // The price of the last: two weeks after eating 250 kcal less it is about 100 kcal low (the trend 130, the bare line 0).

    /**
     * A made-up person who uses [USES] kcal a day: what they ate, which days they logged, and their weight each morning, which
     * jumps by [noiseKg] with the water in the body (one standard deviation).
     */
    private inner class Person(random: Random, private val days: Int, noiseKg: Double, eats: (Int) -> Double) {
        private val eaten = HashMap<Long, Double>()
        private val weighings = mutableListOf<Weighing>()

        init {
            var kg = 90.0
            for (day in 0..days) {
                weighings += Weighing(day.toLong(), ((kg + noiseKg * gaussian(random)) * 10).roundToInt() / 10.0)
                val kcal = eats(day) + 200 * gaussian(random)
                if (random.nextDouble() < 0.9) eaten[day.toLong()] = kcal
                kg += (kcal - USES) / 7700
            }
        }

        /** The error of the use on the last day, or [before] it; null when too few days were logged. */
        fun error(before: Int = 0): Double? {
            val day = (days - before).toLong()
            return basisOf(eaten, weighings.filter { it.day <= day }, day).usedKcal?.minus(USES)
        }

        /** The change suggested to them on the morning of [day] with [target] in use; 0 for none. */
        fun change(day: Int, target: Int): Int =
            suggested(target, eaten, weighings.filter { it.day <= day }, today = day.toLong())?.minus(target) ?: 0

        private fun gaussian(random: Random): Double {
            var sum = -6.0
            repeat(12) { sum += random.nextDouble() }
            return sum
        }
    }

    private fun people(days: Int, noiseKg: Double = 0.5, eats: (Int) -> Double = { 2000.0 }): List<Person> =
        Random(800).let { random -> List(400) { Person(random, days, noiseKg, eats) } }

    private fun List<Double>.spread(): Double = average().let { mean -> sqrt(sumOf { (it - mean) * (it - mean) } / size) }

    @Test
    fun theUseComesOutNearTheTruthAndSteady() {
        val people = people(days = 60)
        val errors = people.mapNotNull { it.error() }
        assertTrue(abs(errors.average()) < 20, "right on average: ${errors.average()}")
        assertTrue(errors.spread() < 130, "for most people too: ${errors.spread()}")
        val moves = people.mapNotNull { person -> person.error()?.let { last -> person.error(before = 1)?.let { last - it } } }
        assertTrue(moves.spread() < 70, "and it moves little from one day to the next: ${moves.spread()}")
    }

    /** The smoothed trend would tell everyone who has just begun to eat some 300 kcal less. */
    @Test
    fun whoHasJustBegunIsNotToldTooLow() {
        val errors = people(days = 14).mapNotNull { it.error() }
        assertTrue(abs(errors.average()) < 40, "${errors.average()}")
    }

    /** After a change of 250 kcal the weighings from before it still count a little: that stays well within one step. */
    @Test
    fun aChangeOfWhatIsEatenShowsWithinTheTwoWeeks() {
        val errors = people(days = 60) { day -> if (day < 46) 2250.0 else 2000.0 }.mapNotNull { it.error() }
        assertTrue(errors.average() in -120.0..20.0, "${errors.average()}")
    }

    /**
     * Who uses 2500 kcal and wants to lose half a kg a week needs 1950. Eating that with it as the target, few are told
     * otherwise on any one day: after the first two weeks, four or eight, however much their weight jumps.
     */
    @Test
    fun aRightTargetIsRarelyCalledWrong() {
        for (noiseKg in NOISES) {
            for (day in listOf(14, 28, 56)) {
                val told = people(day, noiseKg) { 1950.0 }.count { it.change(day, target = 1950) != 0 } / 400.0
                assertTrue(told <= 0.15, "$told of them on day $day, with $noiseKg kg of noise")
            }
        }
    }

    /** With a target 350 kcal too high or too low, most are told so within four weeks, and hardly anyone the wrong way. */
    @Test
    fun aTargetWellOffIsFoundWithinFourWeeks() {
        for (noiseKg in NOISES) {
            for (target in listOf(2300, 1600)) {
                val changes = people(28, noiseKg) { target.toDouble() }.map { person -> (14..28).map { person.change(it, target) * if (target > 1950) -1 else 1 } }
                val found = changes.count { days -> days.any { it > 0 } } / 400.0
                val wrong = changes.count { days -> days.any { it < 0 } } / 400.0
                assertTrue(found > 0.6 && wrong < 0.05, "$found found and $wrong told the wrong way, from $target with $noiseKg kg of noise")
            }
        }
    }

    private companion object {
        /** How much the made-up weights jump from day to day, in kg. */
        val NOISES = listOf(0.3, 0.5, 1.0)

        const val USES = 2500.0
    }
}
