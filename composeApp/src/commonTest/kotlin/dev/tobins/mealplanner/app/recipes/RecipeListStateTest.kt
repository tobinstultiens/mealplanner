package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.MappedLine
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.recipes.IngredientLine
import dev.tobins.mealplanner.api.RecipeCost
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeKind
import dev.tobins.mealplanner.api.RecipeNutrition
import dev.tobins.mealplanner.api.RecipeSource
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.app.ScreenMemory
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.ui.Load
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What "My recipes" says to the person, each sentence staying up for [shownFor] ms. */
private class FakeListVoice(val shownFor: Long = 4000) : RecipeListVoice {
    val said = mutableListOf<String>()

    override suspend fun say(sentence: String) {
        said += sentence
        delay(shownFor)
    }
}

/**
 * A recipe of mine as "My recipes" lists it: a meal for two with 500 kcal and 30 g protein a serving, [regular] euros a serving,
 * [withOffers] with this week's offers, [uncounted] ingredients the numbers leave out.
 */
private fun myRecipe(
    id: Long,
    title: String,
    kind: RecipeKind = RecipeKind.MEAL,
    servings: Int? = 2,
    tags: List<String> = emptyList(),
    regular: Double = 2.10,
    withOffers: Double = regular,
    uncounted: Int = 0,
    amounts: Boolean = true,
    ingredients: List<String> = emptyList(),
) = RecipeSummary(
    id, title, "Dinner", tags, servings, RecipeSource.COOKING_SITE, kind, plannable = amounts,
    nutrition = if (!amounts) null else RecipeNutrition(
        Nutrition(500.0, 30.0, 20.0, 5.0, 50.0, 6.0, 8.0, 600.0),
        complete = uncounted == 0, approximate = false, uncounted = List(uncounted) { "line $it" },
    ),
    cost = RecipeCost(regular, withOffers),
    ingredientNames = ingredients,
)

/** What the Recipes tab's part "My recipes" loads, sends and shows while that runs or fails, without drawing it. */
@OptIn(ExperimentalCoroutinesApi::class)
class RecipeListStateTest {
    private val soup = bankRecipe(1, "Soup")
    private val stew = bankRecipe(2, "Stew", inRotation = false)
    private val mine = bankRecipe(3, "Mine", source = RecipeSource.MANUAL)

    private class FakeServer(var recipes: List<RecipeSummary>) : FakeCookingSite(), RecipeListServer {
        override suspend fun recipes() = call("recipes") { recipes }
        override suspend fun removeRecipes(ids: List<Long>) = call("remove $ids") {
            recipes = recipes.filter { it.id !in ids }
            recipes
        }

        /** The recipes deleted from their page a moment ago, which the server can bring back. */
        val deleted = mutableListOf<RecipeSummary>()

        override suspend fun recipe(id: Long) = call("recipe $id") { full.getOrElse(id) { detailOf(recipes.first { it.id == id }) } }

        /** Recipes with ingredients, by id; a recipe not in it has none. */
        val full = mutableMapOf<Long, RecipeDetail>()

        override suspend fun restore(id: Long) = call("restore $id") {
            val back = deleted.first { it.id == id }
            deleted -= back
            recipes = recipes + back
            detailOf(back)
        }
    }

    private class Screen(val state: RecipeListState, val voice: FakeListVoice, val changed: () -> Int)

    private fun TestScope.screen(server: FakeServer, memory: ScreenMemory = ScreenMemory()): Screen {
        val voice = FakeListVoice()
        var changed = 0
        return Screen(RecipeListState(server, this, memory, { Strings.English }, voice, onChanged = { changed++ }), voice) { changed }
    }

    @Test
    fun myRecipesAreLoadedAndKept() = runTest {
        val memory = ScreenMemory()
        val server = FakeServer(listOf(soup, stew))
        val screen = screen(server, memory)
        assertEquals(Load.Loading, screen.state.recipes)

        screen.state.refresh()

        assertEquals(Load.Ready(listOf(soup, stew)), screen.state.recipes)
        assertEquals(Load.Ready(listOf(soup, stew)), screen(server, memory).state.recipes, "a screen that comes back starts from them")
    }

    @Test
    fun aFailedRefreshKeepsWhatWasShownAndSaysItMayBeOutOfDate() = runTest {
        val server = FakeServer(listOf(soup))
        val screen = screen(server)
        screen.state.refresh()
        server.failing["recipes"] = IOException("Unable to resolve host")

        screen.state.refresh()

        assertEquals(Load.Ready(listOf(soup)), screen.state.recipes)
        assertTrue(screen.state.loaded.refreshFailed)
    }

