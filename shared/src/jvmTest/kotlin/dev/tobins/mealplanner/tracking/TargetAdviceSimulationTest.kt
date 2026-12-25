package dev.tobins.mealplanner.tracking

import dev.tobins.mealplanner.api.ActivityLevel
import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.Sex
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * What the advice on the calorie target does to hundreds of made-up people (issue 800): how often a right target is called
 * wrong and a wrong one is found. On the JVM only: they take seconds, and a test in the browser may take two. The rule's
 * own arithmetic is in `TargetAdviceTest`, which the browser runs too.
 */
class TargetAdviceSimulationTest {
    private val profile = Profile(90.0, 180.0, 30, Sex.MALE, ActivityLevel.LIGHT, goalKgPerWeek = 0.5)

    /**
     * A made-up person: what they [eats] and [uses] on each day, give or take 200 kcal, which days they logged (nine in ten,
     * from day [logsFrom] on), and their weight each morning, which jumps by [noiseKg] with the water in the body (one
     * standard deviation).
     */
    private inner class Person(
        random: Random, days: Int, noiseKg: Double, logsFrom: Int = 0, uses: (Int) -> Double = { 2500.0 }, eats: Person.(Int) -> Double,
    ) {
        private val eaten = HashMap<Long, Double>()
        private val weighings = mutableListOf<Weighing>()

        init {
            var kg = 90.0
            for (day in 0..days) {
                weighings += Weighing(day.toLong(), ((kg + noiseKg * gaussian(random)) * 10).roundToInt() / 10.0)
                val kcal = eats(day) + 200 * gaussian(random)
                if (random.nextDouble() < 0.9 && day >= logsFrom) eaten[day.toLong()] = kcal
                kg += (kcal - uses(day)) / 7700
            }
        }

        /** The change suggested to them on the morning of [day] with [target] in use, moved on day [movedOn]; 0 for none. */
        fun change(day: Int, target: Int, movedOn: Int? = null): Int {
            val advice = TargetAdvice.of(
                profile.copy(kcalOverride = target), eaten, weighings.filter { it.day <= day }, day.toLong(), movedOn?.toLong(),
            )
            return advice.suggestion?.suggestedKcal?.minus(target) ?: 0
        }

        /** How many days after [day] and before [until] they logged. */
        fun loggedBetween(day: Int, until: Int): Int = eaten.keys.count { it > day && it < until }

        private fun gaussian(random: Random): Double {
            var sum = -6.0
            repeat(12) { sum += random.nextDouble() }
            return sum
        }
    }

    /** [PEOPLE] of them for each noise, the same ones every time. */
    private fun forEachNoise(make: (Random, Double) -> Person, check: (List<Person>, String) -> Unit) {
        for (noiseKg in listOf(0.3, 0.5, 1.0)) check(Random(800).let { random -> List(PEOPLE) { make(random, noiseKg) } }, "$noiseKg kg of noise")
    }

    private fun share(people: List<Person>, holds: (Person) -> Boolean) = people.count(holds) / PEOPLE.toDouble()

    private fun assertFewToldWrong(people: List<Person>, days: List<Int>, case: String, most: Double = 0.15) {
        for (day in days) {
            val told = share(people) { it.change(day, target = 1950) != 0 }
            assertTrue(told <= most, "$told told wrong on day $day, $case")
        }
    }

    /**
     * Who uses 2500 kcal and wants to lose half a kg a week needs 1950. Eating that with it as the target, few are told
     * otherwise on any one day: after the first two weeks, three, four or eight, however much their weight jumps.
     */
    @Test
    fun aRightTargetIsRarelyCalledWrong() = forEachNoise({ random, noise -> Person(random, 56, noise) { 1950.0 } }) { people, noise ->
        assertFewToldWrong(people, listOf(14, 21, 28, 56), noise)
    }

