package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.Combo
import dev.tobins.mealplanner.api.ComboFromGroupInput
import dev.tobins.mealplanner.api.DailyTargets
import dev.tobins.mealplanner.api.DiaryCopied
import dev.tobins.mealplanner.api.DiaryCopyInput
import dev.tobins.mealplanner.api.DiaryRemoveInput
import dev.tobins.mealplanner.api.DiaryRemoved
import dev.tobins.mealplanner.api.DiaryRestoreInput
import dev.tobins.mealplanner.api.EntryPlaceInput
import dev.tobins.mealplanner.api.Portion
import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.DiaryEntry
import dev.tobins.mealplanner.api.DiaryGroup
import dev.tobins.mealplanner.api.DiaryTotals
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Food
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.LabelNutrition
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.LoggedFood
import dev.tobins.mealplanner.api.LogUsualInput
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.RecipePick
import dev.tobins.mealplanner.api.RecipeServing
import dev.tobins.mealplanner.api.UsualAround
import dev.tobins.mealplanner.api.UsualFood
import dev.tobins.mealplanner.api.UsualItem
import dev.tobins.mealplanner.api.UsualLogged
import dev.tobins.mealplanner.api.WeekPicks
import dev.tobins.mealplanner.app.ScreenMemory
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.ui.ChangeQueue
import dev.tobins.mealplanner.app.ui.Load
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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

        /** The account's ingredients. */
        var catalogue: List<Ingredient> = emptyList()

        override suspend fun ingredients(): List<Ingredient> {
            call("ingredients")
            return catalogue
        }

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

        /** The week's picks, which logging a serving takes one serving from. */
        var picks = WeekPicks("2026-11-16", emptyList())

        override suspend fun picks(week: String): WeekPicks {
            call("picks $week")
            return picks
        }

        /** What the server says is usual, and what was asked for it and logged from it. */
        var usual = UsualAround("16:00", emptyList())
        val usualAsked = mutableListOf<String>()
        val usualLogged = mutableListOf<LogUsualInput>()
        private var nextId = 800L

        override suspend fun usual(date: String, time: String): UsualAround {
            call("usual $date $time")
            usualAsked += "$date $time"
            return usual
        }

        override suspend fun logUsual(input: LogUsualInput): UsualLogged {
            call("logUsual ${input.date} ${input.time}")
            usualLogged += input
            // As the server does: one entry for each food in its amount, at the time asked, each counting what the food counts per gram.
            val created = input.foods.map { f ->
                DiaryEntry(nextId++, input.date, input.time, "${f.amount} ${f.unit}", f.amount * 2, food = LoggedFood(f.ingredientId, "Food ${f.ingredientId}", f.amount, f.unit))
            }
            entries = entries + created
            return UsualLogged(build(input.date, entries), created.map { it.id })
        }

        /** The ids of the entries a copy makes, as the server's: above every other. */
        private var nextCopy = 500L

        /** The combos made from a group, by id; one deleted is gone. */
        val combos = mutableMapOf<Long, String>()

        /** The entries of [date]: Wednesday's, or another day's. */
        private fun on(date: String) = if (date == "2026-11-18") entries else otherDays[date].orEmpty()

        private fun set(date: String, list: List<DiaryEntry>) {
            if (date == "2026-11-18") entries = list else otherDays[date] = list
        }

        override suspend fun copyMeal(groupId: Long, input: DiaryCopyInput): DiaryCopied {
            call("copyMeal $groupId ${input.date} ${input.time}")
            // As [dayOf] numbers them: a group's id is its time's digits, on Wednesday.
            return copied(input, entries.filter { it.time?.filter(Char::isDigit)?.toLong() == groupId })
        }

        override suspend fun copyEntry(id: Long, input: DiaryCopyInput): DiaryCopied {
            call("copyEntry $id ${input.date} ${input.time}")
            return copied(input, entries.filter { it.id == id })
        }

        private fun copied(input: DiaryCopyInput, from: List<DiaryEntry>): DiaryCopied {
            val made = from.map { it.copy(id = nextCopy++, date = input.date, time = input.time) }
            set(input.date, on(input.date) + made)
            return DiaryCopied(build(input.date, on(input.date)), made.map { it.id })
        }

        override suspend fun placeEntry(id: Long, input: EntryPlaceInput): DiaryDay {
            call("place $id ${input.date} ${input.time} ${input.groupId}")
            val (from, entry) = (listOf("2026-11-18") + otherDays.keys).firstNotNullOf { d -> on(d).firstOrNull { it.id == id }?.let { d to it } }
            set(from, on(from).filterNot { it.id == id })
            set(input.date, (on(input.date) + entry.copy(date = input.date, time = input.time)).sortedBy { it.id })
            return build(input.date, on(input.date))
        }

        override suspend fun removeEntries(input: DiaryRemoveInput): DiaryRemoved {
            call("remove ${input.entryIds.joinToString(",")}")
            val all = (listOf("2026-11-18") + otherDays.keys).flatMap { on(it) }
            val removed = all.filter { it.id in input.entryIds }
            (listOf("2026-11-18") + otherDays.keys).forEach { d -> set(d, on(d).filterNot { it.id in input.entryIds }) }
            // As the server: what it took is kept under a key of its own, which brings it back once.
            val key = removed.takeIf { it.isNotEmpty() }?.let { "key${kept.size + used.size}".also { k -> kept[k] = it } }
            return DiaryRemoved(build(input.date, on(input.date)), removed.map { it.id }, key)
        }

        /** What each removal took, by its key, until it is brought back; and the keys used. */
        val kept = mutableMapOf<String, List<DiaryEntry>>()
        private val used = mutableSetOf<String>()

        override suspend fun restoreEntries(input: DiaryRestoreInput): DiaryDay {
            val entries = kept.remove(input.key)
            call("restore ${entries.orEmpty().joinToString(",") { it.id.toString() }}")
            if (entries == null) throw AppError("Nothing to bring back: it was not removed just now")
            used += input.key
            entries.forEach { e -> set(e.date, (on(e.date) + e).sortedBy { it.id }) }
            val date = entries.first().date
            return build(date, on(date))
        }

        override suspend fun comboFromGroup(input: ComboFromGroupInput): Combo {
            call("combo ${input.groupId} ${input.name}")
            val id = 70L + combos.size
            combos[id] = input.name
            return Combo(id, input.name, emptyList())
        }

        override suspend fun deleteCombo(id: Long) {
            call("deleteCombo $id")
            combos.remove(id)
        }

        override suspend fun logPick(date: String, pickId: Long): DiaryDay {
            call("pick $date $pickId")
            val pick = picks.picks.first { it.id == pickId }
            picks = picks.copy(picks = picks.picks.map { if (it.id == pickId) it.copy(servingsEaten = it.servingsEaten + 1, servingsLeft = it.servingsLeft - 1) else it })
            val serving = pick.recipe
            entries = entries + DiaryEntry(900 + pickId, date, "18:00", "1 serving ${serving.title}", serving.kcal, serving.proteinG, serving.carbsG, serving.fatG, serving.fibreG)
            return build(date, entries)
        }
    }

    private class Screen(val server: FakeServer, val state: DiaryState, val said: List<String>, val memory: ScreenMemory)

    private fun TestScope.screen(server: FakeServer, memory: ScreenMemory = ScreenMemory(), place: DiaryState.Place = DiaryState.start(wednesday), clock: () -> String = { "16:20" }): Screen {
        val said = mutableListOf<String>()
        return Screen(server, DiaryState(server, this, ChangeQueue(this), memory, { said += it; delay(4000) }, place, clock = clock), said, memory)
    }

    private fun server(vararg entries: DiaryEntry) = FakeServer(entries.toList(), ::dayOf)

    private fun DiaryState.shown() = (day as Load.Ready).value

    // --- Edit food (issue 501)

    private val skyrFood = Ingredient(101, "Skyr", null, null, null, null, null, false, label = LabelNutrition(FoodBasis.PER_100_G, Nutrition(63.0, null, null, null, null, null, null, null)))
    private val oatsFromNevo = Ingredient(102, "Oats", Food(40, "Havermout", "Porridge oats", null, "Cereals", FoodBasis.PER_100_G, Nutrition(372.0, null, null, null, null, null, null, null)), null, null, null, null, false)

    @Test
    fun anEntryOffersEditFoodOnlyForAFoodOfTheAccountWithValuesOfItsOwn() = runTest {
        val server = server(skyr, oats, typed).apply { catalogue = listOf(skyrFood, oatsFromNevo) }
        val screen = screen(server)
        assertNull(screen.state.editableFood(skyr), "the ingredients are not loaded yet")

        screen.state.loadFoods()

        assertEquals(skyrFood, screen.state.editableFood(skyr))
        assertNull(screen.state.editableFood(oats), "a food counted by the shared catalogue is not the account's to change")
        assertNull(screen.state.editableFood(typed), "a typed entry has no food")
        assertNull(screen.state.editableFood(bread), "a food that is gone")
    }

    @Test
    fun anEntryLoggedBeforeTheFoodWasChangedKeepsItsNumbers() = runTest {
        val server = server(skyr).apply { catalogue = listOf(skyrFood) }
        val screen = screen(server)
        screen.state.refresh()
        screen.state.loadFoods()

        screen.state.foodChanged(skyrFood.copy(name = "Skyr plain", label = LabelNutrition(FoodBasis.PER_100_G, Nutrition(80.0, null, null, null, null, null, null, null))))
        advanceUntilIdle()
        screen.state.refresh()

        assertEquals(189.0, screen.state.shown().groups.single().entries.single().kcal, "the server counted it when it was logged")
        assertEquals("Skyr plain", screen.state.foodOf(101)?.name, "the next opening of the food shows what was saved")
        assertEquals(80.0, screen.state.editableFood(skyr)?.label?.per100?.kcal)
    }

    // --- What is usual around this hour (issue 522)

    private val apple = UsualItem(7, "Apple", 1.0, "piece")
    private val bar = UsualItem(8, "Protein bar", 55.0, "g")
    private val usualApple = UsualFood("Apple", false, listOf(apple), 78.0)
    private val usualSnack = UsualFood("Afternoon snack", true, listOf(apple, bar), 276.0)

    /** Lets the calls on their way answer (they take 100 ms), which is far less than the bar stays. */
    private fun TestScope.settle() {
        advanceTimeBy(1000)
        runCurrent()
    }

    private fun usualServer() = server(skyr).apply { usual = UsualAround("16:00", listOf(usualApple, usualSnack)) }

    @Test
    fun theUsualFoodsOfTodayAreAskedForAroundThePresentTimeAndShown() = runTest {
        val server = usualServer()
        val screen = screen(server)
        assertNull(screen.state.usual, "nothing before it is there")

        screen.state.refreshUsual()

        assertEquals(listOf("2026-11-18 16:20"), server.usualAsked)
        assertEquals(listOf("Apple", "Afternoon snack"), screen.state.usual?.usual?.map { it.name })
    }

    @Test
    fun whenTheHourTurnsWhileTheDiaryIsShownTheUsualFoodsOfTheNewHourAreAsked() = runTest {
        var now = "16:59"
        val server = usualServer()
        val screen = screen(server, clock = { now })
        screen.state.refreshUsual()
        assertFalse(screen.state.followHour(), "the same hour")

        now = "17:00"
        server.usual = UsualAround("17:00", listOf(usualApple))
        assertTrue(screen.state.followHour(), "the hour turned")
        screen.state.refreshUsual()

        assertEquals(listOf("2026-11-18 16:59", "2026-11-18 17:00"), server.usualAsked)
        assertEquals("17:00", screen.state.usual?.hour)
        assertEquals("17", screen.state.hour)
    }

    @Test
    fun nothingIsAskedForTheUsualFoodsWhenTheHourHasNotTurnedOrAnotherDayIsShown() = runTest {
        var now = "16:20"
        val server = usualServer()
        val screen = screen(server, clock = { now })
        screen.state.refreshUsual()

        now = "16:59"
        assertFalse(screen.state.followHour(), "the minutes alone are no new hour")
        assertEquals(1, server.usualAsked.size)

        screen.state.show(monday)
        now = "18:00"
        assertTrue(screen.state.followHour())
        screen.state.refreshUsual()
        assertEquals(1, server.usualAsked.size, "another day than today asks nothing, whatever the hour")
    }

    @Test
    fun anotherDayThanTodayHasNoUsualSectionAndAsksForNone() = runTest {
        val server = usualServer()
        val screen = screen(server)
        screen.state.refreshUsual()

        screen.state.show(monday)
        screen.state.refreshUsual()

        assertNull(screen.state.usual)
        assertEquals(1, server.usualAsked.size, "the other day asked nothing")
        screen.state.show(wednesday)
        assertEquals(2, screen.state.usual?.usual?.size, "today has it again")
    }

    @Test
    fun noSectionWhereNothingIsUsualOrTheAnswerFails() = runTest {
        val server = usualServer().apply { usual = UsualAround("16:00", emptyList()) }
        val screen = screen(server)
        screen.state.refreshUsual()
        assertNull(screen.state.usual)

        server.usual = UsualAround("16:00", listOf(usualApple))
        screen.state.refreshUsual()
        server.failing["usual 2026-11-18 16:20"] = IOException("offline")
        screen.state.refreshUsual()
        assertEquals(listOf("Apple"), screen.state.usual?.usual?.map { it.name }, "a failed answer keeps what there was")
    }

    @Test
    fun logAddsTheEntriesAtThePresentTimeInTheAmountsOfLastTimeAndTheBarNamesThem() = runTest {
        val server = usualServer()
        val screen = screen(server)
        screen.state.refresh()
        screen.state.refreshUsual()

        screen.state.logUsual(usualSnack)
        settle()

        assertEquals(
            listOf(LogUsualInput(wednesday, "16:20", "Afternoon snack", listOf(MealFoodInput(7, 1.0, "piece"), MealFoodInput(8, 55.0, "g")))),
            server.usualLogged,
            "a combo is named, at the present time, in the amounts of last time",
        )
        assertEquals(listOf("07:30", "16:20"), screen.state.shown().groups.map { it.time })
        assertEquals("Afternoon snack" to 276, screen.state.justLogged?.let { it.name to it.kcal })
        assertEquals(2, screen.state.justLogged?.entryIds?.size)
        assertEquals(189 + 2 + 110, screen.state.numbers!!.eaten, "the ring follows")
    }

    @Test
    fun aFoodThatIsNotAComboIsLoggedWithoutAName() = runTest {
        val server = usualServer()
        val screen = screen(server)
        screen.state.refreshUsual()

        screen.state.logUsual(usualApple)
        settle()

        assertNull(server.usualLogged.single().name)
    }

    @Test
    fun undoRemovesWhatWasLoggedAndTheBarGoes() = runTest {
        val server = usualServer()
        val screen = screen(server)
        screen.state.refresh()
        screen.state.logUsual(usualSnack)
        settle()
        val added = screen.state.justLogged!!.entryIds

        screen.state.undo()
        settle()

        assertNull(screen.state.justLogged)
        assertEquals(listOf(skyr.id), server.entries.map { it.id }, "only the entries it added are gone")
        assertEquals(added.map { "remove $it" }, server.asked.filter { it.startsWith("remove") })
        assertEquals(listOf("07:30"), screen.state.shown().groups.map { it.time })
    }

    @Test
    fun theBarOffersUndoForAFewSecondsOnly() = runTest {
        val server = usualServer()
        val screen = screen(server)
        screen.state.logUsual(usualApple)
        settle()
        assertTrue(screen.state.justLogged != null)

        advanceTimeBy(DiaryState.UNDO_MILLIS)
        settle()

        assertNull(screen.state.justLogged)
    }

    @Test
    fun undoOfTheSecondPressRemovesOnlyItsOwnEntriesAndTheFirstStays() = runTest {
        val server = usualServer()
        val screen = screen(server)
        screen.state.refresh()

        // Both presses are on their way together: each answer holds the other's entries too.
        screen.state.logUsual(usualApple)
        screen.state.logUsual(UsualFood("Protein bar", false, listOf(bar), 110.0))
        settle()
        screen.state.undo()
        settle()

        assertEquals(listOf(skyr.id, 800L), server.entries.map { it.id }, "the apple's entry is still there")
        assertEquals(listOf("remove 801"), server.asked.filter { it.startsWith("remove") })
    }

    @Test
    fun theBarStaysWhenAnotherDayIsShownAndItsUndoLeavesThatDayShown() = runTest {
        val server = usualServer()
        val screen = screen(server)
        screen.state.refresh()
        screen.state.logUsual(usualApple)
        settle()
        assertTrue(screen.state.justLogged != null)

        screen.state.show(monday)
        screen.state.refresh()
        assertTrue(screen.state.justLogged != null, "the bar stays for its time, whatever day is shown")
        screen.state.undo()
        settle()

        assertNull(screen.state.justLogged)
        assertEquals(listOf(skyr.id), server.entries.map { it.id }, "the apple was taken out")
        assertEquals(monday, screen.state.date, "the day shown stays shown")
        assertEquals(emptyList(), screen.state.shown().groups, "Monday shows Monday")
        screen.state.show(wednesday)
        assertEquals(listOf(skyr.id), screen.state.shown().groups.flatMap { g -> g.entries.map { it.id } }, "Wednesday is kept as the Undo left it")
    }

    @Test
    fun whatTheScannerLoggedShowsOnTheBarAndTheDayIsAskedAgainAndUndoRemovesItsEntries() = runTest {
        val server = usualServer()
        val screen = screen(server)
        screen.state.refresh()
        val reloads = screen.state.reloads

        screen.state.scanned(wednesday, DiaryState.JustLogged("Protein bar, caramel", 198, listOf(skyr.id)))
        assertEquals(reloads + 1, screen.state.reloads, "the day is asked again, with what the scanner logged")
        assertEquals("Protein bar, caramel" to 198, screen.state.justLogged?.let { it.name to it.kcal })
        screen.state.undo()
        settle()
        assertEquals(listOf("remove ${skyr.id}"), server.asked.filter { it.startsWith("remove") })

        // Logged on another day than the one shown: no bar here.
        screen.state.scanned(monday, DiaryState.JustLogged("Skyr", 60, listOf(1)))
        assertNull(screen.state.justLogged)
    }

    @Test
    fun aLogOfSeveralFoodsShowsTheBarAndUndoRemovesExactlyItsEntriesAndNothingLoggedBefore() = runTest {
        val server = server(skyr, oats, bread)
        val screen = screen(server)
        screen.state.refresh()

        screen.state.scanned(wednesday, DiaryState.JustLogged("2 foods", 337, listOf(oats.id, bread.id)))
        assertEquals("2 foods" to 337, screen.state.justLogged?.let { it.name to it.kcal })
        screen.state.undo()
        settle()

        assertEquals(listOf("remove ${oats.id}", "remove ${bread.id}"), server.asked.filter { it.startsWith("remove") })
        assertNull(screen.state.justLogged)
        assertEquals(listOf(skyr.id), screen.state.shown().groups.flatMap { g -> g.entries.map { it.id } })
    }

    @Test
    fun aLogThatNamesNoEntriesShowsNoBarAsThereIsNothingToUndo() = runTest {
        val screen = screen(usualServer())
        screen.state.refresh()

        screen.state.scanned(wednesday, DiaryState.JustLogged("Skyr", 60, emptyList()))

        assertNull(screen.state.justLogged)
    }

    @Test
    fun aLogThatAnswersAfterAnotherDayWasShownShowsNoBar() = runTest {
        val server = usualServer()
        val screen = screen(server)
        screen.state.logUsual(usualApple)
        screen.state.show(monday)
        settle()

        assertNull(screen.state.justLogged)
    }

    @Test
    fun aFailedLogShowsNoBarAndSaysWhy() = runTest {
        val server = usualServer().apply { failing["logUsual 2026-11-18 16:20"] = IOException("offline") }
        val screen = screen(server)

        screen.state.logUsual(usualApple)
        settle()

        assertNull(screen.state.justLogged)
        assertTrue(screen.said.isNotEmpty())
    }

    @Test
    fun anotherDayLogsNothingFromTheUsualSection() = runTest {
        val server = usualServer()
        val screen = screen(server)
        screen.state.show(monday)

        screen.state.logUsual(usualApple)
        settle()

        assertEquals(emptyList(), server.usualLogged)
    }

    // --- A usual food that is logged shows so (issue 574)

    @Test
    fun aUsualFoodLoggedFromTheSectionShowsAsLoggedAndAPressOnItSendsNothing() = runTest {
        val server = usualServer()
        val screen = screen(server)
        screen.state.refresh()
        screen.state.refreshUsual()
        assertFalse(screen.state.isLogged(usualApple))

        screen.state.logUsual(usualApple)
        settle()
        assertTrue(screen.state.isLogged(usualApple))
        assertFalse(screen.state.isLogged(usualSnack), "the combo is not whole: the bar is missing")

        screen.state.logUsual(usualApple)
        settle()
        assertEquals(1, server.usualLogged.size, "the second press logged nothing")
    }

    @Test
    fun undoBringsTheRowBackAndItCanBeLoggedAgain() = runTest {
        val server = usualServer()
        val screen = screen(server)
        screen.state.refresh()
        screen.state.logUsual(usualSnack)
        settle()
        assertTrue(screen.state.isLogged(usualSnack), "a combo is logged when all its foods are")

        screen.state.undo()
        settle()
        assertFalse(screen.state.isLogged(usualSnack))
        screen.state.logUsual(usualSnack)
        settle()

        assertEquals(2, server.usualLogged.size)
    }

    @Test
    fun aFoodLoggedAnotherWayThatDayShowsAsLoggedToo() = runTest {
        val usualSkyr = UsualFood("Skyr", false, listOf(UsualItem(101, "Skyr", 300.0, "g")), 189.0)
        val server = usualServer()
        val screen = screen(server)
        screen.state.refresh()

        assertTrue(screen.state.isLogged(usualSkyr), "the skyr is in the diary from 07:30, whatever its amount")
        screen.state.logUsual(usualSkyr)
        settle()
        assertEquals(emptyList(), server.usualLogged)
        assertFalse(screen.state.isLogged(usualApple))
    }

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

    // --- An entry and a meal (issue 524)

    private val skyrWithPot = skyrFood.copy(portions = listOf(Portion("pot", 450.0)))

    /** A screen with Wednesday's skyr and oats at 07:30 and bread at 12:30 shown, and the skyr's food loaded. */
    private suspend fun TestScope.entryScreen(): Screen {
        val screen = screen(server(skyr, oats, bread).apply { catalogue = listOf(skyrWithPot) })
        screen.state.refresh()
        screen.state.loadFoods()
        return screen
    }

    private fun DiaryState.meal(time: String) = shown().groups.single { it.time == time }

    @Test
    fun anEntryOpensItsAmountSelectedAndANumberTypedAndSaveChangeItInThreeActions() = runTest {
        val screen = entryScreen()

        screen.state.press(skyr)
        val sheet = screen.state.sheet!!
        assertEquals("300" to "g", sheet.text to sheet.unit)
        assertTrue(sheet.selected, "the first key replaces the amount")
        assertEquals(wednesday, sheet.loggedOn)
        assertEquals(listOf("g", "pot"), sheet.units)
        "150".forEach(sheet::press)
        screen.state.saveSheet()
        advanceUntilIdle()

        assertEquals(listOf("amount 1 150.0 g"), screen.server.asked.filter { it.startsWith("amount") })
        assertNull(screen.state.sheet)
        assertEquals(150.0, screen.state.meal("07:30").entries.first().food!!.amount)
        assertNull(screen.state.bar, "a changed amount has no bar: it is changed again as easily")
    }

    @Test
    fun anAmountInThePortionIsSavedInThePortionAndOneAsItWasSendsNothing() = runTest {
        val screen = entryScreen()

        screen.state.press(skyr)
        screen.state.saveSheet()
        screen.state.press(skyr)
        screen.state.sheet!!.choose("pot")
        screen.state.saveSheet()
        advanceUntilIdle()

        assertEquals(listOf("amount 1 1.0 pot"), screen.server.asked.filter { it.startsWith("amount") })
    }

    @Test
    fun aTypedEntryAFoodGoneOrAFoodNotLoadedOpensTheDialogAndAnEntryPressedWhileTheFoodsLoadOpensAfter() = runTest {
        val server = server(skyr, bread, typed).apply { catalogue = listOf(skyrWithPot) }
        val screen = screen(server)
        screen.state.refresh()

        screen.state.press(skyr)
        assertNull(screen.state.sheet, "the foods are still loading")
        assertNull(screen.state.inDialog)
        settle()
        assertEquals(skyr, screen.state.opened, "the press asked for them, and it opens once they are there")
        screen.state.close()

        screen.state.press(typed)
        assertEquals(typed, screen.state.inDialog)
        screen.state.close()
        screen.state.press(bread)
        settle()
        assertEquals(bread, screen.state.inDialog, "its food is gone from the catalogue: after one more ask")
        assertNull(screen.state.sheet)
    }

    @Test
    fun theDiaryOpenedAndReloadedAsksForNoFoodsAndAPressedEntryForThemOnce() = runTest {
        val server = server(skyr, oats, bread).apply { catalogue = listOf(skyrWithPot) }
        val screen = screen(server)
        screen.state.refresh()
        screen.state.reload()
        screen.state.refresh()
        screen.state.show(thursday)
        screen.state.refresh()
        settle()
        assertEquals(0, server.asked.count { it == "ingredients" }, "the day needs no list of foods")

        screen.state.show(wednesday)
        screen.state.press(skyr)
        settle()
        screen.state.close()
        screen.state.press(oats)
        screen.state.close()
        screen.state.reload()
        screen.state.refresh()
        settle()
        assertEquals(
            2, server.asked.count { it == "ingredients" },
            "asked for by the first entry pressed, and once more for the oats, whose food the list did not have",
        )
    }

    @Test
    fun anEntryOfAFoodMadeSinceTheListWasLoadedAsksForItAgainAndOpensTheSheet() = runTest {
        val server = server(skyr).apply { catalogue = listOf(skyrWithPot) }
        val screen = screen(server)
        screen.state.refresh()
        screen.state.press(skyr)
        settle()
        screen.state.close()

        // On Log food the person picks a food for the first time (it becomes an ingredient of the account) and logs it.
        val lentils = Ingredient(150, "Lentils", null, null, null, null, null, false, label = LabelNutrition(FoodBasis.PER_100_G, Nutrition(116.0, null, null, null, null, null, null, null)))
        val logged = food(50, "12:00", "Lentils", 100.0, 116.0)
        server.catalogue = server.catalogue + lentils
        server.entries = server.entries + logged
        screen.state.foodsMayHaveChanged()
        screen.state.reload()
        screen.state.refresh()

        screen.state.press(logged)
        assertNull(screen.state.inDialog)
        settle()

        assertEquals(logged, screen.state.opened, "the sheet, once the list has the new food")
        assertEquals("100" to "g", screen.state.sheet!!.text to screen.state.sheet!!.unit)
        assertEquals(2, server.asked.count { it == "ingredients" })
    }

    @Test
    fun anEntryWhoseFoodIsGoneOpensTheDialogAfterOneAskAndAsksNoMore() = runTest {
        val server = server(skyr, bread).apply { catalogue = listOf(skyrWithPot) }
        val screen = screen(server)
        screen.state.refresh()
        screen.state.press(skyr)
        settle()
        screen.state.close()

        screen.state.press(bread)
        settle()
        assertEquals(bread, screen.state.inDialog, "the bread's food is not in the list asked for again: it is gone")
        assertEquals(2, server.asked.count { it == "ingredients" })
        screen.state.close()

        screen.state.press(bread)
        assertEquals(bread, screen.state.inDialog, "at once, the second time")
        settle()
        assertEquals(2, server.asked.count { it == "ingredients" }, "no ask again and again")
    }

    @Test
    fun theBarShowsWhenTheAnswerComesAfterAnotherDayWasShown() = runTest {
        val screen = entryScreen()
        val breakfast = screen.state.meal("07:30")
        screen.server.latency = 1500

        screen.state.remove(oats)
        screen.state.show(thursday)
        settle()
        settle()
        assertTrue(screen.state.bar is DiaryState.Removed, "the removal's bar, with its Undo, on Thursday")

        screen.state.copyToTomorrow(breakfast)
        screen.state.show(wednesday)
        settle()
        settle()
        assertTrue(screen.state.bar is DiaryState.Copied, "the copy's bar, on Wednesday shown again")

        screen.state.moveEntry(skyr, "2026-11-20", "09:00")
        screen.state.show(monday)
        settle()
        settle()
        settle()
        assertTrue(screen.state.bar is DiaryState.Moved, "the move's bar, on Monday")
    }

    @Test
    fun anEntryWithoutATimeMovedAndUndoneHasNoTimeAndNoGroupAgain() = runTest {
        val screen = screen(server(skyr, oldEntry))
        screen.state.refresh()
        val before = screen.state.shown()

        screen.state.moveEntry(oldEntry, thursday, "08:00")
        settle()
        screen.state.undo()
        settle()

        assertEquals("place 5 $wednesday null null", screen.server.asked.last { it.startsWith("place") }, "back without a time, so in no group")
        assertEquals(before, screen.state.shown())
    }

    @Test
    fun anUndoTheServerNoLongerHasSaysSoAndChangesNothing() = runTest {
        val screen = entryScreen()
        screen.state.remove(oats)
        settle()
        val key = (screen.state.bar as DiaryState.Removed).key
        screen.server.kept.remove(key)
        val before = screen.state.shown()

        screen.state.undo()
        settle()

        assertEquals(listOf("Nothing to bring back: it was not removed just now."), screen.said)
        assertEquals(before, screen.state.shown())
        assertNull(screen.state.bar)
    }

    @Test
    fun removeTakesTheEntryOutAndUndoPutsItBackAsItWas() = runTest {
        val screen = entryScreen()
        val before = screen.state.shown()

        screen.state.press(oats)
        settle()
        screen.state.removeOpened()
        settle()

        assertNull(screen.state.sheet)
        assertEquals(listOf(skyr), screen.state.meal("07:30").entries)
        val removed = screen.state.bar as DiaryState.Removed
        assertEquals(DiaryState.What("Oats", 1), removed.what)

        screen.state.undo()
        settle()

        assertEquals(listOf("remove 2", "restore 2"), screen.server.asked.filter { it.startsWith("remove") || it.startsWith("restore") })
        assertEquals(before, screen.state.shown())
        assertNull(screen.state.bar)
    }

    @Test
    fun aSecondUndoSendsNothingAndTheBarLeavesAfterAFewSecondsWhateverDayIsShown() = runTest {
        val screen = entryScreen()
        screen.state.remove(oats)
        settle()

        screen.state.undo()
        screen.state.undo()
        settle()
        assertEquals(1, screen.server.asked.count { it.startsWith("restore") })

        screen.state.remove(bread)
        settle()
        advanceTimeBy(DiaryState.UNDO_MILLIS)
        settle()
        assertNull(screen.state.bar)

        screen.state.remove(skyr)
        settle()
        screen.state.show(thursday)
        advanceTimeBy(DiaryState.UNDO_MILLIS - 2000)
        assertTrue(screen.state.bar is DiaryState.Removed, "another day shown leaves the bar its time")
        advanceTimeBy(2000)
        runCurrent()
        assertNull(screen.state.bar, "and it goes after it")
    }

    @Test
    fun anEntryMovedToAnotherDayCanBeUndoneFromThatDayWhichStaysShown() = runTest {
        val screen = entryScreen()
        val before = screen.state.shown()

        screen.state.moveEntry(oats, thursday, "08:00")
        settle()
        // The natural next press: the day the bar names.
        screen.state.show(thursday)
        assertEquals(listOf(oats.id), screen.state.shown().groups.flatMap { g -> g.entries.map { it.id } }, "Thursday as the move answered it")
        screen.state.refresh()
        assertTrue(screen.state.bar is DiaryState.Moved)

        screen.state.undo()
        settle()

        assertEquals(thursday, screen.state.date)
        assertEquals(emptyList(), screen.state.shown().groups, "the entry left the day shown")
        assertEquals(0f, screen.state.dayFill(thursday))
        screen.state.show(wednesday)
        assertEquals(before, screen.state.shown(), "and is back in its meal on its own day")
        assertEquals(505f / 1900f, screen.state.dayFill(wednesday))
    }

    @Test
    fun aMealCopiedToTomorrowCanBeUndoneFromTomorrow() = runTest {
        val screen = entryScreen()
        val before = screen.state.shown()

        screen.state.copyToTomorrow(screen.state.meal("07:30"))
        settle()
        screen.state.show(thursday)
        assertEquals(listOf("07:30"), screen.state.shown().groups.map { it.time })
        screen.state.undo()
        settle()

        assertEquals(thursday, screen.state.date)
        assertEquals(emptyList(), screen.state.shown().groups)
        assertEquals(emptyList(), screen.server.otherDays[thursday])
        screen.state.show(wednesday)
        assertEquals(before, screen.state.shown())
    }

    @Test
    fun aRemovalUndoneFromAnotherDayPutsTheEntryBackOnItsOwnDay() = runTest {
        val screen = entryScreen()
        val before = screen.state.shown()

        screen.state.remove(bread)
        settle()
        screen.state.show(monday)
        screen.state.refresh()
        screen.state.undo()
        settle()

        assertEquals("restore 3", screen.server.asked.last { it.startsWith("restore") })
        assertEquals(monday, screen.state.date)
        assertEquals(emptyList(), screen.state.shown().groups, "Monday shows Monday")
        assertEquals(505f / 1900f, screen.state.dayFill(wednesday), "Wednesday's bar has the bread again")
        screen.state.show(wednesday)
        assertEquals(before, screen.state.shown())
    }

    @Test
    fun removeTheMealTakesAllItsEntriesAndUndoPutsThemBack() = runTest {
        val screen = entryScreen()
        val before = screen.state.shown()

        screen.state.removeMeal(screen.state.meal("07:30"))
        settle()

        assertEquals(listOf("12:30"), screen.state.shown().groups.map { it.time })
        assertEquals(DiaryState.What(null, 2), (screen.state.bar as DiaryState.Removed).what)
        screen.state.undo()
        settle()

        assertEquals(listOf("remove 1,2", "restore 1,2"), screen.server.asked.filter { it.startsWith("remove") || it.startsWith("restore") })
        assertEquals(before, screen.state.shown())
    }

    @Test
    fun logAgainNowCopiesTheMealToTodayAtThePresentTimeAndUndoRemovesOnlyTheCopy() = runTest {
        val screen = entryScreen()
        val before = screen.state.shown()

        screen.state.logAgain(screen.state.meal("07:30"))
        settle()

        assertEquals(listOf("copyMeal 730 $wednesday 16:20"), screen.server.asked.filter { it.startsWith("copyMeal") })
        assertEquals(listOf("07:30", "12:30", "16:20"), screen.state.shown().groups.map { it.time })
        assertEquals(listOf(300.0, 40.0), screen.state.meal("16:20").entries.map { it.food!!.amount }, "the same foods and amounts")
        val copied = screen.state.bar as DiaryState.Copied
        assertTrue(copied.again)
        assertEquals("16:20", copied.time)

        screen.state.undo()
        settle()

        assertEquals(listOf("remove 500,501"), screen.server.asked.filter { it.startsWith("remove") })
        assertEquals(before, screen.state.shown())
    }

    @Test
    fun copyToTomorrowPutsTheMealOnTheNextDayAtItsTimeAndUndoTakesItAway() = runTest {
        val screen = entryScreen()
        val before = screen.state.shown()

        screen.state.copyToTomorrow(screen.state.meal("07:30"))
        settle()

        assertEquals(listOf("copyMeal 730 $thursday 07:30"), screen.server.asked.filter { it.startsWith("copyMeal") })
        assertEquals(listOf("07:30", "07:30"), screen.server.otherDays[thursday]!!.map { it.time })
        assertEquals(listOf(300.0, 40.0), screen.server.otherDays[thursday]!!.map { it.food!!.amount })
        assertEquals(before, screen.state.shown(), "the day shown stays as it was")
        assertEquals(337, kotlin.math.round(screen.state.dayFill(thursday) * 1900).toInt(), "the strip knows what Thursday has now")
        val copied = screen.state.bar as DiaryState.Copied
        assertEquals(thursday to false, copied.to to copied.withTime)

        screen.state.undo()
        settle()

        assertEquals(listOf("remove 500,501"), screen.server.asked.filter { it.startsWith("remove") })
        assertEquals(emptyList(), screen.server.otherDays[thursday])
        assertEquals(before, screen.state.shown())
        assertEquals(0f, screen.state.dayFill(thursday))
    }

    @Test
    fun aMealCopiedToAnotherDayAndTimeSaysTheTime() = runTest {
        val screen = entryScreen()

        screen.state.copyMeal(screen.state.meal("12:30"), monday, "13:00")
        settle()

        assertEquals(listOf("copyMeal 1230 $monday 13:00"), screen.server.asked.filter { it.startsWith("copyMeal") })
        assertEquals(listOf("13:00"), screen.server.otherDays[monday]!!.map { it.time })
        assertTrue((screen.state.bar as DiaryState.Copied).withTime)
    }

    @Test
    fun anEntryCopiedToADayAndTimeIsAFoodOfItsOwnThereAndUndoRemovesIt() = runTest {
        val screen = entryScreen()

        screen.state.copyEntry(oats, wednesday, "18:00")
        settle()

        assertEquals(listOf("07:30", "12:30", "18:00"), screen.state.shown().groups.map { it.time })
        assertEquals(DiaryState.What("Oats", 1), (screen.state.bar as DiaryState.Copied).what)
        screen.state.undo()
        settle()
        assertEquals(listOf("07:30", "12:30"), screen.state.shown().groups.map { it.time })
    }

    @Test
    fun anEntryMovedToAnotherDayLeavesTheDayAndUndoBringsItBackIntoItsMeal() = runTest {
        val screen = entryScreen()
        val before = screen.state.shown()

        screen.state.moveEntry(oats, thursday, "08:00")
        settle()

        assertEquals(listOf("place 2 $thursday 08:00 null", "day $wednesday"), screen.server.asked.filter { it.startsWith("place") || it == "day $wednesday" }.drop(1))
        assertEquals(listOf(skyr), screen.state.meal("07:30").entries)
        assertEquals(listOf("08:00"), screen.server.otherDays[thursday]!!.map { it.time })
        val moved = screen.state.bar as DiaryState.Moved
        assertEquals("Oats" to true, moved.name to moved.withTime)

        screen.state.undo()
        settle()

        assertEquals("place 2 $wednesday 07:30 730", screen.server.asked.last { it.startsWith("place") }, "back to its day and time, into its meal")
        assertEquals(before, screen.state.shown())
        assertEquals(emptyList(), screen.server.otherDays[thursday])
    }

    @Test
    fun anEntryMovedToWhereItIsSendsNothing() = runTest {
        val screen = entryScreen()

        screen.state.moveEntry(oats, wednesday, "07:30")
        settle()

        assertTrue(screen.server.asked.none { it.startsWith("place") })
        assertNull(screen.state.bar)
    }

    @Test
    fun aMealSavedAsAComboIsMadeAndUndoDeletesIt() = runTest {
        val screen = entryScreen()
        val before = screen.state.shown()

        screen.state.saveAsCombo(screen.state.meal("07:30"), " Breakfast bowl ")
        settle()

        assertEquals(listOf("combo 730 Breakfast bowl"), screen.server.asked.filter { it.startsWith("combo") })
        assertEquals(mapOf(70L to "Breakfast bowl"), screen.server.combos)
        assertTrue(screen.state.bar is DiaryState.ComboSaved)
        assertEquals(before, screen.state.shown(), "the diary stays as it is")

        screen.state.undo()
        settle()

        assertEquals(emptyMap(), screen.server.combos)
        assertEquals(before, screen.state.shown())
    }

    @Test
    fun aFailedRemovalShowsNoBarAndSaysWhy() = runTest {
        val screen = entryScreen()
        screen.server.failing["remove 2"] = AppError("No log entry with id 2")

        screen.state.remove(oats)
        advanceUntilIdle()

        assertNull(screen.state.bar)
        assertEquals(listOf("No log entry with id 2."), screen.said)
    }

    @Test
    fun aGroupOfOneEntryShowsTheSameKcalInItsHeadingAndItsRow() {
        // 434.5 kcal: rounded half up in both places (the row once rounded it to even and the heading its sum up).
        val chili = food(20, "18:00", "Chili con carne", 1.0, 434.5, protein = 33.4)
        val sum = listOf(chili).kcalSum()
        assertEquals(435, sum)
        assertEquals(sum, chili.shownKcal())
        // Several entries add up to what their rows show.
        val two = listOf(chili, chili.copy(id = 21, kcal = 100.4))
        assertEquals(435 + 100, two.kcalSum())
        assertEquals(33 + 33, two.proteinSum())
    }

    // --- The week's picks (issue 473)

    private fun pick(id: Long, title: String, kcal: Double?, servingsLeft: Int = 2) =
        RecipePick(id, servings = 3, servingsEaten = 3 - servingsLeft, servingsLeft = servingsLeft, recipe = RecipeServing(id - 100, title, kcal = kcal, proteinG = 40.0, fibreG = 9.0))

    private val traybake = pick(101, "Chicken and leek traybake", 610.0)
    private val chilli = pick(102, "Turkey chilli", 540.0)

    private suspend fun TestScope.screenWithPicks(vararg picks: RecipePick, entries: List<DiaryEntry> = listOf(skyr, oats, bread)): Screen {
        val server = server(*entries.toTypedArray()).apply { this.picks = WeekPicks(monday, picks.toList()) }
        return screen(server).also {
            it.state.refresh()
            it.state.refreshPicks()
        }
    }

    @Test
    fun thePicksWithAServingLeftAreListedWithTheKcalLeftAfterEach() = runTest {
        val eaten = pick(103, "Lentil soup", 420.0, servingsLeft = 0)
        val screen = screenWithPicks(traybake, eaten, chilli)

        // 505 of 1900 kcal eaten leaves 1395; a pick with no serving left stays out.
        assertEquals(listOf("Chicken and leek traybake", "Turkey chilli"), screen.state.picks.map { it.pick.recipe.title })
        assertEquals(listOf(785, 855), screen.state.picks.map { it.left })
        assertEquals(listOf(false, false), screen.state.picks.map { it.over })
        assertEquals(listOf("picks $monday"), screen.server.asked.filter { it.startsWith("picks") })
    }

    @Test
    fun aPickThatGoesOverTheTargetSaysHowMuchOver() = runTest {
        val screen = screenWithPicks(traybake, entries = listOf(skyr, bread, typed.copy(kcal = 1500.0)))

        // 1857 eaten, 43 left, and a serving of 610 kcal.
        assertEquals(-567, screen.state.picks.single().left)
        assertTrue(screen.state.picks.single().over)
    }

    @Test
    fun withoutATargetOrKnownKcalThereIsNothingLeftToSayOfAPick() = runTest {
        val unknown = pick(104, "Soup of the day", null)
        val screen = screenWithPicks(traybake, unknown)
        assertEquals(listOf(785, null), screen.state.picks.map { it.left })

        val noTarget = screen(FakeServer(listOf(skyr)) { date, entries -> dayOf(date, entries, targets = null) }.apply { picks = WeekPicks(monday, listOf(traybake)) })
        noTarget.state.refresh()
        noTarget.state.refreshPicks()
        assertEquals(listOf(null), noTarget.state.picks.map { it.left })
    }

    @Test
    fun noPicksAreListedUntilTheyAreLoadedAndTheyAreNoneWhenTheWeekHasNone() = runTest {
        val screen = screen(server(skyr).apply { picks = WeekPicks(monday, emptyList()) })
        screen.state.refresh()
        assertEquals(false, screen.state.picksKnown)
        assertEquals(emptyList(), screen.state.picks)

        screen.state.refreshPicks()
        assertTrue(screen.state.picksKnown)
        assertTrue(screen.state.picksAreNone)
    }

    @Test
    fun picksThatCannotBeLoadedLeaveTheDayAlone() = runTest {
        val server = server(skyr).apply { failing["picks $monday"] = IOException("offline") }
        val screen = screen(server)
        screen.state.refresh()
        screen.state.refreshPicks()

        assertEquals(false, screen.state.picksKnown)
        assertEquals(emptyList(), screen.state.picks)
        assertEquals(189, screen.state.numbers!!.eaten)
    }

    @Test
    fun aLoggedPickLeavesTheListAndEntersTheTimelineAndTheRing() = runTest {
        val last = pick(105, "Lentil soup", 420.0, servingsLeft = 1)
        val screen = screenWithPicks(last, traybake)

        screen.state.logPick(last.copy())
        advanceUntilIdle()

        assertEquals(listOf("pick $wednesday 105"), screen.server.asked.filter { it.startsWith("pick ") })
        assertEquals(listOf("Chicken and leek traybake"), screen.state.picks.map { it.pick.recipe.title })
        val groups = screen.state.shown().groups
        assertEquals(listOf("07:30", "12:30", "18:00"), groups.map { it.time })
        assertEquals(1, groups.last().entries.size)
        assertEquals(925, screen.state.numbers!!.eaten, "505 and the serving's 420 kcal")
        // What is left of the others is counted from the day with the serving in it.
        assertEquals(1900 - 925 - 610, screen.state.picks.single().left)
    }

    @Test
    fun aPickWithServingsLeftAfterLoggingStaysWithOneFewer() = runTest {
        val screen = screenWithPicks(traybake)

        screen.state.logPick(traybake)
        advanceUntilIdle()

        assertEquals(1, screen.state.picks.single().pick.servingsLeft)
        assertEquals(2, screen.state.picks.single().pick.servingsEaten)
    }

    @Test
    fun aSecondTapOnAPickBeingLoggedLogsNoSecondServing() = runTest {
        val screen = screenWithPicks(traybake)

        screen.state.logPick(traybake)
        screen.state.logPick(traybake)
        advanceUntilIdle()

        assertEquals(1, screen.server.asked.count { it.startsWith("pick ") })
        assertEquals(1, screen.state.picks.single().pick.servingsLeft)
    }

    @Test
    fun aFailedLogIsSaidAndLeavesThePickInTheList() = runTest {
        val server = server(skyr).apply {
            picks = WeekPicks(monday, listOf(traybake))
            failing["pick $wednesday 101"] = AppError("No pick with id 101")
        }
        val screen = screen(server)
        screen.state.refresh()
        screen.state.refreshPicks()

        screen.state.logPick(traybake)
        advanceUntilIdle()

        assertEquals(listOf("No pick with id 101."), screen.said)
        assertEquals(2, screen.state.picks.single().pick.servingsLeft)
        // The pick can be tried again.
        server.failing.clear()
        screen.state.logPick(traybake)
        advanceUntilIdle()
        assertEquals(1, screen.state.picks.single().pick.servingsLeft)
    }

    @Test
    fun aPickIsLoggedOnTheDayShownAndAnotherDayOfTheSameWeekKeepsTheWeeksPicks() = runTest {
        val screen = screenWithPicks(traybake)

        screen.state.show(monday)
        assertEquals(1, screen.state.picks.size)
        screen.state.logPick(traybake)
        advanceUntilIdle()

        assertEquals(listOf("pick $monday 101"), screen.server.asked.filter { it.startsWith("pick ") })
        assertEquals(1, screen.state.picks.single().pick.servingsLeft)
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
