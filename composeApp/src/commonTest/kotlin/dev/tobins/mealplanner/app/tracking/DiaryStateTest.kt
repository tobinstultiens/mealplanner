package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.DailyTargets
import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.DiaryEntry
import dev.tobins.mealplanner.api.DiaryGroup
import dev.tobins.mealplanner.api.DiaryTotals
import dev.tobins.mealplanner.api.LoggedFood
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.app.ScreenMemory
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.ui.ChangeQueue
import dev.tobins.mealplanner.app.ui.Load
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the diary loads, sends and shows, and what its ring and bars say of a day, without drawing it. */
@OptIn(ExperimentalCoroutinesApi::class)
class DiaryStateTest {
    private val monday = "2026-11-16"
    private val wednesday = "2026-11-18"
    private val thursday = "2026-11-19"
    private val nextMonday = "2026-11-23"
    private val targets = DailyTargets(kcal = 1900, proteinG = 150, fibreG = 30, carbsG = 190, fatG = 60)

    private fun food(id: Long, time: String?, name: String, amount: Double, kcal: Double, protein: Double = 0.0, carbs: Double = 0.0, fat: Double = 0.0, fibre: Double = 0.0) =
        DiaryEntry(id, wednesday, time, "$amount g $name", kcal, protein, carbs, fat, fibre, LoggedFood(id + 100, name, amount, "g"))

    private val skyr = food(1, "07:30", "Skyr", 300.0, 189.0, 33.0, 12.0, 1.0)
    private val oats = food(2, "07:30", "Oats", 40.0, 148.0, 5.0, 24.0, 3.0, 4.0)
    private val bread = food(3, "12:30", "Bread", 70.0, 168.0, 6.0, 30.0, 2.0, 5.0)
    private val typed = DiaryEntry(4, wednesday, "15:30", "Cake at the office", kcal = 300.0)
    private val oldEntry = DiaryEntry(5, wednesday, null, "Lunch before times", kcal = 100.0, proteinG = 4.0)

    /** The day [entries] make, as the server answers it: by time, with what they add up to. */
    private fun dayOf(date: String, entries: List<DiaryEntry>, targets: DailyTargets? = this.targets): DiaryDay {
        val timed = entries.filter { it.time != null }.groupBy { it.time!! }.entries.sortedBy { it.key }
        return DiaryDay(
            date, targets, entries.filter { it.time == null },
            timed.map { DiaryGroup(it.key.filter(Char::isDigit).toLong(), it.key, it.value) },
            DiaryTotals(
                entries.sumOf { it.kcal ?: 0.0 }, entries.sumOf { it.proteinG ?: 0.0 }, entries.sumOf { it.carbsG ?: 0.0 },
                entries.sumOf { it.fatG ?: 0.0 }, entries.sumOf { it.fibreG ?: 0.0 },
            ),
        )
    }

    /** A server holding the entries of Wednesday, which changes them as the real one does and answers the day. */
    private class FakeServer(var entries: List<DiaryEntry>, val build: (String, List<DiaryEntry>) -> DiaryDay) : DiaryServer {
        val asked = mutableListOf<String>()

        /** How long a call takes to answer, in ms. */
        var latency = 100L

        /** The calls, by name, that fail with this; the others go on answering. */
        val failing = mutableMapOf<String, Exception>()

        /** The days that other dates hold, by date. */
        val otherDays = mutableMapOf<String, List<DiaryEntry>>()

        private suspend fun call(name: String) {
            asked += name
            delay(latency)
            failing[name]?.let { throw it }
        }

        override suspend fun day(date: String): DiaryDay {
            call("day $date")
            return build(date, if (date == "2026-11-18") entries else otherDays[date].orEmpty())
        }

        override suspend fun changeTime(id: Long, time: String): DiaryDay {
            call("time $id $time")
            entries = entries.map { if (it.id == id) it.copy(time = time) else it }
            return build("2026-11-18", entries)
        }

        override suspend fun changeAmount(id: Long, food: MealFoodInput): DiaryDay {
            call("amount $id ${food.amount} ${food.unit}")
            entries = entries.map {
                val old = it.food
                if (it.id != id || old == null) it else {
                    val scale = food.amount / old.amount
                    it.copy(food = old.copy(amount = food.amount), kcal = it.kcal?.times(scale), proteinG = it.proteinG?.times(scale))
                }
            }
            return build("2026-11-18", entries)
        }

        override suspend fun remove(id: Long): DiaryDay {
            call("remove $id")
            entries = entries.filterNot { it.id == id }
            return build("2026-11-18", entries)
        }
    }

    private class Screen(val server: FakeServer, val state: DiaryState, val said: List<String>, val memory: ScreenMemory)

