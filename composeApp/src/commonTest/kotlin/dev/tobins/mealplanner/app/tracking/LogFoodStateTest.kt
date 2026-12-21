package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.Combo
import dev.tobins.mealplanner.api.ComboFood
import dev.tobins.mealplanner.api.ComboInput
import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.DiaryEntry
import dev.tobins.mealplanner.api.DiaryGroup
import dev.tobins.mealplanner.api.DiaryTotals
import dev.tobins.mealplanner.api.Food
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.LabelNutrition
import dev.tobins.mealplanner.api.LogComboInput
import dev.tobins.mealplanner.api.LogFoodsInput
import dev.tobins.mealplanner.api.LogRecipeInput
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.Portion
import dev.tobins.mealplanner.api.RecentFood
import dev.tobins.mealplanner.api.RecipeServing
import dev.tobins.mealplanner.api.UsualAround
import dev.tobins.mealplanner.api.UsualFood
import dev.tobins.mealplanner.api.UsualItem
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.search.folded
import dev.tobins.mealplanner.app.ingredients.FoodSource
import dev.tobins.mealplanner.app.ingredients.ScanResult
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.ui.Load
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun label(kcal: Double, protein: Double, fibre: Double = 0.0) =
    LabelNutrition(FoodBasis.PER_100_G, Nutrition(kcal, protein, 0.0, 0.0, 0.0, 0.0, fibre, 0.0))

private fun product(id: Long, name: String, label: LabelNutrition, gramsPerPiece: Double? = null) =
    Ingredient(id, name, null, gramsPerPiece, null, null, null, false, label = label)

/** What the log-food screen loads, picks, counts and sends, without drawing it. */
@OptIn(ExperimentalCoroutinesApi::class)
class LogFoodStateTest {
    private val date = "2026-11-18"

    // 100 g of skyr is 63 kcal and 11 g protein; an apple weighs 150 g and has 52 kcal and 2.4 g fibre in 100 g.
    private val skyr = product(1, "Skyr, plain", label(63.0, 11.0))
    private val apple = product(2, "Apple", label(52.0, 0.3, 2.4), gramsPerPiece = 150.0)
    private val oats = product(3, "Rolled oats", label(370.0, 13.0, 10.0))
    private val stew = RecipeServing(7, "Lentil stew", kcal = 420.0, proteinG = 24.0, fibreG = 14.0)
    private val traybake = RecipeServing(8, "Chicken traybake", kcal = 610.0, proteinG = 52.0, fibreG = 9.0)
    private val snack = Combo(4, "Afternoon snack", listOf(ComboFood(2, "Apple", 1.0, "piece"), ComboFood(1, "Skyr, plain", 100.0, "g"), ComboFood(null, "Gone", 1.0, "bar")))
    private val nevoOats = Food(40, "Havermout", "Porridge oats", null, "Cereals", FoodBasis.PER_100_G, Nutrition(372.0, 13.0, 7.0, 1.0, 60.0, 1.0, 10.0, 0.0))

    /** A server that answers after 100 ms with what it holds, and remembers each call by its name. */
    private class FakeServer(
        var catalogue: List<Ingredient>,
        /** Every food logged, newest first, as `GET /api/diary/logged-foods` answers it. */
        var logged: List<RecentFood> = emptyList(),
        var combos: List<Combo> = emptyList(),
        var recipes: List<RecipeServing> = emptyList(),
        var nevo: List<Food> = emptyList(),
        /** What is usual at each hour, by the hour's `HH:00`; none for an hour not in it. */
        var usualAt: Map<String, List<UsualFood>> = emptyMap(),
    ) : LogFoodServer {
        val asked = mutableListOf<String>()
        val failing = mutableMapOf<String, Exception>()
        val foodsLogged = mutableListOf<LogFoodsInput>()
        val combosLogged = mutableListOf<LogComboInput>()
        val recipesLogged = mutableListOf<LogRecipeInput>()
        val combosMade = mutableListOf<ComboInput>()

        private suspend fun <T> call(name: String, answer: () -> T): T {
            asked += name
            delay(100)
            failing[name]?.let { throw it }
            return answer()
        }

        /** The day as the server answers it: what was logged before this test, at the time the tests log at, and a group more for each logging. */
        private var groups = listOf(DiaryGroup(1, "16:20", listOf(DiaryEntry(1, "2026-11-18", "16:20", "1 piece Toast", kcal = 100.0))))
        private var nextId = 2L

        /** A server from before the routes named the entries they added. */
        var namesNoEntries = false

        private fun answer(vararg kcal: Double): DiaryDay {
            groups = groups + DiaryGroup(nextId, "16:20", kcal.map { DiaryEntry(nextId++, "2026-11-18", "16:20", "food", kcal = it) })
            val added = groups.last().entries.map { it.id }.takeUnless { namesNoEntries }.orEmpty()
            return DiaryDay("2026-11-18", null, emptyList(), groups, DiaryTotals(), added)
        }

        override suspend fun ingredients() = call("ingredients") { catalogue }
        override suspend fun loggedFoods() = call("logged") { logged }
        override suspend fun combos() = call("combos") { combos }
        override suspend fun recipes() = call("recipes") { recipes }
        override suspend fun usual(date: String, time: String) = call("usual $date $time") {
            val hour = "${time.substringBefore(':')}:00"
            UsualAround(hour, usualAt[hour].orEmpty())
        }
        override suspend fun searchFoods(query: String) = call("search $query") { nevo.filter { folded(query) in folded(it.nameEn) || folded(query) in folded(it.nameNl) } }
        override suspend fun createIngredient(input: IngredientInput) = call("createIngredient") {
            product(90, input.name, label(372.0, 13.0, 10.0)).also { catalogue = catalogue + it }
        }
        override suspend fun createCombo(input: ComboInput) = call("createCombo") {
            combosMade += input
            Combo(50, input.name, input.foods.map { ComboFood(it.ingredientId, "food ${it.ingredientId}", it.amount, it.unit) }).also { combos = combos + it }
        }
        override suspend fun logFoods(input: LogFoodsInput) = call("logFoods") { foodsLogged += input; answer(*input.foods.map { 60.0 }.toDoubleArray()) }
        override suspend fun logCombo(input: LogComboInput) = call("logCombo") { combosLogged += input; answer(52.0, 63.0) }
        override suspend fun logRecipe(input: LogRecipeInput) = call("logRecipe") { recipesLogged += input; answer(420.0) }
    }

    private class Screen(val server: FakeServer, val state: LogFoodState, val said: List<String>)

    private fun TestScope.screen(server: FakeServer, place: LogFoodState.Place = LogFoodState.start("2026-11-18", "16:20"), strings: Strings = Strings.English): Screen {
        val said = mutableListOf<String>()
        return Screen(server, LogFoodState(server, this, { strings }, { said += it }, place), said)
    }

    private fun lately() = FakeServer(
        listOf(skyr, apple, oats),
        logged = listOf(RecentFood(1, "Skyr, plain", 300.0, "g"), RecentFood(2, "Apple", 1.0, "piece"), RecentFood(99, "Gone", 1.0, "g")),
        combos = listOf(snack),
        recipes = listOf(stew, traybake),
    )

    private fun usualSkyr() = UsualFood("Skyr, plain", false, listOf(UsualItem(1, "Skyr, plain", 200.0, "g")), 126.0)

    private fun LogFoodState.shown(): List<LogRow> = (rows as Load.Ready).value

    /** Opens the amount sheet of [row], types [typed] on its keys and adds it to the meal, as the screen does. */
    private fun LogFoodState.amountOnSheet(row: LogRow.OfFood, typed: String) {
        openAmount(row)
        typed.forEach(sheet!!::press)
        addFromSheet()
    }

    private fun LogFoodState.food(name: String) = shown().filterIsInstance<LogRow.OfFood>().first { it.name == name }

    // --- The lists

