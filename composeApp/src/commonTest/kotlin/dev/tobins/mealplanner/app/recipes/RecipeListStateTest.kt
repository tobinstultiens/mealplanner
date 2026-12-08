package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.GenerateRequest
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeSource
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.app.ScreenMemory
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.ui.Load
import kotlin.test.assertNull
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the Recipes tab says to the person, each sentence staying up for [shownFor] ms; [showTapped] is the answer to its action. */
private class FakeListVoice(val shownFor: Long = 4000) : RecipeListVoice {
    val said = mutableListOf<String>()
    val offered = mutableListOf<Pair<String, String?>>()
    var showTapped = false

    override suspend fun say(sentence: String) {
        said += sentence
        delay(shownFor)
    }

    override suspend fun offer(message: String, actionLabel: String?): Boolean {
        offered += message to actionLabel
        delay(shownFor)
        return actionLabel != null && showTapped
    }
}

/** What the Recipes tab loads, sends and shows while that runs or fails, without drawing it. */
@OptIn(ExperimentalCoroutinesApi::class)
class RecipeListStateTest {
    private val soup = bankRecipe(1, "Soup")
    private val stew = bankRecipe(2, "Stew", inRotation = false)
    private val mine = bankRecipe(3, "Mine", source = RecipeSource.MANUAL)

    private class FakeServer(var recipes: List<RecipeSummary>) : FakeCookingSite(), RecipeListServer {
        private fun change(ids: List<Long>, change: (RecipeSummary) -> RecipeSummary) {
            recipes = recipes.map { if (it.id in ids) change(it) else it }
        }

        override suspend fun recipes() = call("recipes") { recipes }
        override suspend fun setRecipeRotation(id: Long, inRotation: Boolean): RecipeDetail = call("rotation $id $inRotation") {
            change(listOf(id)) { it.copy(inRotation = inRotation) }
            detailOf(recipes.first { it.id == id })
        }
        override suspend fun setRecipesRotation(ids: List<Long>, inRotation: Boolean) = call("rotation $ids $inRotation") {
            change(ids) { it.copy(inRotation = inRotation) }
            recipes
        }
        override suspend fun removeRecipes(ids: List<Long>) = call("remove $ids") {
            recipes = recipes.filter { it.id !in ids }
            recipes
        }
        override suspend fun generateRecipe(request: GenerateRequest) =
            call("generate") { detailOf(bankRecipe(9, "Written")).also { recipes = recipes + it.summary } }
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
    fun aRowsSwitchShowsAtOnceThenTheAnswerAndTheRotationIsOnlyThatRecipes() = runTest {
        val server = FakeServer(listOf(soup, stew))
        val screen = screen(server)
        screen.state.refresh()

        screen.state.setRotation(stew, true)
        assertEquals(mapOf(2L to true), screen.state.pending, "the row shows it before the server has answered")
        advanceTimeBy(150)

        assertEquals(emptyMap(), screen.state.pending)
        assertEquals(Load.Ready(listOf(soup, stew.copy(inRotation = true))), screen.state.recipes)
        assertTrue(screen.voice.said.isEmpty())
    }

    @Test
    fun aRowsSwitchThatFailsGoesBackAndSaysSo() = runTest {
        val server = FakeServer(listOf(soup, stew))
        val screen = screen(server)
        screen.state.refresh()
        server.failing["rotation 2 true"] = IOException("Unable to resolve host")

        screen.state.setRotation(stew, true)
        advanceTimeBy(150)

        assertEquals(emptyMap(), screen.state.pending, "the row is the server's again before the sentence goes")
        assertEquals(Load.Ready(listOf(soup, stew)), screen.state.recipes)
        assertEquals(listOf("Could not change the rotation: the server could not be reached."), screen.voice.said)
    }

    @Test
    fun theSelectedRecipesAreChangedInOneCallAndTheAnswerIsShown() = runTest {
        val server = FakeServer(listOf(soup, stew))
        val screen = screen(server)
        screen.state.refresh()

        screen.state.setRotation(setOf(1L, 2L), false)
        assertTrue(screen.state.acting)
        advanceTimeBy(150)

        assertEquals(listOf("recipes", "rotation [1, 2] false"), server.asked)
        assertEquals(Load.Ready(listOf(soup.copy(inRotation = false), stew)), screen.state.recipes)
        assertEquals(1, screen.changed())
        assertEquals(listOf("2 recipes are out of the rotation now"), screen.voice.said)
        assertFalse(screen.state.acting)
    }

    @Test
    fun aSecondChangeWhileOneRunsIsNotSent() = runTest {
        val server = FakeServer(listOf(soup, stew))
        val screen = screen(server)
        screen.state.refresh()
        server.asked.clear()

        screen.state.setRotation(setOf(1L), true)
        screen.state.setRotation(setOf(2L), true)
        advanceUntilIdle()

        assertEquals(listOf("rotation [1] true"), server.asked)
    }