    @Test
    fun aFailedFirstLoadShowsWhy() = runTest {
        val server = FakeServer(listOf(soup))
        server.failing["recipes"] = IOException("Unable to resolve host")
        val screen = screen(server)

        screen.state.refresh()

        assertTrue(screen.state.recipes is Load.Failed)
    }

    @Test
    fun aSecondChangeWhileOneRunsIsNotSent() = runTest {
        val server = FakeServer(listOf(soup, stew))
        val screen = screen(server)
        screen.state.refresh()
        server.asked.clear()

        screen.state.removeFromMine(listOf(soup))
        screen.state.removeFromMine(listOf(stew))
        advanceUntilIdle()

        assertEquals(listOf("remove [1]"), server.asked)
    }

    @Test
    fun aChangeThatFailsKeepsMyRecipesAndSelectingAndSaysSo() = runTest {
        val server = FakeServer(listOf(soup, stew))
        val screen = screen(server)
        screen.state.refresh()
        server.failing["remove [1]"] = AppError("The server is busy.")

        screen.state.removeFromMine(listOf(soup))
        advanceUntilIdle()

        assertEquals(Load.Ready(listOf(soup, stew)), screen.state.recipes)
        assertEquals(0, screen.changed(), "the selection is kept")
        assertEquals(listOf("Could not remove: The server is busy."), screen.voice.said)
        assertFalse(screen.state.acting)
    }

    @Test
    fun onlyRecipesOfTheCookingSiteGoBackToTheBankAndTheOthersAreCounted() = runTest {
        val server = FakeServer(listOf(soup, stew, mine))
        val screen = screen(server)
        screen.state.refresh()

        screen.state.removeFromMine(listOf(soup, mine))
        advanceUntilIdle()

        assertEquals(listOf("recipes", "remove [1]"), server.asked)
        assertEquals(Load.Ready(listOf(stew, mine)), screen.state.recipes)
        assertEquals(1, screen.changed())
        assertEquals(listOf("1 recipe is back in the bank. 1 recipe made or changed in the app stays: delete it from its page."), screen.voice.said)
    }

    @Test
    fun whenNoneCanGoBackNothingIsAskedAndItIsSaid() = runTest {
        val server = FakeServer(listOf(soup, mine))
        val screen = screen(server)
        screen.state.refresh()
        server.asked.clear()

        screen.state.removeFromMine(listOf(mine))
        advanceUntilIdle()

        assertTrue(server.asked.isEmpty())
        assertEquals(0, screen.changed())
        assertEquals(1, screen.voice.said.size)
        assertTrue(screen.voice.said.single().startsWith("Nothing was removed"))
    }

    @Test
    fun aRemovalThatFailsSaysSo() = runTest {
        val server = FakeServer(listOf(soup))
        val screen = screen(server)
        screen.state.refresh()
        server.failing["remove [1]"] = AppError("It is in this week's plan.")

        screen.state.removeFromMine(listOf(soup))
        advanceUntilIdle()

        assertEquals(Load.Ready(listOf(soup)), screen.state.recipes)
        assertEquals(listOf("Could not remove: It is in this week's plan."), screen.voice.said)
    }

    private val traybake = myRecipe(1, "Chicken and leek traybake", tags = listOf("oven"), regular = 4.50, withOffers = 2.10)
    private val salmon = myRecipe(2, "Salmon, potatoes and green beans", regular = 6.40, withOffers = 3.40, ingredients = listOf("zalmfilet", "Salmon fillet", "dille"))
    private val lentils = myRecipe(3, "Lentil soup with spinach", tags = listOf("vegetarian"), regular = 0.95)
    private val coconut = myRecipe(4, "Coconut chicken with spinach", uncounted = 1)
    private val oats = myRecipe(5, "Overnight oats with blueberries", kind = RecipeKind.COMPONENT, regular = 1.10)
    private val tuna = myRecipe(6, "Tuna pasta salad", servings = null)
    private val draft = myRecipe(7, "Harissa stew", amounts = false)
    private val all = listOf(traybake, salmon, lentils, coconut, oats, tuna, draft)

    private suspend fun TestScope.loaded(): RecipeListState = screen(FakeServer(all)).state.also { it.refresh() }

    @Test
    fun theCountsAreUnknownUntilMyRecipesAreLoaded() = runTest {
        val screen = screen(FakeServer(all))
        assertNull(screen.state.count, "the part shows no number yet")
        assertEquals(0, screen.state.count(MineFilter.ALL))

        screen.state.refresh()

        assertEquals(7, screen.state.count)
    }

