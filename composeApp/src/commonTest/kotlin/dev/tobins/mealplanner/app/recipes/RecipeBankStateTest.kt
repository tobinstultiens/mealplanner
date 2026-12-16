package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.CookingRepoSetting
import dev.tobins.mealplanner.api.CookingSyncStatus
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeKind
import dev.tobins.mealplanner.api.RecipeNutrition
import dev.tobins.mealplanner.api.RecipeSource
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.api.SyncResult
import dev.tobins.mealplanner.app.ScreenMemory
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.ui.Load
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A recipe of the cooking site, in the bank or in my recipes, for the tests of the bank and the Recipes tab. */
internal fun bankRecipe(id: Long, title: String = "Recipe $id", unlinked: Int = 0, inRotation: Boolean = true, source: RecipeSource = RecipeSource.COOKING_SITE) = RecipeSummary(
    id, title, "Dinner", emptyList(), 2, source, RecipeKind.MEAL, plannable = true, inRotation = inRotation,
    nutrition = if (unlinked == 0) null else RecipeNutrition(Nutrition(500.0, 30.0, 20.0, 5.0, 50.0, 6.0, 8.0, 600.0), complete = false, approximate = false, uncounted = List(unlinked) { "line $it" }),
)

internal fun detailOf(summary: RecipeSummary) = RecipeDetail(summary, emptyList(), "Boil.", emptyList())

/** The sync a fake server answers: three new recipes. */
internal val threeNew = SyncResult(added = 3, updated = 1, unchanged = 6, removed = 0, problems = emptyMap())

/** The cooking site's calls of a fake server: what they answer, what they were asked and what makes them fail. */
internal open class FakeCookingSite : CookingSiteServer {
    val asked = mutableListOf<String>()
    var syncResult = threeNew
    var status = CookingSyncStatus("2026-11-18T10:00:00Z", "d4e5f6a", null, 6, repoUrl = "https://example.com/cooking.git")

    /** The call, by its name, that fails with this; the others go on answering. */
    val failing = mutableMapOf<String, Exception>()

    /** The calls, by name, that are made but answered after the client's limit, which fails them as it does on every platform. */
    val tooLate = mutableSetOf<String>()
    var latency = 100L

    protected suspend fun <T> call(name: String, answer: () -> T): T {
        asked += name
        delay(latency)
        failing[name]?.let { throw it }
        return answer().also { if (name in tooLate) throw HttpRequestTimeoutException("http://server/$name", 30_000) }
    }

    override suspend fun syncCookingSite() = call("sync") { syncResult }
    override suspend fun cookingSyncStatus() = call("status") { status }
    override suspend fun setCookingRepo(setting: CookingRepoSetting) = call("repo ${setting.url}") {
        status.copy(repoUrl = setting.url, shared = setting.url == null && !setting.noSite).also { status = it }
    }
}

/** What the bank's state says to the person, each sentence staying up for [shownFor] ms; [undoTapped] is the answer to "Undo". */
private class FakeBankVoice(val shownFor: Long = 4000) : BankVoice {
    val said = mutableListOf<String>()
    val announced = mutableListOf<Pair<String, Int>>()
    var undoTapped = false

    override suspend fun say(sentence: String) {
        said += sentence
        delay(shownFor)
    }

    override suspend fun announceAdded(message: String, unlinked: Int): Boolean {
        announced += message to unlinked
        delay(shownFor)
        return undoTapped
    }
}

/** What the recipe bank loads, sends and shows while that runs or fails, without drawing it. */
@OptIn(ExperimentalCoroutinesApi::class)
class RecipeBankStateTest {
    private val soup = bankRecipe(1, "Soup")
    private val stew = bankRecipe(2, "Stew", unlinked = 2)
    private val pie = bankRecipe(3, "Pie", unlinked = 1)