    @Test
    fun theRecentFoodsAreRowsInTheAmountTheyWereLoggedIn() = runTest {
        val screen = screen(lately())
        assertEquals(Load.Loading, screen.state.rows)

        screen.state.loadAll()

        val rows = screen.state.shown().filterIsInstance<LogRow.OfFood>()
        assertEquals(listOf("Skyr, plain", "Apple"), rows.map { it.name }, "a food gone from the catalogue is not offered")
        assertEquals(63 * 3, rows[0].kcal)
        assertEquals(300.0, rows[0].amount)
        assertEquals(33.0, rows[0].proteinG)
        assertEquals(78, rows[1].kcal)
        assertEquals(150.0, rows[1].grams)
    }

    @Test
    fun aFoodSaysTheNutrientItIsRichIn() = runTest {
        val screen = screen(lately())
        screen.state.loadAll()

        assertEquals(Nutrient.PROTEIN, screen.state.food("Skyr, plain").highlight?.nutrient)
        assertEquals(Nutrient.FIBRE, screen.state.food("Apple").highlight?.nutrient)
        screen.state.amountOnSheet(screen.state.food("Skyr, plain"), "10")
        assertNull(screen.state.food("Skyr, plain").highlight, "a little skyr is rich in nothing")
    }

    @Test
    fun theCombosAreCountedFromTheirFoodsNow() = runTest {
        val screen = screen(lately())
        screen.state.loadAll()
        screen.state.show(LogTab.COMBOS)

        val row = screen.state.shown().single() as LogRow.OfCombo
        assertEquals("Afternoon snack", row.name)
        assertEquals(78 + 63, row.kcal, "the food that is gone counts for nothing")
        assertEquals(listOf("Apple", "Skyr, plain", "Gone"), row.foodNames)
        assertEquals(11.0 + 0.45, row.proteinG, 0.001)
    }

    @Test
    fun theRecipesAreRowsOfOneServing() = runTest {
        val screen = screen(lately())
        screen.state.loadAll()
        screen.state.show(LogTab.RECIPES)

        assertEquals(listOf("Lentil stew" to 420, "Chicken traybake" to 610), screen.state.shown().map { it.name to it.kcal })
    }

    @Test
    fun aListThatCannotBeLoadedFailsAloneAndTheOthersStayUsable() = runTest {
        val server = lately().apply { failing["combos"] = AppError("No combos today") }
        val screen = screen(server)
        screen.state.loadAll()

        assertEquals(2, screen.state.shown().size)
        screen.state.show(LogTab.COMBOS)
        assertEquals("No combos today", (screen.state.rows as Load.Failed).message)
        screen.state.show(LogTab.RECIPES)
        assertEquals(2, screen.state.shown().size)
    }

    // --- Picking

    @Test
    fun aFoodIsPickedAndUnpickedAndTheKcalPickedAreTheSumOfTheRows() = runTest {
        val screen = screen(lately())
        screen.state.loadAll()
        val skyrRow = screen.state.food("Skyr, plain")
        val appleRow = screen.state.food("Apple")
        assertEquals(0, screen.state.pickedKcal)
        assertEquals(emptyList(), screen.state.pickedNames)

        screen.state.toggle(skyrRow)
        screen.state.toggle(appleRow)
        assertTrue(screen.state.isPicked(skyrRow))
        assertEquals(189 + 78, screen.state.pickedKcal)
        assertEquals(listOf("Skyr, plain", "Apple"), screen.state.pickedNames)

        screen.state.toggle(skyrRow)
        assertFalse(screen.state.isPicked(skyrRow))
        assertEquals(78, screen.state.pickedKcal)
        assertEquals(listOf("Apple"), screen.state.pickedNames)
    }

    @Test
    fun foodsCombosAndRecipesFromDifferentListsAreSummedTogether() = runTest {
        val screen = screen(lately())
        screen.state.loadAll()
        screen.state.toggle(screen.state.food("Apple"))
        screen.state.show(LogTab.COMBOS)
        screen.state.toggle(screen.state.shown().single())
        screen.state.show(LogTab.RECIPES)
        screen.state.toggle(screen.state.shown().first())

        assertEquals(78 + 141 + 420, screen.state.pickedKcal)
        assertEquals(listOf("Apple", "Afternoon snack", "Lentil stew"), screen.state.pickedNames)
    }

    @Test
    fun aChangedAmountPicksTheFoodInThatAmountAndTheRowCountsIt() = runTest {
        val screen = screen(lately())
        screen.state.loadAll()

        screen.state.amountOnSheet(screen.state.food("Apple"), "2")

        assertEquals(listOf(Pick.OfFood(2, 2.0, "piece")), screen.state.picks.toList())
        assertEquals(156, screen.state.pickedKcal)
        assertEquals(156, screen.state.food("Apple").kcal)

        screen.state.amountOnSheet(screen.state.food("Apple"), "0.5")
        assertEquals(listOf(Pick.OfFood(2, 0.5, "piece")), screen.state.picks.toList(), "it replaces the amount, and picks it once")
        assertEquals(39, screen.state.pickedKcal)
    }

    @Test
    fun anAmountOfNothingIsNotPicked() = runTest {
        val screen = screen(lately())
        screen.state.loadAll()

        screen.state.amountOnSheet(screen.state.food("Apple"), "0")

        assertEquals(emptyList(), screen.state.picks.toList())
        assertTrue(screen.state.sheet != null, "the sheet stays open for an amount")
    }

    // --- The search

    @Test
    fun aSearchFindsFoodsAndMyRecipesAndStartsAFoodInTheAmountItIsUsuallyEaten() = runTest {
        val server = lately().apply { nevo = listOf(nevoOats) }
        val screen = screen(server)
        screen.state.loadAll()

        screen.state.type("o")
        assertFalse(screen.state.searching)
        screen.state.type("oat")
        screen.state.searchFoods()

        assertTrue(screen.state.searching)
        val rows = screen.state.shown()
        assertEquals(listOf("Rolled oats", "Porridge oats"), rows.map { it.name }, "mine first, then the NEVO food the account has not got")
        assertEquals(100.0, (rows[0] as LogRow.OfFood).amount)
        assertNull((rows[1] as LogRow.OfFood).pick)

        screen.state.type("skyr")
        screen.state.searchFoods()
        assertEquals(300.0, screen.state.food("Skyr, plain").amount, "a food logged lately starts in the amount it was logged in")

        screen.state.type("lentil")
        screen.state.searchFoods()
        assertEquals(listOf("Lentil stew"), screen.state.shown().map { it.name })
    }

    private val primeRib = Food(1402, "Runderentrecote rauw", "Beef prime rib raw", null, "Meat", FoodBasis.PER_100_G, Nutrition(150.0, 20.0, 8.0, 3.5, 0.0, 0.0, 0.0, 50.0))

    @Test
    fun aFoodFoundByItsNameInTheOtherLanguageShowsThatNameToo() = runTest {
        val english = screen(lately().apply { nevo = listOf(primeRib) })
        english.state.loadAll()
        english.state.type("entrecot")
        english.state.searchFoods()
        assertEquals(listOf("Beef prime rib raw"), english.state.shown().map { it.name })
        assertEquals("Runderentrecote rauw", (english.state.shown().single() as LogRow.OfFood).alsoNamed)
        english.state.type("entrecôte")
        english.state.searchFoods()
        assertEquals("Runderentrecote rauw", (english.state.shown().single() as LogRow.OfFood).alsoNamed, "an accent that the name lacks")

        val dutch = screen(lately().apply { nevo = listOf(primeRib) }, strings = Strings.Dutch)
        dutch.state.loadAll()
        dutch.state.type("prime rib")
        dutch.state.searchFoods()
        assertEquals(listOf("Runderentrecote rauw"), dutch.state.shown().map { it.name })
        assertEquals("Beef prime rib raw", (dutch.state.shown().single() as LogRow.OfFood).alsoNamed)
    }

    @Test
    fun aFoodFoundByTheNameItShowsHasNoSecondName() = runTest {
        val screen = screen(lately().apply { nevo = listOf(primeRib) })
        screen.state.loadAll()
        screen.state.type("beef prime")
        screen.state.searchFoods()
        assertNull((screen.state.shown().single() as LogRow.OfFood).alsoNamed)
    }