    @Test
    fun eachFilterLeavesItsRecipesAndCountsThem() = runTest {
        val state = loaded()

        assertEquals(all, state.shown(MineFilter.ALL, ""))
        // On offer: this week's offers take something off a serving.
        assertEquals(listOf(traybake, salmon), state.shown(MineFilter.ON_OFFER, ""))
        // Meals: the oats are a building block, not a meal.
        assertEquals(all - oats, state.shown(MineFilter.MEALS, ""))
        // To check: what the ranking of this week leaves out or cannot count.
        assertEquals(listOf(coconut, tuna, draft), state.shown(MineFilter.TO_CHECK, ""))
        assertEquals(listOf(7, 2, 6, 3), MineFilter.entries.map { state.count(it) })
    }

    @Test
    fun theSearchFindsANameOrATagWhateverTheCaseAndKeepsTheFilter() = runTest {
        val state = loaded()

        assertEquals(listOf(lentils, coconut), state.shown(MineFilter.ALL, " SPINACH "))
        assertEquals(listOf(lentils), state.shown(MineFilter.ALL, "vegetarian"))
        assertEquals(listOf(traybake), state.shown(MineFilter.ON_OFFER, "chicken"), "the coconut chicken has no offer")
        assertEquals(listOf(coconut), state.shown(MineFilter.TO_CHECK, "chicken"))
        assertEquals(emptyList(), state.shown(MineFilter.ALL, "pizza"))
        // The counts of the filters are of all my recipes, whatever is typed.
        assertEquals(2, state.count(MineFilter.ON_OFFER))
    }

    @Test
    fun theSearchFindsAnIngredientByTheLinesTextOrItsFoodAndAWordInNothingFindsNone() = runTest {
        val state = loaded()

        // "dille" is only in the text of a line; "fillet" only in the name of the food it is linked to; neither is in a name or tag.
        assertEquals(listOf(salmon), state.shown(MineFilter.ALL, "dille"))
        assertEquals(listOf(salmon), state.shown(MineFilter.ALL, " FILLET "))
        assertEquals(listOf(salmon), state.shown(MineFilter.ON_OFFER, "zalm"))
        assertEquals(emptyList(), state.shown(MineFilter.MEALS, "truffel"))
    }

    @Test
    fun aRecipeThatIsNotRankedSaysWhyInPlaceOfItsNumbers() = runTest {
        val t = Strings.English
        assertEquals("1 ingredient is not counted", coconut.mineFacts(t))
        assertEquals("2 ingredients are not counted", myRecipe(8, "Two", uncounted = 2).mineFacts(t))
        assertEquals("No number of servings", tuna.mineFacts(t))
        assertEquals("No amounts yet", draft.mineFacts(t))
        assertEquals("Geen aantal porties", tuna.mineFacts(Strings.Dutch))
        // A ranked recipe has its numbers and cost; one that is no meal says so.
        assertEquals("500 kcal · 30 g protein · €2.10", traybake.mineFacts(t))
        assertEquals("500 kcal · 30 g protein · €1.10 · not a meal", oats.mineFacts(t))
        assertNull(traybake.check())
        // This week's saving, as the row's tag shows it.
        assertEquals(2.40, traybake.savingThisWeek()!!, 0.001)
        assertNull(lentils.savingThisWeek())
    }

    /** Issue 538: the time a recipe takes stands after its cost, in minutes or in hours from an hour on. */
    @Test
    fun aRecipesTimeStandsAfterItsCost() {
        // A number and its unit are joined by a space that does not break.
        assertEquals("500 kcal · 30 g protein · €2.10 · 45\u00A0min", traybake.copy(minutes = 45).mineFacts(Strings.English))
        assertEquals("500 kcal · 30 g eiwit · €1,10 · 1\u00A0u 30\u00A0min · geen maaltijd", oats.copy(minutes = 90).mineFacts(Strings.Dutch))
        assertEquals(listOf("59 min", "1 h", "2 h 5 min", "166 h 39 min"), listOf(59, 60, 125, 9999).map { timeText(Strings.English, it).replace('\u00A0', ' ') })
    }