    private class FakeServer(var bank: List<RecipeSummary>?) : FakeCookingSite(), RecipeBankServer {
        override suspend fun recipeBank() = call("bank") { bank }
        override suspend fun setRecipeAdded(id: Long, added: Boolean): RecipeDetail = call("added $id $added") { detailOf(bank.orEmpty().first { it.id == id }) }
        override suspend fun setRecipesAdded(ids: List<Long>, added: Boolean): List<RecipeSummary> = call("added $ids $added") { bank.orEmpty().filter { it.id in ids } }
    }

    private class Screen(val state: RecipeBankState, val voice: FakeBankVoice, val addedTold: () -> Int)

    private fun TestScope.screen(server: FakeServer, memory: ScreenMemory = ScreenMemory(), voice: FakeBankVoice = FakeBankVoice()): Screen {
        var told = 0
        val state = RecipeBankState(server, this, memory, { Strings.English }, voice, onChanged = { told++ })
        return Screen(state, voice) { told }
    }

    @Test
    fun theBankAndTheCookingSiteLineAreLoadedAndTheBankIsKept() = runTest {
        val memory = ScreenMemory()
        val server = FakeServer(listOf(soup, stew))
        val screen = screen(server, memory)
        assertEquals(Load.Loading, screen.state.bank)

        screen.state.refresh()

        assertEquals(Load.Ready(listOf(soup, stew)), screen.state.bank)
        assertEquals(server.status, screen.state.syncStatus)
        assertEquals(listOf("bank", "status"), server.asked, "the bank is asked first, then the line")
        assertEquals(Load.Ready(listOf(soup, stew)), screen(server, memory).state.bank, "a screen that comes back starts from it")
    }

    @Test
    fun aServerFromBeforeTheBankHasAnEmptyOne() = runTest {
        val screen = screen(FakeServer(null))
        screen.state.refresh()
        assertEquals(Load.Ready(emptyList()), screen.state.bank)
    }

    @Test
    fun aFailedBankLoadShowsWhyAndAFailedRefreshKeepsWhatWasShown() = runTest {
        val server = FakeServer(listOf(soup))
        val screen = screen(server)
        server.failing["bank"] = IOException("Unable to resolve host")
        screen.state.refresh()
        assertTrue(screen.state.bank is Load.Failed)

        server.failing.clear()
        screen.state.refresh()
        server.failing["bank"] = IOException("Unable to resolve host")
        screen.state.refresh()

        assertEquals(Load.Ready(listOf(soup)), screen.state.bank)
        assertTrue(screen.state.loaded.refreshFailed, "the screen says what it shows may be out of date")
    }

    @Test
    fun aFailedFetchOfTheCookingSiteLineKeepsTheLineThatWasShown() = runTest {
        val server = FakeServer(listOf(soup))
        val screen = screen(server)
        screen.state.refresh()
        val shown = screen.state.syncStatus
        assertNotNull(shown)

        server.failing["status"] = IOException("Unable to resolve host")
        screen.state.refresh()

        assertEquals(shown, screen.state.syncStatus)
    }

    @Test
    fun addingOneRecipeShowsItAsAddedNoLongerCountsItAndTellsSo() = runTest {
        val server = FakeServer(listOf(soup, stew))
        val screen = screen(server)
        assertNull(screen.state.count, "the part shows no number before the bank is known")
        screen.state.refresh()
        assertEquals(2, screen.state.count)
        server.asked.clear()

        screen.state.add(listOf(stew))
        assertTrue(screen.state.acting)
        advanceTimeBy(150)

        assertEquals(listOf("added 2 true"), server.asked, "one recipe goes through its own route")
        // Issue 533: the row stays, its "Add" become "Added", until the bank is loaded again.
        assertEquals(Load.Ready(listOf(soup, stew)), screen.state.bank)
        assertTrue(screen.state.isAdded(stew))
        assertFalse(screen.state.isAdded(soup))
        assertEquals(1, screen.state.count)
        assertEquals(listOf(soup), screen.state.toAdd(null), "select all leaves out what is added")
        assertEquals(1, screen.addedTold())
        assertFalse(screen.state.acting)
        assertEquals(listOf("“Stew” added" to 2), screen.voice.announced, "with how many of its ingredients are not linked")
    }