    @Test
    fun aFoodOfMineAndARecipeAreFoundWithoutAccents() = runTest {
        val crème = product(30, "Crème fraîche", label(300.0, 2.0))
        val screen = screen(lately().apply { catalogue = catalogue + crème; recipes = recipes + RecipeServing(9, "Gebakken courgette à la crème", kcal = 300.0) })
        screen.state.loadAll()
        screen.state.type("creme fraiche")
        screen.state.searchFoods()
        assertEquals(listOf("Crème fraîche"), screen.state.shown().map { it.name })
        screen.state.type("crème fraîche")
        screen.state.searchFoods()
        assertEquals(listOf("Crème fraîche"), screen.state.shown().map { it.name })
        screen.state.type("a la creme")
        screen.state.searchFoods()
        assertEquals(listOf("Gebakken courgette à la crème"), screen.state.shown().map { it.name })
    }

    @Test
    fun aNevoFoodThatIsPickedIsMadeAnIngredientAndPicked() = runTest {
        val server = lately().apply { nevo = listOf(nevoOats) }
        val screen = screen(server)
        screen.state.loadAll()
        screen.state.type("porridge")
        screen.state.searchFoods()

        screen.state.toggle(screen.state.shown().single())
        assertTrue(screen.state.busy)
        advanceUntilIdle()

        assertFalse(screen.state.busy)
        assertEquals(listOf(Pick.OfFood(90, 100.0, "g")), screen.state.picks.toList())
        assertEquals(372, screen.state.pickedKcal)
        assertEquals(listOf("Porridge oats"), screen.state.pickedNames)
    }

    @Test
    fun aNevoFoodThatCouldNotBeAddedIsSaidAndNotPicked() = runTest {
        val server = lately().apply { nevo = listOf(nevoOats); failing["createIngredient"] = AppError("Not now") }
        val screen = screen(server)
        screen.state.loadAll()
        screen.state.type("porridge")
        screen.state.searchFoods()

        screen.state.toggle(screen.state.shown().single())
        advanceUntilIdle()

        assertEquals(emptyList(), screen.state.picks.toList())
        assertEquals(listOf("Could not add the food: Not now."), screen.said.map { it.replace("..", ".") })
        assertFalse(screen.state.busy)
    }

    // --- The time

    @Test
    fun theTimeMovesAnHourAtATimeAndFromAnOddTimeToTheWholeHour() = runTest {
        val screen = screen(lately())
        assertEquals("16:20", screen.state.time)

        screen.state.earlier()
        assertEquals("16:00", screen.state.time)
        screen.state.earlier()
        assertEquals("15:00", screen.state.time)
        screen.state.later()
        screen.state.later()
        assertEquals("17:00", screen.state.time)
        screen.state.later()
        assertEquals("18:00", screen.state.time)
    }

    @Test
    fun theTimeGoesRoundMidnight() = runTest {
        val screen = screen(lately(), LogFoodState.start(date, "00:00"))
        screen.state.earlier()
        assertEquals("23:00", screen.state.time)
        screen.state.later()
        assertEquals("00:00", screen.state.time)
    }

    // --- Logging

    @Test
    fun theFoodsPickedAreLoggedTogetherAsOneGroupAtTheTimeShown() = runTest {
        val screen = screen(lately())
        screen.state.loadAll()
        screen.state.toggle(screen.state.food("Skyr, plain"))
        screen.state.amountOnSheet(screen.state.food("Apple"), "2")
        screen.state.earlier()
        screen.state.earlier()
        var logged = false

        screen.state.log { logged = true }
        assertTrue(screen.state.busy)
        advanceUntilIdle()

        assertEquals(
            listOf(LogFoodsInput(date, "15:00", listOf(MealFoodInput(1, 300.0, "g"), MealFoodInput(2, 2.0, "piece")))),
            screen.server.foodsLogged,
        )
        assertTrue(logged)
        assertEquals(emptyList(), screen.server.combosLogged)
    }

    @Test
    fun aComboAndARecipeAreEachLoggedAsAGroupOfTheirOwnAtTheTime() = runTest {
        val screen = screen(lately())
        screen.state.loadAll()
        screen.state.show(LogTab.COMBOS)
        screen.state.toggle(screen.state.shown().single())
        screen.state.show(LogTab.RECIPES)
        screen.state.toggle(screen.state.shown().last())
        var logged = false

        screen.state.log { logged = true }
        advanceUntilIdle()

        assertEquals(listOf(LogComboInput(date, "16:20", 4)), screen.server.combosLogged)
        assertEquals(listOf(LogRecipeInput(date, "16:20", 8)), screen.server.recipesLogged)
        assertEquals(emptyList(), screen.server.foodsLogged)
        assertTrue(logged)
    }

    @Test
    fun whatALogHandsBackAreTheEntriesItAddedAndNothingLoggedBefore() = runTest {
        val screen = screen(lately())
        screen.state.loadAll()
        screen.state.toggle(screen.state.food("Skyr, plain"))
        screen.state.amountOnSheet(screen.state.food("Apple"), "2")
        var logged: ScannerState.Logged? = null

        screen.state.log { logged = it }
        advanceUntilIdle()

        assertEquals(listOf(2L, 3L), logged?.entryIds, "the entry of the day's earlier group is not in it")
        assertEquals("2 foods", logged?.label)
        assertEquals(120, logged?.kcal)
        assertEquals("2026-11-18", logged?.date)
    }

    @Test
    fun aLogAtTheTimeOfAGroupThatIsThereHandsBackOnlyTheNewEntries() = runTest {
        val screen = screen(lately())
        screen.state.loadAll()
        screen.state.toggle(screen.state.food("Skyr, plain"))
        var logged: ScannerState.Logged? = null

        // The fake day has an entry at 16:20 already, the time logged at: it is not in what comes back.
        screen.state.log { logged = it }
        advanceUntilIdle()

        assertEquals(listOf(2L), logged?.entryIds)
    }

    @Test
    fun aServerThatNamesNoEntriesGivesALogWithNoIdsForTheDiaryToShowNoBarFor() = runTest {
        val screen = screen(lately().apply { namesNoEntries = true })
        screen.state.loadAll()
        screen.state.toggle(screen.state.food("Skyr, plain"))
        var logged: ScannerState.Logged? = null

        screen.state.log { logged = it }
        advanceUntilIdle()

        assertEquals(emptyList(), logged?.entryIds)
    }

    @Test
    fun aLogOfOneFoodOneComboOrOneRecipeIsNamedAfterItAndSeveralThingsByHowManyEntriesTheyMade() = runTest {
        /** What a log hands back after [pick] has picked things on a screen of its own, as the screen is left after a log. */
        suspend fun loggedAfter(pick: LogFoodState.() -> Unit): ScannerState.Logged? {
            val screen = screen(lately())
            screen.state.loadAll()
            screen.state.pick()
            var logged: ScannerState.Logged? = null
            screen.state.log { logged = it }
            advanceUntilIdle()
            return logged
        }

        val combo = loggedAfter { show(LogTab.COMBOS); toggle(shown().single()) }
        val recipe = loggedAfter { show(LogTab.RECIPES); toggle(shown().last()) }
        val food = loggedAfter { toggle(food("Apple")) }
        val several = loggedAfter { toggle(food("Apple")); show(LogTab.RECIPES); toggle(shown().last()) }

        assertEquals(listOf("Afternoon snack", "Chicken traybake", "Apple", "2 foods"), listOf(combo, recipe, food, several).map { it?.label })
        assertEquals(listOf(2L, 3L), combo?.entryIds)
        assertEquals(listOf(2L), recipe?.entryIds)
        assertEquals(listOf(2L, 3L), several?.entryIds, "the food's entry and the recipe's, not the group logged before")
        assertEquals(60 + 420, several?.kcal)
    }

    @Test
    fun nothingPickedLogsNothing() = runTest {
        val screen = screen(lately())
        screen.state.loadAll()
        var logged = false

        screen.state.log { logged = true }
        advanceUntilIdle()

        assertFalse(logged)
        assertEquals(listOf("ingredients", "logged", "combos", "recipes").toSet(), screen.server.asked.toSet())
    }