    /** Nor are those who began to eat the right target on day 30, whatever they ate [before] and whether they logged it. */
    private fun assertFewToldWrongAfter(before: Double) {
        for (logsFrom in listOf(0, 30)) {
            forEachNoise({ random, noise -> Person(random, 65, noise, logsFrom) { if (it < 30) before else 1950.0 } }) { people, noise ->
                assertFewToldWrong(people, listOf(44, 47, 51, 58, 65), "after $before logged from day $logsFrom, $noise")
            }
        }
    }

    @Test
    fun whoJustTookALowerTargetIsRarelyToldAnother() = assertFewToldWrongAfter(2200.0)

    @Test
    fun whoJustBeganToLoseWeightIsRarelyToldAnother() = assertFewToldWrongAfter(2500.0)

    @Test
    fun whoJustStoppedGainingIsRarelyToldAnother() = assertFewToldWrongAfter(2800.0)

    /**
     * What four weeks cost: they run behind when the use itself changes, here by 100 kcal in that time, by about half of it. The
     * margin covers that but for the steadiest weights, of whom some 16 in a hundred are told another target instead of 6.
     */
    @Test
    fun aUseThatChangesSlowlyMovesTheAnswerLittle() {
        for (change in listOf(-100, 100)) {
            forEachNoise({ random, noise -> Person(random, 56, noise, uses = { 2500.0 - change * (56 - it) / 28.0 }) { 1950.0 } }) { people, noise ->
                assertFewToldWrong(people, listOf(56), "the use changing by $change, $noise", most = 0.2)
            }
        }
    }

    /** With [target], 350 kcal too high or too low, most are told so within four weeks, and hardly anyone the wrong way. */
    private fun assertMostToldRight(target: Int) = forEachNoise({ random, noise -> Person(random, 28, noise) { target.toDouble() } }) { people, noise ->
        val right = if (target > 1950) -1 else 1
        val changes = people.map { person -> (14..28).map { person.change(it, target) * right } }
        val found = changes.count { days -> days.any { it > 0 } } / PEOPLE.toDouble()
        val wrong = changes.count { days -> days.any { it < 0 } } / PEOPLE.toDouble()
        assertTrue(found > 0.6 && wrong < 0.05, "$found found and $wrong told the wrong way, from $target, $noise")
    }

    @Test
    fun aTargetFarTooHighIsFoundWithinFourWeeks() = assertMostToldRight(2300)

    @Test
    fun aTargetFarTooLowIsFoundWithinFourWeeks() = assertMostToldRight(1600)

    /**
     * Who takes every suggestion on the morning it is there, and eats it from then on, gets the next one only after seven
     * days of it in the diary, and is walked near the 1950 they need from a target far too high or too low (issue 826).
     */
    @Test
    fun whoAcceptsEverySuggestionGetsTheNextAfterAWeekOfIt() {
        for (start in listOf(2300, 1600)) {
            val targets = HashMap<Person, Int>()
            val moves = HashMap<Person, MutableList<Int>>()
            forEachNoise({ random, noise ->
                var target = start
                val movedOn = mutableListOf<Int>()
                Person(random, 56, noise) { day ->
                    val change = if (day >= 14) change(day, target, movedOn.lastOrNull()) else 0
                    if (change != 0) {
                        target += change
                        movedOn += day
                    }
                    targets[this] = target
                    target.toDouble()
                }.also { moves[it] = movedOn }
            }) { people, noise ->
                val soonest = people.flatMap { person -> moves.getValue(person).zipWithNext { last, next -> person.loggedBetween(last, next) } }.min()
                assertTrue(soonest >= 7, "another target after $soonest logged days, from $start, $noise")
                val near = share(people) { abs(targets.getValue(it) - 1950) <= 200 }
                assertTrue(near > 0.8, "$near ended near 1950, from $start, $noise")
            }
        }
    }

    private companion object {
        /** Enough to tell 5 told wrong in a hundred from 15. */
        const val PEOPLE = 1000
    }
}