    private fun TestScope.screen(server: FakeServer, memory: ScreenMemory = ScreenMemory(), place: DiaryState.Place = DiaryState.start(wednesday)): Screen {
        val said = mutableListOf<String>()
        return Screen(server, DiaryState(server, this, ChangeQueue(this), memory, { said += it; delay(4000) }, place), said, memory)
    }

    private fun server(vararg entries: DiaryEntry) = FakeServer(entries.toList(), ::dayOf)

    private fun DiaryState.shown() = (day as Load.Ready).value

    // --- The ring and the bars

    @Test
    fun theRingSaysTheKcalLeftOfTheTarget() = runTest {
        val screen = screen(server(skyr, oats, bread))
        screen.state.refresh()

        val numbers = screen.state.numbers!!
        assertEquals(505, numbers.eaten)
        assertEquals(1900, numbers.target)
        assertEquals(1395, numbers.left)
        assertEquals(false, numbers.over)
        assertEquals(505f / 1900f, numbers.ring)
    }

    @Test
    fun overTheTargetTheRingIsFullAndSaysHowMuchOver() = runTest {
        val screen = screen(server(skyr, bread, typed.copy(kcal = 1800.0)))
        screen.state.refresh()

        val numbers = screen.state.numbers!!
        assertEquals(2157, numbers.eaten)
        assertEquals(-257, numbers.left)
        assertTrue(numbers.over)
        assertEquals(1f, numbers.ring)
    }

    @Test
    fun theFourBarsHoldTheGramsEatenAgainstTheirTargets() = runTest {
        val screen = screen(server(skyr, oats, bread))
        screen.state.refresh()

        val bars = screen.state.numbers!!.bars
        assertEquals(listOf(Nutrient.PROTEIN, Nutrient.FIBRE, Nutrient.CARBS, Nutrient.FAT), bars.map { it.nutrient })
        assertEquals(listOf(44, 9, 66, 6), bars.map { it.eaten })
        assertEquals(listOf(150, 30, 190, 60), bars.map { it.target })
        assertEquals(44f / 150f, bars[0].fraction)
        assertEquals(9f / 30f, bars[1].fraction)
    }

    @Test
    fun aBarOverItsTargetIsFullAndOneWithoutATargetIsEmpty() = runTest {
        val noCarbs = targets.copy(proteinG = 20, carbsG = null, fatG = null)
        val screen = screen(FakeServer(listOf(skyr, oats, bread)) { date, entries -> dayOf(date, entries, noCarbs) })
        screen.state.refresh()

        val bars = screen.state.numbers!!.bars
        assertEquals(1f, bars[0].fraction, "44 g of protein against 20")
        assertNull(bars[2].target)
        assertEquals(66, bars[2].eaten)
        assertEquals(0f, bars[2].fraction)
        assertEquals(0f, bars[3].fraction)
    }

    @Test
    fun withoutATargetThereIsNothingLeftToSayAndTheRingIsEmpty() = runTest {
        val screen = screen(FakeServer(listOf(skyr)) { date, entries -> dayOf(date, entries, targets = null) })
        screen.state.refresh()

        val numbers = screen.state.numbers!!
        assertEquals(189, numbers.eaten)
        assertNull(numbers.left)
        assertEquals(false, numbers.over)
        assertEquals(0f, numbers.ring)
    }

    @Test
    fun anEntryThatDoesNotKnowANumberAddsNothingToItsGroup() {
        val unknown = DiaryEntry(9, wednesday, "10:00", "Mystery", kcal = null)
        assertEquals(337, listOf(skyr, oats, unknown).kcalSum())
        assertEquals(38, listOf(skyr, oats, unknown).proteinSum())
        assertEquals(0, listOf(unknown).kcalSum())
    }

    // --- Loading

    @Test
    fun aDayLoadsAndIsKeptForTheScreenThatComesBack() = runTest {
        val screen = screen(server(skyr, bread))
        assertEquals(Load.Loading, screen.state.day)

        screen.state.refresh()

        assertEquals(listOf("07:30", "12:30"), screen.state.shown().groups.map { it.time })
        assertEquals(listOf("day $wednesday"), screen.server.asked)
        val back = screen(screen.server, screen.memory)
        assertEquals(listOf("07:30", "12:30"), back.state.shown().groups.map { it.time })
    }

    @Test
    fun anEntryWithoutATimeIsInTheDaysUntimedEntries() = runTest {
        val screen = screen(server(skyr, oldEntry))
        screen.state.refresh()

        assertEquals(listOf(oldEntry), screen.state.shown().untimed)
        assertEquals(listOf(skyr), screen.state.shown().groups.single().entries)
    }

    @Test
    fun aDayThatCannotBeLoadedAtAllIsShownAsFailed() = runTest {
        val server = server(skyr).apply { failing["day $wednesday"] = AppError("Set up your profile first.") }
        val screen = screen(server)

        screen.state.refresh()

        assertEquals(Load.Failed("Set up your profile first."), screen.state.day)
        assertNull(screen.state.numbers)
    }