    @Test
    fun aFailureIsSaidKeepsWhatWasNotLoggedPickedAndAllowsATryAgain() = runTest {
        val server = lately().apply { failing["logCombo"] = AppError("The combo has no foods") }
        val screen = screen(server)
        screen.state.loadAll()
        screen.state.toggle(screen.state.food("Apple"))
        screen.state.show(LogTab.COMBOS)
        screen.state.toggle(screen.state.shown().single())
        screen.state.show(LogTab.RECIPES)
        screen.state.toggle(screen.state.shown().first())
        var logged = false

        screen.state.log { logged = true }
        advanceUntilIdle()

        assertFalse(logged)
        assertFalse(screen.state.busy)
        assertEquals(1, screen.server.foodsLogged.size)
        assertEquals(listOf(Pick.OfCombo(4), Pick.OfRecipe(7)), screen.state.picks.toList(), "the foods went through; the rest is still picked")
        assertEquals(1, screen.said.size)

        server.failing.clear()
        screen.state.log { logged = true }
        advanceUntilIdle()

        assertTrue(logged)
        assertEquals(1, screen.server.foodsLogged.size, "the foods are not logged twice")
        assertEquals(1, screen.server.combosLogged.size)
        assertEquals(1, screen.server.recipesLogged.size)
    }

    @Test
    fun whileOneLoggingRunsAnotherIsNotStarted() = runTest {
        val screen = screen(lately())
        screen.state.loadAll()
        screen.state.toggle(screen.state.food("Apple"))

        screen.state.log {}
        screen.state.log {}
        advanceUntilIdle()

        assertEquals(1, screen.server.foodsLogged.size)
    }

    // --- A combo made of what is picked

    @Test
    fun thePickedFoodsAreSavedAsAComboAndTheComboIsPickedInTheirPlace() = runTest {
        val screen = screen(lately())
        screen.state.loadAll()
        screen.state.toggle(screen.state.food("Skyr, plain"))
        screen.state.amountOnSheet(screen.state.food("Apple"), "2")
        screen.state.show(LogTab.RECIPES)
        screen.state.toggle(screen.state.shown().first())

        screen.state.saveCombo("  Evening snack ")
        advanceUntilIdle()

        assertEquals(listOf(ComboInput("Evening snack", listOf(MealFoodInput(1, 300.0, "g"), MealFoodInput(2, 2.0, "piece")))), screen.server.combosMade)
        assertEquals(listOf(Pick.OfRecipe(7), Pick.OfCombo(50)), screen.state.picks.toList())
        screen.state.show(LogTab.COMBOS)
        assertEquals(listOf("Afternoon snack", "Evening snack"), screen.state.shown().map { it.name })
    }

    @Test
    fun aComboWithoutAFoodOrANameIsNotSaved() = runTest {
        val screen = screen(lately())
        screen.state.loadAll()

        screen.state.saveCombo("Snack")
        screen.state.toggle(screen.state.food("Apple"))
        screen.state.saveCombo("   ")
        advanceUntilIdle()

        assertEquals(emptyList(), screen.server.combosMade)
    }

    @Test
    fun aComboThatCouldNotBeSavedIsSaidAndTheFoodsStayPicked() = runTest {
        val server = lately().apply { failing["createCombo"] = AppError("A combo needs a name") }
        val screen = screen(server)
        screen.state.loadAll()
        screen.state.toggle(screen.state.food("Apple"))

        screen.state.saveCombo("Snack")
        advanceUntilIdle()

        assertEquals(listOf(Pick.OfFood(2, 1.0, "piece")), screen.state.picks.toList())
        assertEquals(1, screen.said.size)
        assertFalse(screen.state.busy)
    }

    // --- Edit food (issue 501)

    /** The new-food form's server for a food being changed: it changes what the log-food server holds, as the real one does. */
    private class ChangingServer(val logServer: FakeServer) : dev.tobins.mealplanner.app.ingredients.NewFoodServer {
        override suspend fun productByBarcode(barcode: String) = error("no lookup of a saved food")
        override suspend fun ownFood(barcode: String) = error("a saved food has no barcode field")
        override suspend fun createIngredient(input: IngredientInput) = error("a saved food is not made again")
        override suspend fun updateIngredient(id: Long, input: IngredientInput): Ingredient {
            val old = logServer.catalogue.first { it.id == id }
            return old.copy(name = input.name, label = input.label, portions = input.portions.orEmpty()).also { made ->
                logServer.catalogue = logServer.catalogue.map { if (it.id == id) made else it }
            }
        }
    }

    @Test
    fun aFoodOpenedChangedAndSavedIsCountedByItsNewValueTheNextTimeItIsLogged() = runTest {
        val screen = screen(lately())
        screen.state.loadAll()
        val row = screen.state.food("Skyr, plain")
        assertTrue(row.editable)
        assertEquals(63 * 3, row.kcal)

        screen.state.edit(row)
        val opened = screen.state.editing!!
        assertEquals(1, opened.id)
        val form = dev.tobins.mealplanner.app.ingredients.NewFoodState(
            ChangingServer(screen.server), this, { Strings.English }, screen.state.ingredients.orEmpty(),
            { made, _ -> screen.state.changed(made) }, { screen.said.toString() },
            dev.tobins.mealplanner.app.ingredients.NewFoodState.start(opened, Strings.English.locale),
        )
        assertEquals("63", form.draft.value(dev.tobins.mealplanner.app.ingredients.LabelValue.ENERGY))
        form.setValue(dev.tobins.mealplanner.app.ingredients.LabelValue.ENERGY, "80")
        form.save(log = false)
        advanceUntilIdle()

        assertNull(screen.state.editing, "the form is closed")
        assertEquals(80 * 3, screen.state.food("Skyr, plain").kcal, "the row shows the new value without a reload")
        screen.state.toggle(screen.state.food("Skyr, plain"))
        screen.state.log {}
        advanceUntilIdle()
        assertEquals(listOf(MealFoodInput(1, 300.0, "g")), screen.server.foodsLogged.single().foods)
        assertEquals(80.0, screen.server.catalogue.first { it.id == 1L }.label?.per100?.kcal, "what the server counts the log by")
    }

    @Test
    fun onlyAFoodOfTheAccountWithValuesOfItsOwnCanBeEdited() = runTest {
        val screen = screen(FakeServer(listOf(skyr, product(5, "Oats", label(370.0, 13.0)).copy(label = null, food = nevoOats)), nevo = listOf(nevoOats)))
        screen.state.loadAll()
        screen.state.type("oat")
        screen.state.searchFoods()

        val rows = screen.state.shown().filterIsInstance<LogRow.OfFood>()
        assertTrue(rows.isNotEmpty())
        assertTrue(rows.none { it.editable }, "a NEVO food, with or without the account's ingredient of it")
        screen.state.edit(rows.first())
        assertNull(screen.state.editFood)
    }

    @Test
    fun theFormOfAFoodBeingChangedIsKeptAndClosedByCancel() = runTest {
        val screen = screen(lately())
        screen.state.loadAll()

        screen.state.edit(screen.state.food("Skyr, plain"))

        assertEquals(1L, screen.state.place.editFood)
        screen.state.cancelNew()
        assertNull(screen.state.editFood)
    }

    @Test
    fun aPickedFoodWhosePortionWasRenamedIsPickedAgainInAUnitItHas() = runTest {
        val bar = product(70, "Protein bar", label(380.0, 35.0)).copy(portions = listOf(Portion("bar", grams = 55.0)))
        val screen = screen(FakeServer(listOf(bar)))
        screen.state.loadAll()
        screen.state.adopt(bar)
        assertEquals(listOf(Pick.OfFood(70, 1.0, "bar")), screen.state.picks.toList())

        screen.state.changed(bar.copy(portions = listOf(Portion("stick", grams = 55.0))))

        assertEquals(listOf(Pick.OfFood(70, 100.0, "g")), screen.state.picks.toList())
    }

    // --- The new-food form

    @Test
    fun aFoodSavedInTheNewFoodFormComesBackPickedInItsStartingAmount() = runTest {
        val screen = screen(lately())
        screen.state.loadAll()
        screen.state.addNew(FoodSource.BARCODE)
        assertEquals(FoodSource.BARCODE, screen.state.newFood)

        screen.state.adopt(product(70, "Protein bar", label(380.0, 35.0), gramsPerPiece = 55.0))

        assertNull(screen.state.newFood)
        assertEquals(listOf(Pick.OfFood(70, 1.0, "piece")), screen.state.picks.toList())
        assertEquals(209, screen.state.pickedKcal)
    }