    @Test
    fun aRemovalTheServerMadeWithoutAnAnswerInTimeIsNotSaidToHaveFailedAndMyRecipesAreAskedForAgain() = runTest {
        val server = FakeServer(listOf(soup, stew))
        val screen = screen(server)
        screen.state.refresh()
        server.asked.clear()
        // The server puts it back in the bank, but answers after the app's 30 seconds (issue 437).
        server.tooLate += "remove [1]"

        screen.state.removeFromMine(listOf(soup))
        advanceUntilIdle()

        assertEquals(listOf("remove [1]", "recipes", "recipes"), server.asked)
        assertEquals(listOf(2L), (screen.state.recipes as Load.Ready).value.map { it.id }, "my recipes as the server has them")
        assertEquals(listOf("No answer from the server. This page shows what is saved now."), screen.voice.said)
    }

    @Test
    fun copyOneOfMineHandsOverTheRecipeAsANewOneAndSendsNothingButTheReading() = runTest {
        val rice = MappedLine(IngredientLine(200.0, "g", null, null, "rice", "Base"), 7L, "Rice", null)
        val sauce = MappedLine(IngredientLine(1.0, "tbsp", null, null, "soy sauce", "Sauce"), null, null, null)
        val server = FakeServer(listOf(soup, mine)).apply {
            full[3] = RecipeDetail(mine.copy(tags = listOf("quick"), servings = 4), listOf(rice, sauce), "Boil it.", emptyList())
        }
        val screen = screen(server)
        screen.state.refresh()
        server.asked.clear()
        val opened = mutableListOf<RecipeDraft>()

        screen.state.copy(mine) { opened += it }
        screen.state.copy(soup) { opened += it }
        advanceUntilIdle()

        assertEquals(listOf("recipe 3"), server.asked, "a second choice while the first runs sends nothing, and nothing is saved")
        val draft = opened.single()
        assertEquals("Mine (copy)", draft.title)
        assertEquals("4", draft.servings)
        assertEquals(listOf("quick"), draft.tags)
        assertEquals("Boil it.", draft.instructions)
        assertEquals(listOf("Base", "Sauce"), draft.rows.map { it.group })
        assertEquals(listOf("rice", "soy sauce"), draft.rows.map { it.text })
        assertEquals(listOf(7L, null), draft.rows.map { it.ingredientId })
        assertEquals(listOf("Soup", "Mine"), (screen.state.recipes as Load.Ready).value.map { it.title }, "my recipes are as they were")
        assertEquals(0, screen.changed())
    }

    @Test
    fun undoOfADeletionBringsTheRecipeBackListsItAndOpensIt() = runTest {
        val server = FakeServer(listOf(soup)).apply { deleted += stew }
        val screen = screen(server)
        screen.state.refresh()
        var opened: Long? = null

        screen.state.restore(RecipeUndoOffer.Deleted(2, "Stew")) { opened = it }
        advanceUntilIdle()

        assertEquals(2L, opened)
        assertEquals(listOf("Soup", "Stew"), (screen.state.recipes as Load.Ready).value.map { it.title })
        assertEquals(1, screen.changed())
    }

    @Test
    fun anUndoTappedWhileAnotherChangeIsOnItsWayIsSentOnceThatOneHasEnded() = runTest {
        val server = FakeServer(listOf(soup)).apply { deleted += stew }
        val screen = screen(server)
        screen.state.refresh()
        server.asked.clear()
        var opened: Long? = null

        screen.state.removeFromMine(listOf(soup))
        runCurrent()
        screen.state.restore(RecipeUndoOffer.Deleted(2, "Stew")) { opened = it }
        runCurrent()
        assertEquals(listOf("remove [1]"), server.asked, "the Undo waits for the removal on its way")
        advanceUntilIdle()

        assertEquals(listOf("remove [1]", "restore 2", "recipes"), server.asked)
        assertEquals(2L, opened)
        assertEquals(listOf("Stew"), (screen.state.recipes as Load.Ready).value.map { it.title }, "the removal's answer does not hide it")
        assertFalse(screen.state.acting)
    }

    @Test
    fun anUndoTheServerCannotDoAnyMoreSaysSo() = runTest {
        val server = FakeServer(listOf(soup))
        server.failing["restore 2"] = AppError("Recipe 2 cannot be brought back: it was not deleted just now")
        val screen = screen(server)
        screen.state.refresh()
        var opened = false

        screen.state.restore(RecipeUndoOffer.Deleted(2, "Stew")) { opened = true }
        advanceUntilIdle()

        assertFalse(opened)
        assertEquals(listOf("Could not bring it back: Recipe 2 cannot be brought back: it was not deleted just now."), screen.voice.said)
        assertFalse(screen.state.acting)
    }
}