    @Test
    fun aRecipeAddedHereAndTakenOutOfMyRecipesIsInTheBankAndCountedWhenItLoadsAgain() = runTest {
        val server = FakeServer(listOf(soup, stew))
        val screen = screen(server)
        screen.state.refresh()
        screen.state.add(listOf(stew))
        advanceTimeBy(150)
        assertTrue(screen.state.isAdded(stew))

        // "My recipes" puts it back in the bank and the tab loads the bank again (issue 533): no sync.
        server.bank = listOf(soup, stew)
        server.asked.clear()
        screen.state.refresh()

        assertFalse(screen.state.isAdded(stew), "the bank lists it, so it is not added")
        assertEquals(2, screen.state.count)
        assertEquals(listOf(soup, stew), screen.state.toAdd(null))
        assertFalse(server.asked.contains("sync"))
    }

    @Test
    fun addingSeveralRecipesIsOneCall() = runTest {
        val server = FakeServer(listOf(soup, stew, pie))
        val screen = screen(server)
        screen.state.refresh()
        server.asked.clear()

        screen.state.add(listOf(soup, pie))
        advanceUntilIdle()

        assertEquals(listOf("added [1, 3] true"), server.asked)
        assertEquals(setOf(1L, 3L), screen.state.added)
        assertEquals(1, screen.state.count)
        assertEquals(listOf("2 recipes added" to 1), screen.voice.announced)
    }

    @Test
    fun aRecipeAddedAlreadyIsNotSentAgain() = runTest {
        val server = FakeServer(listOf(soup, stew))
        val screen = screen(server)
        screen.state.refresh()
        screen.state.add(listOf(soup))
        advanceUntilIdle()
        server.asked.clear()

        screen.state.add(listOf(soup))
        advanceUntilIdle()

        assertTrue(server.asked.isEmpty())
    }

    @Test
    fun aSecondAddingWhileOneRunsIsNotSent() = runTest {
        val server = FakeServer(listOf(soup, stew))
        val screen = screen(server)
        screen.state.refresh()
        server.asked.clear()

        screen.state.add(listOf(soup))
        screen.state.add(listOf(stew))
        screen.state.add(emptyList())
        advanceUntilIdle()

        assertEquals(listOf("added 1 true"), server.asked)
        assertEquals(setOf(1L), screen.state.added)
    }

    @Test
    fun aFailedAddingKeepsTheBankAndSaysSo() = runTest {
        val server = FakeServer(listOf(soup, stew))
        val screen = screen(server)
        screen.state.refresh()
        server.failing["added 1 true"] = IOException("Unable to resolve host")

        screen.state.add(listOf(soup))
        advanceUntilIdle()

        assertEquals(Load.Ready(listOf(soup, stew)), screen.state.bank)
        assertEquals(listOf("Could not add: the server could not be reached."), screen.voice.said)
        assertTrue(screen.voice.announced.isEmpty())
        assertEquals(0, screen.addedTold())
        assertFalse(screen.state.acting, "the next tap is sent")
    }

    @Test
    fun undoPutsTheRecipesBackAndAsksForTheBankAgain() = runTest {
        val server = FakeServer(listOf(soup, stew))
        val screen = screen(server)
        screen.state.refresh()
        screen.voice.undoTapped = true
        val before = screen.state.reloads

        screen.state.add(listOf(soup))
        advanceUntilIdle()

        assertEquals(listOf("bank", "status", "added 1 true", "added 1 false"), server.asked)
        assertEquals(before + 1, screen.state.reloads)
        assertFalse(screen.state.isAdded(soup), "it is Add again")
        assertEquals(2, screen.addedTold(), "my recipes changed back")
        assertTrue(screen.voice.said.isEmpty())
    }