    @Test
    fun aFoodWithAPortionComesBackPickedAsOnePortion() = runTest {
        val screen = screen(lately())
        screen.state.loadAll()

        screen.state.adopt(product(70, "Protein bar", label(380.0, 35.0)).copy(portions = listOf(Portion("bar", grams = 55.0))))

        assertEquals(listOf(Pick.OfFood(70, 1.0, "bar")), screen.state.picks.toList())
        assertEquals(emptyList(), screen.server.foodsLogged)
    }

    // --- "Save and log" (issue 525)

    @Test
    fun savedToBeLoggedAFoodWithoutAPortionOpensItsAmountSheetAt100GramsAndLogAtLogsTheAmountTyped() = runTest {
        val screen = screen(lately(), LogFoodState.start("2026-11-18", "13:00"))
        screen.state.loadAll()
        screen.state.addNew(FoodSource.TYPED)
        var left = false

        screen.state.adopt(product(70, "Oat bar", label(400.0, 10.0)), log = true)

        assertNull(screen.state.newFood, "the form is closed")
        val sheet = screen.state.sheet!!
        assertEquals("Oat bar", sheet.food.name)
        assertEquals(listOf("100", "g", true, false), listOf(sheet.text, sheet.unit, sheet.selected, sheet.lastTime))
        assertEquals(400, sheet.kcal)
        assertEquals(emptyList(), screen.state.picks.toList(), "nothing is picked before the amount is said")

        "60".forEach(sheet::press)
        screen.state.logFromSheet { left = true }
        advanceUntilIdle()

        assertEquals(listOf(LogFoodsInput("2026-11-18", "13:00", listOf(MealFoodInput(70, 60.0, "g")))), screen.server.foodsLogged)
        assertTrue(left)
    }

    @Test
    fun theFoodNewFoodFoundTheBarcodeOnOpensInItsEditFormWithNothingSavedAndThePicksKept() = runTest {
        val screen = screen(lately())
        screen.state.loadAll()
        screen.state.toggle(screen.state.food("Apple"))
        screen.state.scanned(ScanResult.Read("8712800035626"))
        val picked = screen.state.picks.toList()
        val oatBar = product(9, "Oat bar", label(400.0, 10.0)).copy(portions = listOf(Portion("bar", grams = 40.0)))

        screen.state.editTaken(oatBar)

        assertNull(screen.state.newFood, "the new-food form is closed")
        assertNull(screen.state.scanned)
        assertEquals(oatBar, screen.state.editing, "the oat bar's edit form is open")
        assertNull(screen.state.sheet)
        assertEquals(picked, screen.state.picks.toList(), "what was picked stays")

        screen.state.changed(oatBar.copy(name = "Oat bar, honey"))
        assertNull(screen.state.editing, "saved, it comes back to the list")
        assertEquals(picked, screen.state.picks.toList())
    }

    @Test
    fun savedToBeLoggedAFoodWithAPortionOpensItsSheetAtOnePortion() = runTest {
        val screen = screen(lately())
        screen.state.loadAll()

        screen.state.adopt(product(70, "Protein bar", label(380.0, 35.0)).copy(portions = listOf(Portion("bar", grams = 55.0))), log = true)

        val sheet = screen.state.sheet!!
        assertEquals(listOf("1", "bar", 209), listOf(sheet.text, sheet.unit, sheet.kcal))
        assertTrue(sheet.selected)
    }

    @Test
    fun savedToBeLoggedAFoodWithAPackAndAWeightPerPieceOpensItsSheetAtOnePiece() = runTest {
        val screen = screen(lately())
        screen.state.loadAll()

        screen.state.adopt(product(70, "Wraps", label(300.0, 8.0), gramsPerPiece = 29.0).copy(portions = listOf(Portion("pack", grams = 232.0))), log = true)

        val sheet = screen.state.sheet!!
        assertEquals(listOf("1", "piece"), listOf(sheet.text, sheet.unit))
    }

    @Test
    fun logAtOnTheSheetOfASavedFoodLogsItWithWhatWasPickedBefore() = runTest {
        val screen = screen(lately(), LogFoodState.start("2026-11-18", "13:00"))
        screen.state.loadAll()
        screen.state.toggle(screen.state.food("Apple"))
        var left = false

        screen.state.adopt(product(70, "Oat bar", label(400.0, 10.0)), log = true)
        screen.state.logFromSheet { left = true }
        advanceUntilIdle()

        assertEquals(listOf(MealFoodInput(2, 1.0, "piece"), MealFoodInput(70, 100.0, "g")), screen.server.foodsLogged.single().foods)
        assertEquals(emptyList(), screen.state.picks.toList())
        assertTrue(left)
    }

    @Test
    fun leavingTheSheetOfASavedFoodLogsNothingAndTheFoodStaysInTheCatalogue() = runTest {
        val screen = screen(lately())
        screen.state.loadAll()
        screen.state.type("oat bar")
        screen.state.addNew(FoodSource.TYPED)

        screen.state.adopt(product(70, "Oat bar", label(400.0, 10.0)), log = true)
        screen.state.closeAmount()
        advanceUntilIdle()

        assertNull(screen.state.sheet)
        assertNull(screen.state.newFood, "back on Log food, not in the form")
        assertEquals(emptyList(), screen.server.foodsLogged)
        assertEquals(emptyList(), screen.state.picks.toList())
        assertTrue(screen.state.ingredients.orEmpty().any { it.id == 70L })
        assertEquals("oat bar", screen.state.query, "the search stays, so that the list shows the food")
    }

    @Test
    fun addToTheMealOnTheSheetOfASavedFoodPicksItAndLogsNothing() = runTest {
        val screen = screen(lately())
        screen.state.loadAll()

        screen.state.adopt(product(70, "Oat bar", label(400.0, 10.0)), log = true)
        "50".forEach(screen.state.sheet!!::press)
        screen.state.addFromSheet()

        assertEquals(listOf(Pick.OfFood(70, 50.0, "g")), screen.state.picks.toList())
        assertEquals(emptyList(), screen.server.foodsLogged)
    }

    @Test
    fun whenLoggingFromTheSheetFailsTheSavedFoodStaysPickedAndItIsSaid() = runTest {
        val server = lately().apply { failing["logFoods"] = IllegalStateException("down") }
        val screen = screen(server)
        screen.state.loadAll()
        var left = false

        screen.state.adopt(product(70, "Protein bar", label(380.0, 35.0)).copy(portions = listOf(Portion("bar", grams = 55.0))), log = true)
        screen.state.logFromSheet { left = true }
        advanceUntilIdle()

        assertEquals(listOf(Pick.OfFood(70, 1.0, "bar")), screen.state.picks.toList())
        assertEquals(1, screen.said.size)
        assertFalse(screen.state.busy)
        assertFalse(left)
    }

    @Test
    fun theSheetOfASavedFoodIsKeptForARecreatedActivity() = runTest {
        val screen = screen(lately())
        screen.state.loadAll()
        screen.state.adopt(product(70, "Oat bar", label(400.0, 10.0)), log = true)
        screen.state.sheet!!.press('7')

        val again = screen(lately(), Json.decodeFromString(LogFoodState.Place.serializer(), Json.encodeToString(LogFoodState.Place.serializer(), screen.state.place)))

        assertEquals(listOf("Oat bar", "7", "g"), again.state.sheet!!.let { listOf(it.food.name, it.text, it.unit) })
        assertNull(again.state.newFood)
    }