    @Test
    fun aFailedRefreshKeepsTheDayShownAndSaysSoBesideIt() = runTest {
        val server = server(skyr)
        val screen = screen(server)
        screen.state.refresh()
        server.failing["day $wednesday"] = IOException("Unable to resolve host")

        screen.state.refresh()

        assertEquals(listOf(skyr), screen.state.shown().groups.single().entries)
        assertTrue(screen.state.loaded.refreshFailed)
        assertTrue(screen.said.isEmpty(), "the line at the bottom says it, not a snackbar")
    }

    // --- The week

    @Test
    fun theStripHoldsTheSevenDaysOfTheWeekFromMonday() = runTest {
        val screen = screen(server(skyr))

        assertEquals((16..22).map { "2026-11-$it" }, screen.state.week)
        screen.state.show(nextMonday)
        assertEquals((23..29).map { "2026-11-$it" }, screen.state.week)
    }

    @Test
    fun eachDaysBarIsItsKcalAgainstTheTargetAndEmptyWhereUnknown() = runTest {
        val server = server(skyr, oats, bread).apply {
            otherDays[monday] = listOf(food(10, "08:00", "Big", 100.0, 1900.0))
            otherDays["2026-11-17"] = listOf(food(11, "08:00", "Huge", 100.0, 2500.0))
            failing["day 2026-11-20"] = IOException("Unable to resolve host")
        }
        val screen = screen(server)
        screen.state.refresh()
        assertEquals(0f, screen.state.dayFill(monday), "not asked yet")

        screen.state.refreshWeek()

        assertEquals(1f, screen.state.dayFill(monday))
        assertEquals(1f, screen.state.dayFill("2026-11-17"), "over the target the bar is full")
        assertEquals(505f / 1900f, screen.state.dayFill(wednesday))
        assertEquals(0f, screen.state.dayFill(thursday), "a day with nothing logged")
        assertEquals(0f, screen.state.dayFill("2026-11-20"), "a day that could not be had")
        assertEquals(6, server.asked.count { it.startsWith("day ") && it != "day $wednesday" })
    }

    @Test
    fun tappingAnotherDayShowsItsOwnLoadAndKeepsWhatTheStripKnewOfTheLeftOne() = runTest {
        val server = server(skyr, oats, bread).apply { otherDays[thursday] = listOf(food(10, "08:00", "Big", 100.0, 950.0)) }
        val screen = screen(server)
        screen.state.refresh()

        screen.state.show(thursday)

        assertEquals(thursday, screen.state.date)
        assertEquals(Load.Loading, screen.state.day, "nothing is known of that day yet")
        screen.state.refresh()
        assertEquals(950, screen.state.numbers!!.eaten)
        assertEquals(505f / 1900f, screen.state.dayFill(wednesday), "the day left is still in the strip")
        assertEquals(listOf("day $wednesday", "day $thursday"), server.asked)
    }

    @Test
    fun theDayShownFollowsMidnightOnlyWhenItWasToday() = runTest {
        val screen = screen(server(skyr))
        assertTrue(screen.state.followToday(thursday))
        assertEquals(thursday, screen.state.date)
        assertEquals(thursday, screen.state.today)

        screen.state.show(monday)
        assertTrue(screen.state.followToday("2026-11-20"), "the day that is today moved on")
        assertEquals(monday, screen.state.date, "a day looked at on purpose stays")
        assertEquals("2026-11-20", screen.state.today)
    }

    // --- Changes

    @Test
    fun aChangedTimeMovesTheEntryToItsNewTime() = runTest {
        val screen = screen(server(skyr, oats, bread))
        screen.state.refresh()

        screen.state.edit(oats, "13:00", null)
        advanceUntilIdle()

        assertEquals(listOf("time 2 13:00"), screen.server.asked.drop(1))
        val groups = screen.state.shown().groups
        assertEquals(listOf("07:30", "12:30", "13:00"), groups.map { it.time })
        assertEquals(listOf(oats.copy(time = "13:00")), groups.last().entries)
        assertEquals(listOf(skyr), groups.first().entries)
        assertEquals(505, screen.state.numbers!!.eaten, "moving an entry leaves the totals as they were")
    }

    @Test
    fun theAnswerOfAChangeIsNotShownOnAnotherDayTappedMeanwhile() = runTest {
        val server = server(skyr, bread).apply { otherDays[thursday] = listOf(food(10, "08:00", "Big", 100.0, 950.0)) }
        val screen = screen(server)
        screen.state.refresh()

        // The removal is slow: Thursday is tapped and loaded before its answer, which is Wednesday's, arrives.
        server.latency = 1000
        screen.state.remove(bread)
        server.latency = 100
        screen.state.show(thursday)
        screen.state.refresh()
        advanceUntilIdle()

        assertEquals(thursday, screen.state.date)
        assertEquals(950, screen.state.numbers!!.eaten, "Thursday shows Thursday")
        assertEquals(listOf("08:00"), screen.state.shown().groups.map { it.time })
    }