    @Test
    fun anUndoThatFailsSaysSo() = runTest {
        val server = FakeServer(listOf(soup))
        val screen = screen(server)
        screen.state.refresh()
        screen.voice.undoTapped = true
        server.failing["added 1 false"] = AppError("It is in this week's plan.")

        screen.state.add(listOf(soup))
        advanceUntilIdle()

        assertEquals(listOf("Could not remove: It is in this week's plan."), screen.voice.said)
    }

    @Test
    fun aSyncRunsWhileTheScreenSaysSoThenAsksForTheBankAgainAndSaysWhatCameOfIt() = runTest {
        val server = FakeServer(listOf(soup))
        val screen = screen(server)
        val before = screen.state.reloads

        screen.state.sync()
        assertTrue(screen.state.syncing)
        advanceTimeBy(150)

        assertFalse(screen.state.syncing)
        assertEquals(before + 1, screen.state.reloads)
        assertEquals(listOf("3 new recipes in the bank"), screen.voice.said)
        assertEquals(listOf("sync"), server.asked)
    }

    @Test
    fun aSyncThatFailsSaysSo() = runTest {
        val server = FakeServer(listOf(soup))
        val screen = screen(server)
        server.failing["sync"] = IOException("Unable to resolve host")

        screen.state.sync()
        advanceUntilIdle()

        assertEquals(listOf("Sync failed: the server could not be reached."), screen.voice.said)
        assertFalse(screen.state.syncing)
    }

    @Test
    fun aNewRepositoryIsSavedThenImportedAndTheLineShowsTheNewStatus() = runTest {
        val server = FakeServer(listOf(soup))
        val screen = screen(server)
        var closed = 0
        val before = screen.state.reloads

        val saving = launch { screen.state.saveRepo(CookingRepoSetting("https://example.com/other.git")) { closed++ } }
        runCurrent()
        assertEquals(0, closed, "the dialog stays until the import is done")
        advanceTimeBy(250)

        assertTrue(saving.isCompleted)
        assertEquals(1, closed)
        assertEquals("https://example.com/other.git", screen.state.syncStatus?.repoUrl)
        assertEquals(listOf("repo https://example.com/other.git", "sync"), server.asked)
        assertEquals(before + 1, screen.state.reloads)
        runCurrent()
        assertEquals(listOf("3 new recipes in the bank"), screen.voice.said)
    }

    @Test
    fun savingNoSiteImportsNothingAndSaysNothing() = runTest {
        val server = FakeServer(listOf(soup))
        val screen = screen(server)
        var closed = 0

        screen.state.saveRepo(CookingRepoSetting(null, noSite = true)) { closed++ }
        runCurrent()

        assertEquals(listOf("repo null"), server.asked)
        assertEquals(1, closed)
        assertTrue(screen.voice.said.isEmpty())
    }

    @Test
    fun aRepositoryThatCannotBeSavedThrowsForTheDialogToSayAndLeavesItOpen() = runTest {
        val server = FakeServer(listOf(soup))
        val screen = screen(server)
        server.failing["repo https://example.com/other.git"] = AppError("Not a repository.")
        var closed = 0

        assertFailsWith<AppError> { screen.state.saveRepo(CookingRepoSetting("https://example.com/other.git")) { closed++ } }

        assertEquals(0, closed)
        assertNull(screen.state.syncStatus)
    }

    @Test
    fun anAddingTheServerMadeWithoutAnAnswerInTimeIsNotSaidToHaveFailedAndTheBankIsAskedForAgain() = runTest {
        val server = FakeServer(listOf(soup, stew, pie))
        val screen = screen(server)
        screen.state.refresh()
        // The server takes both into my recipes, but answers after the app's 30 seconds (issue 437).
        server.bank = listOf(pie)
        server.asked.clear()
        server.tooLate += "added [1, 2] true"

        screen.state.add(listOf(soup, stew))
        advanceUntilIdle()

        assertEquals(listOf("added [1, 2] true", "bank", "bank"), server.asked)
        assertEquals(Load.Ready(listOf(pie)), screen.state.bank, "the bank as the server has it")
        assertEquals(listOf("No answer from the server. This page shows what is saved now."), screen.voice.said)
        assertEquals(0, screen.addedTold(), "no adding is announced, with its Undo")
        assertFalse(screen.state.acting)
    }