    @Test
    fun aFoodTypedInTheFormWithANameAndKcalIsLoggedBySaveAndLogAnAmountAndLogAt() = runTest {
        val screen = screen(lately(), LogFoodState.start("2026-11-18", "13:00"))
        screen.state.loadAll()
        screen.state.addNew(FoodSource.TYPED)
        var left = false
        val made = mutableListOf<IngredientInput>()
        val server = object : dev.tobins.mealplanner.app.ingredients.NewFoodServer {
            override suspend fun productByBarcode(barcode: String) = error("nothing is looked up")
            override suspend fun ownFood(barcode: String) = error("a food without a barcode asks nothing")
            override suspend fun createIngredient(input: IngredientInput): Ingredient {
                made += input
                return Ingredient(70, input.name, null, null, null, null, null, false, label = input.label, portions = input.portions.orEmpty())
            }
            override suspend fun updateIngredient(id: Long, input: IngredientInput) = error("a new food is not changed")
        }
        val form = dev.tobins.mealplanner.app.ingredients.NewFoodState(
            server, this, { Strings.English }, screen.state.ingredients.orEmpty(),
            { food, log -> screen.state.adopt(food, log) }, { },
            dev.tobins.mealplanner.app.ingredients.NewFoodState.start(FoodSource.TYPED),
        )

        form.setName("Oat bar")
        form.setValue(dev.tobins.mealplanner.app.ingredients.LabelValue.ENERGY, "400")
        form.save(log = true)
        advanceUntilIdle()
        "45".forEach(screen.state.sheet!!::press)
        screen.state.logFromSheet { left = true }
        advanceUntilIdle()

        assertEquals("Oat bar", made.single().name)
        assertEquals(listOf(LogFoodsInput("2026-11-18", "13:00", listOf(MealFoodInput(70, 45.0, "g")))), screen.server.foodsLogged)
        assertTrue(left)
    }

    @Test
    fun leavingTheNewFoodFormPicksNothing() = runTest {
        val screen = screen(lately())
        screen.state.addNew(FoodSource.TYPED)

        screen.state.cancelNew()

        assertNull(screen.state.newFood)
        assertEquals(emptyList(), screen.state.picks.toList())
    }

    // --- Ready for the next food, and the amount sheet (issue 521)

    /** A protein bar of 55 g, 360 kcal in 100 g, which is counted in bars. */
    private val bar = Ingredient(
        5, "Protein bar", null, null, null, null, null, false,
        label = label(360.0, 36.0, 6.0), portions = listOf(Portion("bar", grams = 55.0)),
    )

    private fun withBar() = lately().apply {
        catalogue = catalogue + bar
        logged = listOf(RecentFood(5, "Protein bar", 1.0, "bar")) + logged
    }

    @Test
    fun openingAsksForTheSearchsFocus() = runTest {
        val screen = screen(lately())

        assertEquals(1, screen.state.searchFocus, "the screen opens with the search focused")
    }

    @Test
    fun afterPlusTheSearchIsEmptyAndAsksForTheFocusAgain() = runTest {
        val screen = screen(lately())
        screen.state.loadAll()
        screen.state.type("skyr")
        val focus = screen.state.searchFocus

        screen.state.toggle(screen.state.food("Skyr, plain"))

        assertEquals("", screen.state.query)
        assertEquals(focus + 1, screen.state.searchFocus)
        assertEquals(listOf(Pick.OfFood(1, 300.0, "g")), screen.state.picks.toList())
        screen.state.toggle(screen.state.food("Skyr, plain"))
        assertEquals(focus + 1, screen.state.searchFocus, "taking a food out again asks nothing")
    }

    @Test
    fun aNameOpensTheSheetWithTheAmountOfLastTimeSelected() = runTest {
        val screen = screen(withBar())
        screen.state.loadAll()

        screen.state.openAmount(screen.state.food("Skyr, plain"))

        val sheet = screen.state.sheet!!
        assertEquals("Skyr, plain", sheet.food.name)
        assertEquals(listOf("300", "g", true, true), listOf(sheet.text, sheet.unit, sheet.selected, sheet.lastTime))
        assertEquals(189, sheet.kcal)
    }

    @Test
    fun theSheetOpensAtTheUnitAndAmountLastLoggedOfEachFoodAndAtItsStartTheFirstTime() = runTest {
        val screen = screen(FakeServer(listOf(skyr, apple, oats, product(4, "Wrap", label(300.0, 8.0), gramsPerPiece = 60.0)), logged = listOf(RecentFood(2, "Apple", 2.0, "piece"), RecentFood(1, "Skyr, plain", 150.0, "g"))))
        screen.state.loadAll()

        fun opens(name: String) = screen.state.run { openAmount(food(name)); sheet!!.let { listOf(it.text, it.unit, it.lastTime) }.also { closeAmount() } }

        assertEquals(listOf("2", "piece", true), opens("Apple"))
        assertEquals(listOf("150", "g", true), opens("Skyr, plain"))
        screen.state.type("wrap")
        assertEquals(listOf("1", "piece", false), opens("Wrap"), "never logged, with a piece: one piece")
        screen.state.type("oats")
        assertEquals(listOf("100", "g", false), opens("Rolled oats"), "never logged, without a piece: as before")
    }

    @Test
    fun theSheetOpensAtTheStartWhenTheUnitLastLoggedIsGoneFromTheFood() = runTest {
        val screen = screen(FakeServer(listOf(skyr, apple), logged = listOf(RecentFood(1, "Skyr, plain", 2.0, "scoop"), RecentFood(2, "Apple", 3.0, "bar"))))
        screen.state.loadAll()

        screen.state.openAmount(screen.state.food("Skyr, plain"))
        assertEquals(listOf("100", "g", false), screen.state.sheet!!.let { listOf(it.text, it.unit, it.lastTime) })
        screen.state.closeAmount()
        screen.state.openAmount(screen.state.food("Apple"))
        assertEquals(listOf("1", "piece", false), screen.state.sheet!!.let { listOf(it.text, it.unit, it.lastTime) })
    }

    @Test
    fun aFoodLoggedBeforeTwentyOthersIsNotRecentButStillStartsAtItsAmountOfLastTime() = runTest {
        val others = (1..20).map { product(100L + it, "Food $it", label(100.0, 5.0), gramsPerPiece = 50.0) }
        val sinceThen = others.reversed().map { RecentFood(it.id, it.name, 3.0, "piece") }
        val screen = screen(FakeServer(listOf(skyr, apple, oats) + others, logged = sinceThen + RecentFood(2, "Apple", 2.0, "piece") + RecentFood(1, "Skyr, plain", 150.0, "g")))
        screen.state.loadAll()

        assertEquals(sinceThen.map { it.name }, screen.state.shown().map { it.name }, "Recent holds the 20 logged last")
        fun opens(name: String) = screen.state.run { openAmount(food(name)); sheet!!.let { listOf(it.text, it.unit, it.lastTime) }.also { closeAmount() } }
        screen.state.type("apple")
        assertEquals(listOf("2", "piece", true), opens("Apple"))
        screen.state.type("skyr")
        assertEquals(listOf("150", "g", true), opens("Skyr, plain"))
        screen.state.toggle(screen.state.food("Skyr, plain"))
        assertEquals(listOf(Pick.OfFood(1, 150.0, "g")), screen.state.picks.toList(), "its plus picks it in that amount too")
    }

    @Test
    fun addToTheMealPicksTheAmountEmptiesTheSearchAndClosesTheSheet() = runTest {
        val screen = screen(withBar())
        screen.state.loadAll()
        screen.state.type("skyr")
        screen.state.openAmount(screen.state.food("Skyr, plain"))
        val focus = screen.state.searchFocus
        "200".forEach(screen.state.sheet!!::press)

        screen.state.addFromSheet()

        assertNull(screen.state.sheet)
        assertEquals("", screen.state.query)
        assertEquals(focus + 1, screen.state.searchFocus)
        assertEquals(listOf(Pick.OfFood(1, 200.0, "g")), screen.state.picks.toList())
        assertEquals(126, screen.state.pickedKcal)

        // Opened again, it shows the amount picked, and adding replaces it.
        screen.state.openAmount(screen.state.food("Skyr, plain"))
        assertEquals("200", screen.state.sheet!!.text)
        assertFalse(screen.state.sheet!!.lastTime, "200 g is what is picked, not what was logged last time")
        screen.state.sheet!!.press('5')
        screen.state.addFromSheet()
        assertEquals(listOf(Pick.OfFood(1, 5.0, "g")), screen.state.picks.toList())
    }