    @Test
    fun aChangeThatFailsKeepsMyRecipesAndSelectingAndSaysSo() = runTest {
        val server = FakeServer(listOf(soup, stew))
        val screen = screen(server)
        screen.state.refresh()
        server.failing["rotation [1] true"] = AppError("The server is busy.")

        screen.state.setRotation(setOf(1L), true)
        advanceUntilIdle()

        assertEquals(Load.Ready(listOf(soup, stew)), screen.state.recipes)
        assertEquals(0, screen.changed(), "the selection is kept")
        assertEquals(listOf("Could not change the rotation: The server is busy."), screen.voice.said)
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
        assertEquals(listOf("1 recipe is back in the bank. 1 recipe made or changed in the app stays: delete it from its own screen."), screen.voice.said)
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

    @Test
    fun aSyncWithNewRecipesInTheBankOffersToShowThemAndOpensThemWhenTaken() = runTest {
        val server = FakeServer(listOf(soup))
        val screen = screen(server)
        screen.voice.showTapped = true
        var opened = 0
        val before = screen.state.reloads

        screen.state.sync(bank = true) { opened++ }
        assertTrue(screen.state.syncing)
        advanceTimeBy(150)
        assertFalse(screen.state.syncing)
        assertEquals(before + 1, screen.state.reloads)
        advanceUntilIdle()

        assertEquals(listOf<Pair<String, String?>>("3 new recipes in the bank" to "Show"), screen.voice.offered)
        assertEquals(1, opened)
    }

    @Test
    fun aSyncWithNothingNewOffersNothingAndOpensNothing() = runTest {
        val server = FakeServer(listOf(soup))
        server.syncResult = threeNew.copy(added = 0)
        val screen = screen(server)
        screen.voice.showTapped = true
        var opened = 0

        screen.state.sync(bank = true) { opened++ }
        advanceUntilIdle()

        assertEquals(listOf<Pair<String, String?>>("Synced: 0 new in the bank, 1 updated, 0 removed" to null), screen.voice.offered)
        assertEquals(0, opened)
    }

    @Test
    fun aSyncOnAServerFromBeforeTheBankSaysRecipesWereAdded() = runTest {
        val screen = screen(FakeServer(listOf(soup)))

        screen.state.sync(bank = false) {}
        advanceUntilIdle()

        assertEquals(listOf<Pair<String, String?>>("Synced: 3 added, 1 updated, 0 removed" to null), screen.voice.offered)
    }

    @Test
    fun aSyncThatFailsSaysSo() = runTest {
        val server = FakeServer(listOf(soup))
        server.failing["sync"] = IOException("Unable to resolve host")
        val screen = screen(server)

        screen.state.sync(bank = true) {}
        advanceUntilIdle()

        assertEquals(listOf<Pair<String, String?>>("Sync failed: the server could not be reached." to null), screen.voice.offered)
        assertFalse(screen.state.syncing)
    }

    @Test
    fun aGeneratedRecipeAsksForTheListsAgainAndAnswersItsId() = runTest {
        val server = FakeServer(listOf(soup))
        val screen = screen(server)
        val before = screen.state.reloads

        assertEquals(9L, screen.state.generate(GenerateRequest()))

        assertEquals(before + 1, screen.state.reloads)
    }

    @Test
    fun aRecipeWrittenWithoutAnAnswerInItsFourMinutesClosesTheDialogOnMyRecipesAsTheServerHasThem() = runTest {
        val server = FakeServer(listOf(soup))
        val screen = screen(server)
        screen.state.refresh()
        server.asked.clear()
        // The server finishes the recipe, but answers after the app's four minutes (issue 437).
        server.tooLate += "generate"

        val opened = screen.state.generate(GenerateRequest())
        advanceUntilIdle()

        assertNull(opened, "nothing to open: the dialog closes and the list shows")
        assertEquals(listOf("generate", "recipes", "recipes"), server.asked)
        assertEquals(listOf("Soup", "Written"), (screen.state.recipes as Load.Ready).value.map { it.title }, "my recipes as the server has them")
        assertEquals(listOf("No answer from the server. This page shows what is saved now."), screen.voice.said)
    }

    @Test
    fun aRecipeThatCannotBeGeneratedThrowsForTheDialogToSay() = runTest {
        val server = FakeServer(listOf(soup))
        server.failing["generate"] = AppError("No key.")
        val screen = screen(server)
        val before = screen.state.reloads

        assertFailsWith<AppError> { screen.state.generate(GenerateRequest()) }

        assertEquals(before, screen.state.reloads)
    }

    @Test
    fun aSwitchTheServerSetWithoutAnAnswerInTimeIsNotSaidToHaveFailedAndMyRecipesAreAskedForAgain() = runTest {
        val server = FakeServer(listOf(soup, stew))
        val screen = screen(server)
        screen.state.refresh()
        server.asked.clear()
        // The server puts it in the rotation, but answers after the app's 30 seconds (issue 437).
        server.tooLate += "rotation 2 true"

        screen.state.setRotation(stew, inRotation = true)
        advanceUntilIdle()

        assertEquals(listOf("rotation 2 true", "recipes", "recipes"), server.asked)
        assertEquals(listOf(true, true), (screen.state.recipes as Load.Ready).value.map { it.inRotation }, "my recipes as the server has them")
        assertEquals(emptyMap(), screen.state.pending)
        assertEquals(listOf("No answer from the server. This page shows what is saved now."), screen.voice.said)
    }
}
