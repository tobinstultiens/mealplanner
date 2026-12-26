package dev.tobins.mealplanner.tracking

import dev.tobins.mealplanner.api.ActivityLevel
import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.Sex
import dev.tobins.mealplanner.api.TargetBasis
import dev.tobins.mealplanner.api.TargetWait
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TargetAdviceTest {
    /** The formula says 2585 kcal keep this weight, so a day is full from 1293. */
    private val profile = Profile(90.0, 180.0, 30, Sex.MALE, ActivityLevel.LIGHT, goalKgPerWeek = 0.5)

    /** The day it is; the last two weeks are days 86 to 99, the last four 72 to 99. */
    private val today = 100L
    private val fourWeeks = 72L..99L
    private val twoWeeks = 86L..99L

    private fun eating(kcal: Double, days: Iterable<Long> = fourWeeks) = days.associateWith { kcal }

    /** A weighing a day that loses [perWeek] kg a week. */
    private fun losing(perWeek: Double, days: Iterable<Long> = 60L..100L) = days.map { Weighing(it, 90.0 - perWeek / 7 * (it - 60)) }

    /** A weighing a day of who uses [uses] kcal a day and eats [eats]. */
    private fun balanced(uses: Double, days: Iterable<Long> = 60L..100L, eats: (Long) -> Double): List<Weighing> =
        days.map { day -> Weighing(day, 90.0 + (60L until day).sumOf { eats(it) - uses } / 7700) }

    private fun basisOf(eaten: Map<Long, Double>, weighings: List<Weighing>, today: Long = this.today): TargetBasis =
        TargetAdvice.of(profile, eaten, weighings, today).basis

    private fun adviceFor(target: Int, eaten: Map<Long, Double>, weighings: List<Weighing>, profile: Profile = this.profile, today: Long = this.today) =
        TargetAdvice.of(profile.copy(kcalOverride = target), eaten, weighings, today)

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

    /** Taking one suggestion after the other on the same evening: the weeks they go by stay the same. */
    @Test
    fun theSameWeeksNeverLeadPastWhatTheyMeasured() {
        fun steps(target: Int, eaten: Double, loss: Double) = generateSequence(target) { suggested(it, eating(eaten), losing(loss)) }.drop(1).take(10).toList()

        assertEquals(listOf(2350), steps(2600, 2600.0, 0.0), "a lower target waits until the diary shows it is followed")
        assertEquals(listOf(2050, 2300), steps(1800, 1800.0, 1.0), "up to the 2350 that fits, within a hundred")
        // Two weeks of eating the lower target later the next step comes, as far as those two weeks allow.
        assertEquals(2100, suggested(2350, eating(2600.0, 72L..85L) + eating(2350.0, twoWeeks), balanced(uses = 2600.0) { if (it < 86) 2600.0 else 2350.0 }))
    }

    // --- What the words go by (issue 817)

    @Test
    fun aStepSaysWhatFitsAndWhatHoldsItBack() {
        fun step(target: Int, eaten: Double, loss: Double) =
            assertNotNull(adviceFor(target, eating(eaten), losing(loss)).suggestion).let { Triple(it.suggestedKcal, it.fittingKcal, it.eatenLatelyKcal) }

        // They use 1780, so 1500 (the minimum, as 1230 is asked) fits.
        assertEquals(Triple(1750, 1500, null), step(2000, 2000.0, -0.2), "a whole step")
        // They use 2150, so 1600 fits, and 2200 was eaten.
        assertEquals(Triple(1950, 1600, 2200), step(2100, 2200.0, -0.05), "no more than a step below what was eaten")
        assertEquals(Triple(2000, null, null), step(2100, 2000.0, 0.5), "what fits")
        assertEquals(Triple(2250, 2350, null), step(2000, 1800.0, 1.0), "a step up")
    }

    @Test
    fun aLowerTargetThatWaitsSaysWhy() {
        // Used 2150 with 2200 eaten: 1600 fits, and at 1950 no lower one is suggested.
        fun wait(setOn: Long?, eatenSince: Double = 2200.0): TargetWait? {
            val eaten = eating(2200.0) + eating(eatenSince, (setOn ?: today) + 1 until today)
            val advice = TargetAdvice.of(profile.copy(kcalOverride = 1950), eaten, balanced(2150.0) { eaten[it] ?: 2200.0 }, today, setOn)
            assertNull(advice.suggestion)
            return advice.basis.wait
        }
        assertEquals(TargetWait.EATING_MORE, wait(null), "not known to be new")
        assertEquals(TargetWait.NOT_IN_DIARY_YET, wait(today), "set today")
        assertEquals(TargetWait.NOT_IN_DIARY_YET, wait(today - 3, eatenSince = 1950.0), "followed since, not yet on average")
        assertEquals(TargetWait.EATING_MORE, wait(today - 3, eatenSince = 2200.0), "not followed since")
        assertEquals(TargetWait.EATING_MORE, wait(today - 14), "two weeks on, all that was measured is after it")
        assertNull(adviceFor(2000, eating(2000.0), losing(0.5)).basis.wait, "a target that fits waits for nothing")
    }

    @Test
    fun theMinimumIsNamedWhenTheGoalAsksForLess() {
        assertEquals(1500, adviceFor(1500, eating(1500.0), losing(0.0)).basis.minimumKcal)
        assertNull(adviceFor(2000, eating(2000.0), losing(0.5)).basis.minimumKcal)
    }

    /** A target of one's own can be set below the lowest advised one, further than one change is (issue 822). */
    @Test
    fun aTargetBelowTheMinimumGoesToItAtOnceAndCallsItTheLowest() {
        fun said(eaten: Double, loss: Double) = adviceFor(1200, eating(eaten), losing(loss)).let {
            assertEquals(1500, it.suggestion?.suggestedKcal)
            it.suggestion?.fittingKcal to it.basis.minimumKcal
        }
        // They use 1800, so less than the minimum is asked.
        assertEquals(null to 1500, said(1800.0, 0.0), "the minimum is what fits")
        // They use 2550, so 2000 fits: 1500 is no step "of at most 250", but the lowest there is.
        assertEquals(null to 1500, said(2000.0, 0.5), "a higher target fits")
    }

    /** From 1000, the lowest that can be set, a whole step already passes the 1200 of a woman: it stays a step. */
    @Test
    fun aWomansTargetBelowTheMinimumNeverGoesUpByMoreThanAStep() {
        val woman = profile.copy(sex = Sex.FEMALE)
        val advice = adviceFor(1000, eating(2000.0), losing(0.5), woman)
        assertEquals(1250 to 2000, advice.suggestion?.let { it.suggestedKcal to it.fittingKcal })
        assertNull(advice.basis.minimumKcal)
    }

    // --- A target below the lowest advised one (issue 824)

    /** Two weeks of weighings without loss that jump too much to tell a few hundred kcal apart. */
    private val jumpingFlat = (86L..100L).map { Weighing(it, 90.0 + if (it % 2 == 0L) 1.2 else -1.2) }

    /** However small the change: nothing was measured that it rests on. */
    @Test
    fun aTargetJustBelowTheMinimumIsSentToItAtOnce() {
        // They use 1500, so less than the minimum is asked, and 1450 is nearer to that than 1500 is.
        val advice = adviceFor(1450, eating(1500.0), losing(0.0))
        assertEquals(1450 to 1500, advice.toMinimum?.let { it.currentKcal to it.suggestedKcal })
        assertNull(advice.suggestion, "nothing for an older app to say fits the goal better")
    }

    @Test
    fun aTargetBelowTheMinimumIsSentToItWhenTheMeasurementIsUnsure() {
        // By these 2000 fits, which would back the way up if it were sure.
        val advice = adviceFor(1200, eating(2550.0), jumpingFlat)
        assertTrue(advice.basis.unsure)
        assertEquals(1500, advice.toMinimum?.suggestedKcal)
        assertNull(advice.suggestion)
        assertNull(advice.basis.wait)
    }

    /** A sure measurement backs the step only when the goal asks for something nearer to it than to the target in use. */
    @Test
    fun aMinimumThatFitsBetterIsTheSuggestionItself() {
        fun ways(eaten: Double, loss: Double) = adviceFor(1200, eating(eaten), losing(loss)).let { it.suggestion?.suggestedKcal to it.toMinimum?.suggestedKcal }
        assertEquals(1500 to null, ways(2000.0, 0.5), "a higher target fits")
        // They use 1800, so 1250 is asked: 1500 is further from that than 1200.
        assertEquals(1500 to 1500, ways(1800.0, 0.0))
    }

    @Test
    fun aTargetAtOrAboveTheMinimumHasNoWayUpToIt() {
        assertNull(adviceFor(1500, eating(1500.0), losing(0.0)).toMinimum)
        assertNull(adviceFor(2000, eating(2300.0), losing(0.0)).toMinimum)
        assertNull(adviceFor(1450, eating(2000.0, 91L..99L), losing(0.0)).toMinimum, "too little logged for any advice")
        // Who eats well above a target under it: up to it all the same.
        assertEquals(1500, adviceFor(1450, eating(2300.0), jumpingFlat).toMinimum?.suggestedKcal)
    }

    // --- After the target moved (issue 826)

    /**
     * The seen case, down: 2100 kcal eaten a day with a flat weight and a target of 2170. And up: 1800 eaten, losing a kg
     * a week, with that as the target. Both suggest a step, and from the same weeks another one after it.
     */
    private inner class Accepted(val first: Int, val eatenBefore: Double, val loss: Double) {
        /**
         * The advice with [first] accepted [daysAgo] days ago and eaten since, as far as those days are logged. Without
         * [moveKnown] it is the same weeks with no day the target moved on, so nothing waits.
         */
        fun after(
            daysAgo: Int, notLogged: Set<Long> = emptySet(), eatenSince: Double = first.toDouble(), moveKnown: Boolean = true,
        ): TargetAdvice.Advice {
            val movedOn = today - daysAgo
            val eaten = eating(eatenBefore, 72L..movedOn) + eating(eatenSince, movedOn + 1..today) - notLogged
            return TargetAdvice.of(profile.copy(kcalOverride = first), eaten, losing(loss), today, movedOn.takeIf { moveKnown })
        }

        /** That the step the same weeks give without a move is suggested, [daysAgo] days after it. */
        fun assertNotWaiting(daysAgo: Int, notLogged: Set<Long> = emptySet(), case: String) {
            val unwaited = assertNotNull(after(daysAgo, notLogged, moveKnown = false).suggestion, case)
            assertEquals(unwaited, after(daysAgo, notLogged).suggestion, case)
        }
    }

    private val down = Accepted(first = 1950, eatenBefore = 2100.0, loss = 0.0)
    private val up = Accepted(first = 2050, eatenBefore = 1800.0, loss = 1.0)

    private fun assertWaits(advice: TargetAdvice.Advice, case: String) {
        assertNull(advice.suggestion, case)
        assertEquals(TargetWait.NOT_IN_DIARY_YET, advice.basis.wait, case)
    }

    @Test
    fun noSecondStepRightAfterAccepting() {
        assertEquals(1950, suggested(2170, eating(2100.0), losing(0.0)))
        assertEquals(2050, suggested(1800, eating(1800.0), losing(1.0)))
        // Without a day it moved on, the same weeks give the next step at once, as before.
        assertEquals(1850, suggested(1950, eating(2100.0), losing(0.0)))
        assertEquals(2300, suggested(2050, eating(1800.0), losing(1.0)))
        assertWaits(down.after(daysAgo = 0), "down")
        assertWaits(up.after(daysAgo = 0), "up")
    }

    @Test
    fun theNextStepTakesSevenFullDaysAfterTheMove() {
        for (accepted in listOf(down, up)) {
            // The day it moved and today do not count: eight days ago leaves seven full ones.
            assertWaits(accepted.after(daysAgo = 7), "six full days to ${accepted.first}")
            accepted.assertNotWaiting(daysAgo = 8, case = "seven full days")
            assertWaits(accepted.after(daysAgo = 8, notLogged = setOf(today - 3)), "a day of them not logged")
        }
    }

    /** An advice takes ten full days of the last fourteen, so two weeks on there are always seven since the move. */
    @Test
    fun twoWeeksAfterTheMoveNothingWaitsForIt() {
        for (accepted in listOf(down, up)) {
            accepted.assertNotWaiting(daysAgo = 14, notLogged = (today - 13..today - 10).toSet(), case = "nine full days since")
            val fewer = accepted.after(daysAgo = 14, notLogged = (today - 13..today - 7).toSet()).basis
            assertTrue(fewer.foodMissing && fewer.wait == null, "six since: too few for any advice")
        }
    }

    @Test
    fun whoAteMoreSinceTheMoveIsToldThatWhenALowerTargetWaits() {
        assertEquals(TargetWait.EATING_MORE, down.after(daysAgo = 4, eatenSince = 2150.0).basis.wait)
        // Its words are about lowering the target, which a raise that waits is not about.
        assertWaits(up.after(daysAgo = 4, eatenSince = 2300.0), "a raise")
    }

    @Test
    fun aTargetThatFitsOrAnUnsureMeasurementIsSaidAsAlways() {
        val fits = TargetAdvice.of(profile.copy(kcalOverride = 2000), eating(2000.0), losing(0.5), today, today)
        assertEquals(null to false, fits.basis.wait to fits.basis.unsure)
        val unsure = TargetAdvice.of(profile.copy(kcalOverride = 2250), eating(2000.0), losing(0.5, 87L..99L step 2), today, today)
        assertEquals(null to true, unsure.basis.wait to unsure.basis.unsure)
    }

    @Test
    fun aTargetBelowTheMinimumGoesUpToItWithoutWaiting() {
        fun advice(target: Int, profile: Profile) =
            TargetAdvice.of(profile.copy(kcalOverride = target), eating(2000.0), losing(0.5), today, today)
        assertEquals(1500, advice(1200, profile).suggestion?.suggestedKcal)
        // A step from 1000 would pass a woman's 1200: what does not wait is only the way to the minimum.
        val woman = advice(1000, profile.copy(sex = Sex.FEMALE))
        assertEquals(1200 to null, woman.suggestion?.suggestedKcal to woman.suggestion?.fittingKcal)
        assertEquals(1200, woman.basis.minimumKcal)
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

    // --- What the weight did, and over how many weeks

    @Test
    fun theRateNeedsWeighingsAcrossTheTwoWeeks() {
        fun loss(weighings: List<Weighing>) = TargetAdvice.lossPerWeek(weighings, today)
        assertNull(loss(emptyList()))
        assertNull(loss(losing(0.5, 90L..100L)), "starting later than the fourth day")
        assertNotNull(loss(losing(0.5, 89L..100L)))
        assertNull(loss(losing(0.5, listOf(86L, 87L, 88L, 89L, 98L, 99L))), "six say little")
        assertEquals(0.5, loss(losing(0.5, 87L..99L step 2))!!, 1e-9, "every other day, off the edges")
        assertEquals(0.5, loss(losing(0.0, 60L..85L) + losing(0.5, 86L..100L))!!, 1e-9, "older weighings have no say")
    }

    /** What the card says must add up: what was eaten and what the weight lost, over the same weeks, make what is used. */
    @Test
    fun whatWasEatenAndLostGivesWhatIsUsed() {
        val uneven = fourWeeks.associateWith { 1800.0 + 100 * (it % 7) } - setOf(75L, 83L, 90L, 91L)
        for ((eaten, weeks) in listOf(uneven to 4, uneven.filterKeys { it >= 79 } to 3, uneven.filterKeys { it >= 86 } to 2)) {
            val basis = basisOf(eaten, losing(0.3).map { it.copy(kg = it.kg + if (it.day % 2 == 0L) 0.4 else -0.4) })
            assertEquals(weeks, basis.weeks)
            assertEquals(basis.usedKcal!!.toDouble(), basis.eatenKcal!! + basis.lossKgPerWeek!! * 1100, 1.0)
        }
    }

    @Test
    fun olderWeeksCountOnlyWhenTheyWereTrackedAsWell() {
        fun weeks(eaten: Map<Long, Double>, weighings: List<Weighing> = losing(0.5)) = basisOf(eaten, weighings).weeks
        val all = eating(2000.0)
        assertEquals(4, weeks(all))
        assertEquals(4, weeks(all - setOf(73L, 76L, 79L, 82L)), "ten of the fourteen before")
        assertEquals(3, weeks(all - setOf(72L, 73L, 75L, 76L, 78L)), "nine of the fourteen, but all of the seven before")
        assertEquals(2, weeks(all - setOf(73L, 75L, 80L, 82L, 84L)), "nine of the fourteen and four of the seven before")
        assertEquals(2, weeks(all - (82L..85L)), "a pause of four days")
        assertEquals(4, weeks(all - (83L..85L)), "one of three")
        assertEquals(2, weeks(all + (80L..84L).associateWith { 900.0 }), "days logged by half are not logged")
        assertEquals(2, weeks(all, losing(0.5, 86L..100L)), "without weighings before")
        assertEquals(3, weeks(all, losing(0.5, 78L..100L)))
        assertEquals(2, weeks(all, losing(0.5, 60L..80L) + losing(0.5, 86L..100L)), "a pause in the weighings")
    }

    /** Eating less makes the weight go down faster: that is no change in what is used, with the days before logged or not. */
    @Test
    fun aChangeInWhatIsEatenIsNotTakenForAChangeInWhatIsUsed() {
        for (before in listOf(1950.0, 2200.0, 2500.0, 2800.0)) {
            val weighings = balanced(uses = 2500.0) { if (it < 86) before else 1950.0 }
            val logged = adviceFor(1950, eating(before, 72L..85L) + eating(1950.0, twoWeeks), weighings)
            assertEquals(4 to 2500, logged.basis.weeks to logged.basis.usedKcal)
            assertEquals(((before + 1950) / 2).toInt(), logged.basis.eatenKcal)
            val notLogged = adviceFor(1950, eating(1950.0, twoWeeks), weighings)
            assertEquals(2 to 2500, notLogged.basis.weeks to notLogged.basis.usedKcal)
            assertEquals(1950, notLogged.basis.eatenKcal)
            assertEquals(listOf(null, null), listOf(logged.suggestion, notLogged.suggestion), "after $before")
        }
    }

    /** What a day not logged was is guessed from the days around it, not from the whole period, which here has two halves. */
    @Test
    fun aDayNotLoggedCountsAsTheDaysAroundIt() {
        val eaten = eating(2800.0, 72L..85L) + eating(1950.0, twoWeeks)
        val weighings = balanced(uses = 2500.0) { if (it < 86) 2800.0 else 1950.0 }
        assertEquals(2500, basisOf(eaten - setOf(74L, 76L, 95L, 97L), weighings).usedKcal)
    }

    // --- How sure the measurement is

    /** Weighings on a perfect line are luck, not certainty: with few of them the margin stays wide. */
    @Test
    fun aPerfectLineIsNotCertain() {
        val few = losing(0.5, 87L..99L step 2)
        assertTrue(basisOf(eating(2000.0), losing(0.5)).marginKcal!! in 60..100)
        assertTrue(basisOf(eating(2000.0), few).marginKcal!! > 250, "seven weighings")

        val advice = adviceFor(2250, eating(2000.0), few)
        assertNull(advice.suggestion, "250 off, which seven weighings cannot tell")
        assertTrue(advice.basis.unsure)
        assertEquals(2000, suggested(2250, eating(2000.0), losing(0.5)), "four weeks of them can")
    }

    @Test
    fun theMarginFollowsTheScatterOfTheWeighingsAndTheDaysNotLogged() {
        fun jumping(kg: Double) = losing(0.5).map { it.copy(kg = it.kg + if (it.day % 2 == 0L) kg else -kg) }
        val calm = basisOf(eating(2000.0), jumping(0.3)).marginKcal!!
        val wild = basisOf(eating(2000.0), jumping(0.9)).marginKcal!!
        assertEquals(3.0, wild.toDouble() / calm, 0.05)

        val gaps = setOf(76L, 82L, 88L, 94L)
        val uneven = fourWeeks.associateWith { if (it % 2 == 0L) 1500.0 else 2500.0 }
        assertEquals(calm, basisOf(eating(2000.0) - gaps, jumping(0.3)).marginKcal, "who eats the same each day leaves nothing to guess")
        assertTrue(basisOf(uneven - gaps, losing(0.5)).marginKcal!! > basisOf(uneven, losing(0.5)).marginKcal!! + 20, "who does not, does")
    }

    @Test
    fun aTargetThatFitsIsNotCalledUnsure() {
        assertEquals(false, adviceFor(2040, eating(2000.0), losing(0.5)).basis.unsure)
        // Two weeks of weighing by who jumps a lot: a whole step could hide in the margin, so nothing is said to fit.
        val jumping = losing(0.5, 86L..100L).map { it.copy(kg = it.kg + if (it.day % 2 == 0L) 0.6 else -0.6) }
        assertTrue(adviceFor(2040, eating(2000.0), jumping).let { it.suggestion == null && it.basis.unsure })
    }
}