    @Test
    fun cancelPicksNothingAndLeavesTheFocusAlone() = runTest {
        val screen = screen(withBar())
        screen.state.loadAll()
        screen.state.openAmount(screen.state.food("Apple"))
        val focus = screen.state.searchFocus

        screen.state.closeAmount()

        assertNull(screen.state.sheet)
        assertEquals(focus, screen.state.searchFocus, "asking for the focus would scroll the list under the next press")
        assertEquals(emptyList(), screen.state.picks.toList())
    }

    @Test
    fun logAtLogsWhatWasPickedAndThisFoodTogether() = runTest {
        val screen = screen(withBar())
        screen.state.loadAll()
        screen.state.toggle(screen.state.food("Apple"))
        screen.state.openAmount(screen.state.food("Skyr, plain"))
        "250".forEach(screen.state.sheet!!::press)
        var logged = false

        screen.state.logFromSheet { logged = true }
        advanceUntilIdle()

        assertTrue(logged)
        assertEquals(
            listOf(LogFoodsInput(date, "16:20", listOf(MealFoodInput(2, 1.0, "piece"), MealFoodInput(1, 250.0, "g")))),
            screen.server.foodsLogged,
        )
        assertNull(screen.state.sheet)
        assertEquals(emptyList(), screen.state.picks.toList())
    }

    @Test
    fun aFoodCountedInAPortionIsLoggedAs150Grams() = runTest {
        val screen = screen(withBar())
        screen.state.loadAll()
        screen.state.openAmount(screen.state.food("Protein bar"))
        val sheet = screen.state.sheet!!
        assertEquals(listOf("1", "bar", 198), listOf(sheet.text, sheet.unit, sheet.kcal))

        sheet.choose("g")
        "150".forEach(sheet::press)
        assertEquals(540, sheet.kcal)
        screen.state.logFromSheet {}
        advanceUntilIdle()

        assertEquals(listOf(MealFoodInput(5, 150.0, "g")), screen.server.foodsLogged.single().foods)
        assertEquals("150 g", foodAmount(150.0, "g", Strings.English), "the diary says an entry's amount so")
    }

    @Test
    fun anAmountHeavierThanTheServerTakesIsNeitherAddedNorLogged() = runTest {
        val screen = screen(withBar())
        screen.state.loadAll()
        screen.state.openAmount(screen.state.food("Protein bar"))
        val sheet = screen.state.sheet!!
        "91".forEach(sheet::press)
        assertTrue(sheet.tooMuch, "91 bars of 55 g weigh 5005 g, more than ${MealFoodInput.MAX_GRAMS} g")
        assertFalse(sheet.ready)

        screen.state.addFromSheet()
        screen.state.logFromSheet {}
        advanceUntilIdle()
        assertEquals(sheet, screen.state.sheet, "the sheet stays open")
        assertEquals(emptyList(), screen.state.picks.toList())
        assertEquals(emptyList(), screen.server.foodsLogged)

        sheet.erase()
        assertFalse(sheet.tooMuch)
        assertTrue(sheet.ready)
    }

    @Test
    fun aNevoFoodFromTheSheetIsMadeAnIngredientThenPickedInTheAmount() = runTest {
        val server = lately().apply { nevo = listOf(nevoOats) }
        val screen = screen(server)
        screen.state.loadAll()
        screen.state.type("porridge")
        screen.state.searchFoods()

        screen.state.openAmount(screen.state.food("Porridge oats"))
        assertEquals(listOf("100", "g", false), screen.state.sheet!!.let { listOf(it.text, it.unit, it.lastTime) })
        assertEquals(372, screen.state.sheet!!.kcal)
        "40".forEach(screen.state.sheet!!::press)
        screen.state.addFromSheet()
        advanceUntilIdle()

        assertEquals(listOf(Pick.OfFood(90, 40.0, "g")), screen.state.picks.toList())
        assertNull(screen.state.sheet)
        assertEquals("", screen.state.query)
    }

    @Test
    fun theSheetIsKeptForAReCreatedActivity() = runTest {
        val screen = screen(withBar())
        screen.state.loadAll()
        screen.state.openAmount(screen.state.food("Protein bar"))
        screen.state.sheet!!.choose("g")
        screen.state.sheet!!.press('9')

        val json = Json
        val place = json.decodeFromString(LogFoodState.Place.serializer(), json.encodeToString(LogFoodState.Place.serializer(), screen.state.place))
        val again = screen(screen.server, place).state

        assertEquals(listOf("9", "g", false), again.sheet!!.let { listOf(it.text, it.unit, it.selected) })
        assertEquals("Protein bar", again.sheet!!.food.name)
    }

    // --- Scan

    @Test
    fun aScanOpensTheNewFoodFormWithWhatItCameTo() = runTest {
        val screen = screen(lately())

        screen.state.scanned(ScanResult.Read("8712345678906"))
        assertEquals(FoodSource.BARCODE, screen.state.newFood)
        assertEquals(ScanResult.Read("8712345678906"), screen.state.scanned)
        val json = Json
        assertEquals(screen.state.place, json.decodeFromString(LogFoodState.Place.serializer(), json.encodeToString(LogFoodState.Place.serializer(), screen.state.place)))

        screen.state.cancelNew()
        assertNull(screen.state.newFood)
        assertNull(screen.state.scanned, "the form opened again by hand does not take the scan again")
        screen.state.scanned(ScanResult.Refused)
        assertEquals(ScanResult.Refused, screen.state.scanned)
    }

    // --- What a re-created activity keeps

    @Test
    fun thePlaceKeepsTheTimeTheListTheSearchAndWhatIsPicked() = runTest {
        val screen = screen(lately())
        screen.state.loadAll()
        screen.state.toggle(screen.state.food("Apple"))
        screen.state.later()
        screen.state.show(LogTab.COMBOS)
        screen.state.type("snack")
        screen.state.addNew(FoodSource.TYPED)

        val json = Json
        val place = json.decodeFromString(LogFoodState.Place.serializer(), json.encodeToString(LogFoodState.Place.serializer(), screen.state.place))

        assertEquals(screen.state.place, place)
        assertEquals(LogFoodState.Place(date, "17:00", LogTab.COMBOS, "snack", listOf(Pick.OfFood(2, 1.0, "piece")), FoodSource.TYPED), place)
    }

    // --- The scanner (issue 523)

    @Test
    fun scanHandsTheFoodsPickedToTheScannerAndTakesThemBackWithWhatItScanned() = runTest {
        val screen = screen(lately())
        screen.state.loadAll()
        screen.state.toggle(screen.state.food("Apple"))
        screen.state.show(LogTab.COMBOS)
        screen.state.toggle(screen.state.shown().single())

        val start = screen.state.toScanner()!!

        assertEquals(listOf(ScannerState.Waiting(apple, 1.0, "piece")), start.waiting)
        assertEquals(ScannerState.OnLogFood(1, 78 + 63), start.logFood, "the combo stays on Log food and is counted there")
        assertEquals("16:20", start.time)
        assertEquals(listOf(Pick.OfCombo(4)), screen.state.picks.toList(), "the apple is the scanner's while it is open")

        screen.state.fromScanner(listOf(Pick.OfFood(2, 2.0, "piece"), Pick.OfFood(1, 150.0, "g")))

        assertEquals(listOf(Pick.OfCombo(4), Pick.OfFood(2, 2.0, "piece"), Pick.OfFood(1, 150.0, "g")), screen.state.picks.toList())
    }

    @Test
    fun aFoodTheScannerHoldsInTwoUnitsThatCannotBeAddedIsPickedInBothCountedAndLoggedAsTwoEntries() = runTest {
        val scooped = skyr.copy(portions = listOf(Portion("scoop")))
        val screen = screen(FakeServer(listOf(scooped, apple), logged = listOf(RecentFood(1, "Skyr, plain", 300.0, "g"))))
        screen.state.loadAll()

        screen.state.fromScanner(listOf(Pick.OfFood(1, 200.0, "g"), Pick.OfFood(1, 2.0, "scoop"), Pick.OfFood(2, 1.0, "piece")), back = false)

        assertEquals(listOf("Skyr, plain", "Apple"), screen.state.pickedNames, "a food in two units is named once")
        assertEquals(126 + 78, screen.state.pickedKcal, "the scoops weigh nothing known and count no kcal")
        assertTrue(screen.state.isPicked(screen.state.food("Skyr, plain")))

        screen.state.log {}
        advanceUntilIdle()

        assertEquals(
            listOf(MealFoodInput(1, 200.0, "g"), MealFoodInput(1, 2.0, "scoop"), MealFoodInput(2, 1.0, "piece")),
            screen.server.foodsLogged.single().foods,
        )
    }