    @Test
    fun anEntryWithoutATimeCanBeGivenOneAndLeavesTheUntimedOnes() = runTest {
        val screen = screen(server(skyr, oldEntry))
        screen.state.refresh()

        screen.state.edit(oldEntry, "09:15", null)
        advanceUntilIdle()

        assertTrue(screen.state.shown().untimed.isEmpty())
        assertEquals(listOf("07:30", "09:15"), screen.state.shown().groups.map { it.time })
    }

    @Test
    fun aRemovedEntryLeavesTheTotalsAndItsGroup() = runTest {
        val screen = screen(server(skyr, oats, bread))
        screen.state.refresh()

        screen.state.remove(bread)
        advanceUntilIdle()

        assertEquals(listOf("remove 3"), screen.server.asked.drop(1))
        assertEquals(listOf("07:30"), screen.state.shown().groups.map { it.time }, "a group goes with its last entry")
        val numbers = screen.state.numbers!!
        assertEquals(337, numbers.eaten)
        assertEquals(1563, numbers.left)
        assertEquals(listOf(38, 4, 36, 4), numbers.bars.map { it.eaten })
    }

    @Test
    fun aChangedAmountIsRecountedByTheServerAndShownInTheTotals() = runTest {
        val screen = screen(server(skyr, bread))
        screen.state.refresh()

        screen.state.edit(skyr, null, 150.0)
        advanceUntilIdle()

        assertEquals(listOf("amount 1 150.0 g"), screen.server.asked.drop(1))
        assertEquals(150.0, screen.state.shown().groups.first().entries.single().food!!.amount)
        assertEquals(263, screen.state.numbers!!.eaten, "189 / 2 + 168")
    }

    @Test
    fun aTimeAndAnAmountChangedTogetherAreBothSent() = runTest {
        val screen = screen(server(skyr, bread))
        screen.state.refresh()

        screen.state.edit(skyr, "08:00", 150.0)
        advanceUntilIdle()

        assertEquals(listOf("amount 1 150.0 g", "time 1 08:00"), screen.server.asked.drop(1))
        assertEquals(listOf("08:00", "12:30"), screen.state.shown().groups.map { it.time })
        assertEquals(150.0, screen.state.shown().groups.first().entries.single().food!!.amount)
    }

    @Test
    fun whatIsAsItWasIsNotSent() = runTest {
        val screen = screen(server(skyr, typed))
        screen.state.refresh()

        screen.state.edit(skyr, "07:30", 300.0)
        // A typed entry has no amount to change, whatever is asked.
        screen.state.edit(typed, "15:30", 2.0)
        advanceUntilIdle()

        assertEquals(listOf("day $wednesday"), screen.server.asked)
    }

    @Test
    fun aFailedChangeIsSaidAndTheDayIsLoadedAgain() = runTest {
        val server = server(skyr, bread).apply { failing["remove 3"] = AppError("No log entry with id 3") }
        val screen = screen(server)
        screen.state.refresh()
        val reloads = screen.state.reloads

        screen.state.remove(bread)
        advanceUntilIdle()

        assertEquals(listOf("No log entry with id 3."), screen.said)
        assertEquals(reloads + 1, screen.state.reloads)
        assertEquals(listOf("07:30", "12:30"), screen.state.shown().groups.map { it.time })
    }

    @Test
    fun aChangeThatGotNoAnswerInTimeAsksForTheDayBeforeItIsSaid() = runTest {
        val server = server(skyr, bread).apply { failing["time 1 08:00"] = HttpRequestTimeoutException("http://x", 30_000) }
        val screen = screen(server)
        screen.state.refresh()

        screen.state.edit(skyr, "08:00", null)
        advanceUntilIdle()

        // The day was asked for twice before saying so (the server may have made the change all the same).
        assertEquals(listOf("time 1 08:00", "day $wednesday", "day $wednesday"), screen.server.asked.drop(1))
        assertEquals(1, screen.said.size)
    }

    // --- The time as typed

    @Test
    fun aTimeIsReadAsHoursAndMinutes() {
        assertEquals("07:30", entryTime("7:30"))
        assertEquals("07:30", entryTime(" 07:30 "))
        assertEquals("23:59", entryTime("23:59"))
        assertEquals("00:00", entryTime("0:00"))
        for (bad in listOf("", "7", "24:00", "12:60", "12:5", "ab:cd", "1:2:3", "123:00", "-1:30")) assertNull(entryTime(bad), bad)
    }
}