    @Test
    fun aSyncWithoutAnAnswerInItsFourMinutesShowsTheBankTheServerHasAndSaysSo() = runTest {
        val server = FakeServer(listOf(soup))
        val screen = screen(server)
        screen.state.refresh()
        // The server imports a recipe, but answers after the app's four minutes (issue 437).
        server.bank = listOf(soup, stew)
        server.tooLate += "sync"
        server.asked.clear()

        screen.state.sync()
        advanceUntilIdle()

        assertEquals(listOf("sync", "bank", "bank"), server.asked.take(3))
        assertEquals(Load.Ready(listOf(soup, stew)), screen.state.bank)
        assertEquals(listOf("No answer from the server. This page shows what is saved now."), screen.voice.said)
    }

    /** The bank of the search's tests: two sections, tags and the names of ingredients, as the server lists them (issue 581). */
    private val pancakes = bankRecipe(20, "Greek yoghurt pancakes").copy(section = "Breakfast", tags = listOf("quick"), ingredientNames = listOf("Greek yoghurt", "oats"))
    private val miso = bankRecipe(21, "Miso aubergine").copy(section = "Dinner", tags = listOf("vegan"), ingredientNames = listOf("aubergine", "white miso"))
    private val harissa = bankRecipe(22, "Harissa chickpea stew").copy(section = "Dinner", tags = listOf("vegan", "spicy"), ingredientNames = listOf("chickpeas", "oats"))

    @Test
    fun theTabsSearchFindsABankRecipeByItsNameATagOrAnIngredient() = runTest {
        val screen = screen(FakeServer(listOf(pancakes, miso, harissa)))
        screen.state.refresh()

        assertEquals(listOf(harissa), screen.state.shown(null, "CHICKPEA "), "by its name, without regard to case or spaces")
        assertEquals(listOf(miso, harissa), screen.state.shown(null, "vegan"), "by a tag")
        assertEquals(listOf(miso), screen.state.shown(null, "miso"))
        assertEquals(listOf(pancakes, harissa), screen.state.shown(null, "oats"), "by an ingredient")
        assertEquals(listOf(pancakes, miso, harissa), screen.state.shown(null, ""), "nothing typed shows the whole bank")
        assertEquals("Press a recipe to read it before adding.", screen.state.footer(null, "chickpea"))
    }

    @Test
    fun withASectionChosenTheSearchFindsOnlyWithinIt() = runTest {
        val screen = screen(FakeServer(listOf(pancakes, miso, harissa)))
        screen.state.refresh()

        assertEquals(listOf(harissa), screen.state.shown("Dinner", "oats"), "the pancakes have oats too, but are breakfast")
        assertEquals(listOf(pancakes), screen.state.shown("Breakfast", "oats"))
        assertEquals(listOf(miso, harissa), screen.state.shown("Dinner", ""))
        assertEquals(listOf(harissa), screen.state.toAdd("Dinner", "oats"), "select all ticks what is shown")
    }

    @Test
    fun aSearchThatMatchesNothingSaysSoAndWhereASectionHidesMatchesHowMany() = runTest {
        val screen = screen(FakeServer(listOf(pancakes, miso, harissa)))
        screen.state.refresh()

        assertEquals(emptyList(), screen.state.shown(null, "pizza"))
        assertEquals("No match for “pizza” in the bank.", screen.state.footer(null, " pizza "))
        assertEquals(emptyList(), screen.state.shown("Breakfast", "vegan"))
        assertEquals("No match for “vegan” in Breakfast; 2 in other sections.", screen.state.footer("Breakfast", "vegan"))
        assertEquals("No match for “miso” in Breakfast; 1 in another section.", screen.state.footer("Breakfast", "miso"))
        assertEquals("No match for “pizza” in the bank.", screen.state.footer("Breakfast", "pizza"), "none in any section")
    }
}