    @Test
    fun theRowOfAFoodPickedInTwoUnitsShowsBothAmountsAndCountsBoth() = runTest {
        val scooped = skyr.copy(portions = listOf(Portion("scoop")))
        val screen = screen(FakeServer(listOf(scooped), logged = listOf(RecentFood(1, "Skyr, plain", 300.0, "g"))))
        screen.state.loadAll()
        screen.state.fromScanner(listOf(Pick.OfFood(1, 200.0, "g"), Pick.OfFood(1, 2.0, "scoop")), back = false)

        val row = screen.state.food("Skyr, plain") as LogRow.OfFood

        assertEquals(listOf(200.0 to "g", 2.0 to "scoop"), listOf(row.amount to row.unit) + row.also.map { it.amount to it.unit })
        assertEquals(126, row.kcal, "the kcal are those of the amounts that can be counted, as the footer counts them")
        assertNull(row.grams, "one weight does not stand for two amounts")
    }

    @Test
    fun aFoodPickedInTwoUnitsIsTakenOutAndReplacedInBothWhenItsRowIsToggledOrItsSheetAddsIt() = runTest {
        val scooped = skyr.copy(portions = listOf(Portion("scoop")))
        val screen = screen(FakeServer(listOf(scooped), logged = listOf(RecentFood(1, "Skyr, plain", 300.0, "g"))))
        screen.state.loadAll()
        screen.state.fromScanner(listOf(Pick.OfFood(1, 200.0, "g"), Pick.OfFood(1, 2.0, "scoop")), back = false)

        screen.state.amountOnSheet(screen.state.food("Skyr, plain"), "150")

        assertEquals(listOf(Pick.OfFood(1, 150.0, "g")), screen.state.picks.toList(), "the sheet's amount is in place of both")

        screen.state.fromScanner(listOf(Pick.OfFood(1, 200.0, "g"), Pick.OfFood(1, 2.0, "scoop")), back = false)
        screen.state.toggle(screen.state.food("Skyr, plain"))

        assertEquals(emptyList(), screen.state.picks.toList(), "unpicking the row takes both out")
    }

    // --- Usual around the hour (issue 527)

    @Test
    fun aUsualFoodStandsAboveAFoodLoggedLaterAndShowsOnceInItsAmount() = runTest {
        val server = lately().apply { usualAt = mapOf("16:00" to listOf(usualSkyr().copy(name = "Rolled oats", items = listOf(UsualItem(3, "Rolled oats", 40.0, "g"))))) }
        val screen = screen(server)

        screen.state.loadAll()
        screen.state.loadUsual()

        assertEquals(listOf("Rolled oats", "Skyr, plain", "Apple"), screen.state.shown().map { it.name }, "the usual food first, the others by when they were logged")
        assertEquals(1, screen.state.usualCount)
        assertEquals("16:00", screen.state.usualHour)
        assertEquals(40.0, screen.state.food("Rolled oats").amount)
    }

    @Test
    fun aFoodThatIsUsualAndRecentShowsOnceAmongTheUsualOnesInTheAmountOfLastTime() = runTest {
        val screen = screen(lately().apply { usualAt = mapOf("16:00" to listOf(usualSkyr())) })

        screen.state.loadAll()
        screen.state.loadUsual()

        assertEquals(listOf("Skyr, plain", "Apple"), screen.state.shown().map { it.name })
        assertEquals(1, screen.state.usualCount)
        assertEquals(200.0, screen.state.food("Skyr, plain").amount, "the usual amount, not the one of the latest entry")
    }

    @Test
    fun anotherHourGivesAnotherOrder() = runTest {
        val apple = UsualFood("Apple", false, listOf(UsualItem(2, "Apple", 1.0, "piece")), 78.0)
        val server = lately().apply { usualAt = mapOf("16:00" to listOf(usualSkyr()), "15:00" to listOf(apple, usualSkyr())) }
        val screen = screen(server)
        screen.state.loadAll()
        screen.state.loadUsual()
        assertEquals(listOf("Skyr, plain", "Apple"), screen.state.shown().map { it.name })

        screen.state.earlier() // 16:20 to 16:00
        screen.state.earlier()
        assertEquals(0, screen.state.usualCount, "the answer for 16:00 is not used for 15:00")
        screen.state.loadUsual()

        assertEquals("15:00", screen.state.usualHour)
        assertEquals(listOf("Apple", "Skyr, plain"), screen.state.shown().map { it.name })
        assertEquals(2, screen.state.usualCount)
        assertEquals("2026-11-18 15:00", server.asked.last { it.startsWith("usual") }.removePrefix("usual "), "asked for the day and hour logged at")
    }

    @Test
    fun withNothingUsualAroundTheHourThereIsNoSectionAndTheOrderIsTheLastLoggedFirst() = runTest {
        val screen = screen(lately())
        screen.state.loadAll()
        screen.state.loadUsual()

        assertEquals(0, screen.state.usualCount)
        assertEquals(listOf("Skyr, plain", "Apple"), screen.state.shown().map { it.name })
    }

    @Test
    fun aUsualComboIsTheAccountsComboOfThatNameAndOneThatIsGoneIsLeftOut() = runTest {
        val combo = UsualFood("Afternoon snack", true, listOf(UsualItem(2, "Apple", 1.0, "piece")), 78.0)
        val gone = UsualFood("Old combo", true, listOf(UsualItem(2, "Apple", 1.0, "piece")), 78.0)
        val screen = screen(lately().apply { usualAt = mapOf("16:00" to listOf(combo, gone)) })

        screen.state.loadAll()
        screen.state.loadUsual()

        val first = screen.state.shown().first()
        assertEquals("Afternoon snack", first.name)
        assertEquals(Pick.OfCombo(4), first.pick)
        assertEquals(1, screen.state.usualCount)
    }

    @Test
    fun theUsualFoodsAreOnlyOnTheFirstTabAndNotInASearch() = runTest {
        val screen = screen(lately().apply { usualAt = mapOf("16:00" to listOf(usualSkyr())) })
        screen.state.loadAll()
        screen.state.loadUsual()

        screen.state.show(LogTab.COMBOS)
        assertEquals(0, screen.state.usualCount)
        screen.state.show(LogTab.RECENT)
        screen.state.type("sky")
        assertEquals(0, screen.state.usualCount)
    }

    @Test
    fun aFailedAskForTheUsualFoodsLeavesTheListAsItWas() = runTest {
        val server = lately().apply { usualAt = mapOf("16:00" to listOf(usualSkyr())); failing["usual 2026-11-18 16:00"] = RuntimeException("down") }
        val screen = screen(server)

        screen.state.loadAll()
        screen.state.loadUsual()

        assertEquals(0, screen.state.usualCount)
        assertEquals(listOf("Skyr, plain", "Apple"), screen.state.shown().map { it.name })
    }

    @Test
    fun tryAgainAfterTheUsualFoodsFailedToLoadAsksForThemAgain() = runTest {
        val key = "usual 2026-11-18 16:00"
        val server = lately().apply { usualAt = mapOf("16:00" to listOf(usualSkyr())); failing[key] = RuntimeException("down") }
        val screen = screen(server)
        screen.state.loadAll()
        screen.state.loadUsual()
        assertEquals(0, screen.state.usualCount)

        server.failing.remove(key)
        screen.state.reload()
        screen.state.loadAll()
        advanceUntilIdle()

        assertEquals(2, server.asked.count { it == key }, "asked again for the hour logged at")
        assertEquals(1, screen.state.usualCount)
        assertEquals(listOf("Skyr, plain", "Apple"), screen.state.shown().map { it.name })
    }
}
