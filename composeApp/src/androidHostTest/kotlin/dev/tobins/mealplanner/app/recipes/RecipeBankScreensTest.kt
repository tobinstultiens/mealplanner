package dev.tobins.mealplanner.app.recipes

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.BackHandler
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.api.Store
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.CountDownLatch
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The Recipes tab's parts "My recipes" and "Bank" on the fake server (issue 533), with their selection, the bank's Add buttons
 * and a recipe opened from either. The fake answers as the server does, refusals included, and against an older server has no
 * bank and no flags.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class RecipeBankScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private val backends = mutableListOf<FakeBackend>()
    private val apis = mutableListOf<ApiClient>()

    /** The part of the tab shown; the tab changes it as App does. */
    private var part by mutableStateOf(RecipesPart.MINE)

    /** A tall phone, so that every row of a list is on screen: a lazy list only composes the rows it shows. */
    @Before
    fun tallPhone() {
        RuntimeEnvironment.setQualifiers("en-rGB-w411dp-h1600dp")
    }

    @After
    fun tearDown() {
        apis.forEach { it.close() }
        backends.forEach { it.close() }
    }

    private fun backend(olderServer: Boolean = false, emptyRecipes: Boolean = false) =
        FakeBackend(emptyRecipes = emptyRecipes, olderServer = olderServer).also { backends += it }

    private fun client(backend: FakeBackend) = ApiClient(backend.settings).also { apis += it }

    private fun show(content: @androidx.compose.runtime.Composable () -> Unit) =
        compose.setContent { CompositionLocalProvider(LocalStrings provides Strings.English) { content() } }

    /** The Recipes tab on [start], with what it opens counted by the caller. */
    private fun showTab(api: ApiClient, start: RecipesPart, onOpen: (Long) -> Unit = {}, onOpenFromBank: (Long) -> Unit = {}) {
        part = start
        show { RecipesTab(api, Store.entries.toSet(), part, { part = it }, onOpen, onOpenFromBank, onNewRecipe = {}, onPasteRecipe = {}, onOpenShopping = {}) }
    }

    /**
     * Waits for [condition] up to 10 s. On a time-out it prints what the screen showed, so a failure on a slow
     * machine says whether the state never changed (a tap that missed) or only came late (issue 488).
     */
    private fun await(what: String, condition: () -> Boolean) {
        val started = System.nanoTime()
        try {
            compose.waitUntil(timeoutMillis = 10_000, condition)
        } catch (e: ComposeTimeoutException) {
            val ms = (System.nanoTime() - started) / 1_000_000
            println("Timed out after $ms ms waiting for $what. The screen showed:")
            println("The server was asked: ${backends.flatMap { it.requests }}")
            println(compose.onRoot().printToString(maxDepth = 20))
            throw e
        }
    }

    private fun waitFor(text: String, substring: Boolean = false) =
        await("text \"$text\"") { compose.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty() }

    /**
     * Waits for the bank to be drawn for good: the row, and the line about the cooking site, which comes with a second
     * answer and can push the rows down. A tap in between has its press and release on different layouts and is lost
     * (issue 488, on a slow machine).
     */
    private fun waitForBank(row: String) {
        waitFor(row)
        waitFor("cooking site", substring = true)
    }

    /** Waits for "My recipes" to be drawn for good: the row, and the bank's number above the part, which comes with another answer. */
    private fun waitForList(row: String) {
        waitFor(row)
        waitFor("Bank\u00A0·\u00A0", substring = true)
    }

    private fun waitForDescription(description: String) =
        await("description \"$description\"") { compose.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty() }

    private fun waitUntilTrue(what: () -> Boolean) = await("a condition") { what() }

    @Test
    fun theFiltersNarrowMyRecipesAndToCheckSaysWhyEachIsNotRanked() {
        val fake = backend()
        showTab(client(fake), RecipesPart.MINE)
        waitForList("Tuna pasta salad")
        waitFor("My recipes\u00A0·\u00A07")
        // Every recipe shows under "All", the sauce with what it is.
        waitFor("180 kcal · 6 g protein · €2.10 · not a meal")
        compose.onNodeWithText("Meals").performClick()
        await("the sauce to go") { compose.onAllNodesWithText("Peanut sauce").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("To check\u00A0·\u00A01").performClick()
        waitFor("1 ingredient is not counted")
        compose.onNodeWithText("Lentil soup").assertExists()
        compose.onAllNodesWithText("Tuna pasta salad").assertCountEquals(0)
    }

    @Test
    fun theSearchFindsARecipeByItsTag() {
        val fake = backend()
        showTab(client(fake), RecipesPart.MINE)
        waitForList("Tuna pasta salad")
        compose.onNodeWithContentDescription("Search a name, an ingredient or a tag").performTextInput("meal prep")
        waitFor("Slow-cooked chicken thighs with coconut, lemon and spinach")
        compose.onAllNodesWithText("Tuna pasta salad").assertCountEquals(0)
        compose.onNodeWithContentDescription("Search a name, an ingredient or a tag").performTextReplacement("pizza")
        waitFor("No recipes match.")
    }

    @Test
    fun pressingARecipeOpensItsPage() {
        val fake = backend()
        var opened: Long? = null
        showTab(client(fake), RecipesPart.MINE, onOpen = { opened = it })
        waitForList("Tuna pasta salad")
        compose.onNodeWithText("Tuna pasta salad").performClick()
        assertEquals(3L, opened)
    }

    @Test
    fun removingFromMyRecipesLeavesOutWhatWasMadeInTheAppAndSaysHowManyStayed() {
        val fake = backend()
        showTab(client(fake), RecipesPart.MINE)
        waitForList("Tuna pasta salad")
        compose.onNodeWithText("Tuna pasta salad").performTouchInput { longClick() }
        waitFor("1 selected")
        compose.onNodeWithText("Peanut sauce").performClick()
        waitFor("2 selected")

        compose.onNodeWithText("Remove from my recipes").performClick()
        waitFor("1 recipe is back in the bank. 1 recipe made or changed in the app stays", substring = true)
        // Only the recipe from the site was sent: the app-made one is never offered to the put-back route.
        assertEquals(listOf("""PUT /api/recipes/added {"ids":[3],"added":false,"inRotation":true}"""), fake.changes)
        compose.onAllNodesWithText("Tuna pasta salad").assertCountEquals(0)
        compose.onNodeWithText("Peanut sauce").assertExists()
    }

    @Test
    fun aRecipeRemovedFromMyRecipesIsInTheBankAndItsCountAtOnce() {
        val fake = backend()
        showTab(client(fake), RecipesPart.MINE)
        waitForList("Tuna pasta salad")
        waitFor("Bank\u00A0·\u00A05")
        compose.onNodeWithText("Tuna pasta salad").performTouchInput { longClick() }
        waitFor("1 selected")
        compose.onNodeWithText("Remove from my recipes").performClick()
        waitFor("1 recipe is back in the bank", substring = true)

        // No sync: the bank part counts it and lists it as one to add.
        waitFor("Bank\u00A0·\u00A06")
        compose.onNodeWithText("Bank\u00A0·\u00A06").performClick()
        waitForBank("Tuna pasta salad")
        waitForDescription("Add Tuna pasta salad to my recipes")
        assertTrue(fake.changes.none { it.contains("sync") })
    }

    @Test
    fun aRecipeAddedAndThenRemovedFromMyRecipesCanBeAddedAgain() {
        val fake = backend()
        showTab(client(fake), RecipesPart.BANK)
        waitForBank("Greek yoghurt pancakes")
        compose.onNodeWithContentDescription("Add Greek yoghurt pancakes to my recipes").performClick()
        waitFor("Added")
        waitFor("My recipes\u00A0·\u00A08")

        part = RecipesPart.MINE
        waitForList("Greek yoghurt pancakes")
        compose.onNodeWithText("Greek yoghurt pancakes").performTouchInput { longClick() }
        waitFor("1 selected")
        compose.onNodeWithText("Remove from my recipes").performClick()
        waitFor("1 recipe is back in the bank", substring = true)
        waitFor("Bank\u00A0·\u00A05")

        part = RecipesPart.BANK
        waitForDescription("Add Greek yoghurt pancakes to my recipes")
        compose.onAllNodesWithText("Added").assertCountEquals(0)
    }

    @Test
    fun removingOnlyRecipesMadeInTheAppSendsNothingAndSaysWhy() {
        val fake = backend()
        showTab(client(fake), RecipesPart.MINE)
        waitForList("Peanut sauce")
        compose.onNodeWithText("Peanut sauce").performTouchInput { longClick() }
        waitFor("1 selected")
        compose.onNodeWithText("Remove from my recipes").performClick()
        waitFor("Nothing was removed", substring = true)
        assertEquals(emptyList(), fake.changes)
    }

    @Test
    fun aRecipeThatIsPlannedCannotBeRemovedAndTheServersSentenceIsShown() {
        val fake = backend()
        showTab(client(fake), RecipesPart.MINE)
        waitForList("Chickpea salad with feta and roasted peppers")
        compose.onNodeWithText("Chickpea salad with feta and roasted peppers").performTouchInput { longClick() }
        waitFor("1 selected")
        compose.onNodeWithText("Remove from my recipes").performClick()
        waitFor("is planned on Fri 20 Nov, so it cannot go back to the bank yet", substring = true)
        // Nothing changed: the recipe is still listed and still selected.
        compose.onNodeWithText("1 selected").assertExists()
        compose.onNodeWithText("Chickpea salad with feta and roasted peppers").assertExists()
    }

    @Test
    fun withNoRecipesMyRecipesOffersTheBankAndANewRecipe() {
        val fake = backend(emptyRecipes = true)
        showTab(client(fake), RecipesPart.MINE)
        waitFor("No recipes yet. Add some from the recipe bank, or write one yourself.")
        compose.onNodeWithText("Browse the bank (5)").performClick()
        assertEquals(RecipesPart.BANK, part)
    }

    @Test
    fun aSyncInTheBankSaysWhatItFound() {
        val fake = backend()
        showTab(client(fake), RecipesPart.BANK)
        waitForBank("Soba noodle salad")
        waitFor("Bank\u00A0·\u00A05")

        compose.onNodeWithContentDescription("Sync the cooking site").performClick()
        waitFor("3 new recipes in the bank")
    }

    @Test
    fun aRecipeAddedInTheBankIsRankedOnThisWeekWithoutASync() {
        val fake = backend()
        // A bank recipe with a number of servings, so that the ranking takes it once it is mine.
        fake.rows.replaceAll { if (it.id == 11L) it.copy(servings = 2) else it }
        showTab(client(fake), RecipesPart.BANK)
        waitForBank("Soba noodle salad")
        compose.onNodeWithContentDescription("Add Soba noodle salad to my recipes").performClick()
        waitFor("Added")

        part = RecipesPart.WEEK
        waitFor("Soba noodle salad")
        assertTrue(fake.changes.none { it.contains("sync") })
    }

    @Test
    fun aRecipeRemovedFromMyRecipesIsGoneFromThisWeek() {
        val fake = backend()
        showTab(client(fake), RecipesPart.WEEK)
        waitFor("Shakshuka")
        part = RecipesPart.MINE
        waitForList("Shakshuka")
        compose.onNodeWithText("Shakshuka").performTouchInput { longClick() }
        waitFor("1 selected")
        compose.onNodeWithText("Remove from my recipes").performClick()
        waitFor("1 recipe is back in the bank", substring = true)

        part = RecipesPart.WEEK
        await("the shakshuka to leave the ranking") { compose.onAllNodesWithText("Shakshuka").fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun aSyncInTheBankBringsWhatChangedToMyRecipes() {
        val fake = backend()
        showTab(client(fake), RecipesPart.BANK)
        waitForBank("Soba noodle salad")
        waitFor("My recipes\u00A0·\u00A07")

        // What the sync changes on the server: a recipe of mine renamed on the site.
        fake.rows.replaceAll { if (it.id == 1L) it.copy(title = "Overnight oats with raspberries") else it }
        compose.onNodeWithContentDescription("Sync the cooking site").performClick()
        waitFor("3 new recipes in the bank")

        part = RecipesPart.MINE
        waitFor("Overnight oats with raspberries")
        compose.onAllNodesWithText("Overnight oats with blueberries").assertCountEquals(0)
    }

    @Test
    fun aRecipeNoLongerOnTheSiteSaysSoOnItsRow() {
        val fake = backend()
        showTab(client(fake), RecipesPart.MINE)
        waitForList("Shakshuka")
        waitFor("No longer on the cooking site")
        compose.onAllNodesWithText("No longer on the cooking site").assertCountEquals(1)
        // The mark is one more line: the row keeps its numbers and its saving.
        compose.onAllNodesWithText("Save €0.30").assertCountEquals(7)
    }

    @Test
    fun theRowsOfMyRecipesStayWhereTheyAreWhenTheBanksAnswerComes() {
        val fake = backend()
        val bankComes = CountDownLatch(1).also { fake.bankAnswer = it }
        showTab(client(fake), RecipesPart.MINE)
        waitFor("Tuna pasta salad")
        waitUntilTrue { "GET /api/recipes/bank" in fake.requests }
        compose.waitForIdle()
        compose.onAllNodesWithText("Bank\u00A0·\u00A0", substring = true).assertCountEquals(0)
        val before = compose.onNodeWithText("Tuna pasta salad").getBoundsInRoot().top

        bankComes.countDown()
        waitFor("Bank\u00A0·\u00A05")
        compose.waitForIdle()
        assertEquals(before, compose.onNodeWithText("Tuna pasta salad").getBoundsInRoot().top)
    }

    @Test
    fun againstAnOlderServerEveryRecipeIsMineAndTheBankIsEmpty() {
        val fake = backend(olderServer = true)
        showTab(client(fake), RecipesPart.MINE)
        waitFor("Tuna pasta salad")
        waitFor("Bank\u00A0·\u00A00")
        part = RecipesPart.BANK
        waitFor("The bank is empty. Set your cooking site to fill it.")
    }

    @Test
    fun theBankListsWhatIsNotMineAndAddBecomesAddedWithUndo() {
        val fake = backend()
        showTab(client(fake), RecipesPart.BANK)
        waitForBank("Greek yoghurt pancakes")
        waitFor("My recipes\u00A0·\u00A07")
        // The recipes of mine are not here, and every section of the site has a chip.
        compose.onAllNodesWithText("Tuna pasta salad").assertCountEquals(0)
        waitFor("All sections")
        waitFor("Breakfast")

        compose.onNodeWithContentDescription("Add Greek yoghurt pancakes to my recipes").performClick()
        waitFor("“Greek yoghurt pancakes” added")
        waitFor("Added")
        compose.onNodeWithText("Greek yoghurt pancakes").assertExists()
        assertEquals(listOf("""PUT /api/recipes/9/added {"added":true,"inRotation":true}"""), fake.changes)
        waitFor("My recipes\u00A0·\u00A08")

        compose.onNodeWithText("Undo").performClick()
        waitForDescription("Add Greek yoghurt pancakes to my recipes")
        assertEquals("""PUT /api/recipes/9/added {"added":false,"inRotation":true}""", fake.changes.last())
        waitFor("My recipes\u00A0·\u00A07")
    }

    @Test
    fun addingARecipeWithIngredientsNotLinkedSaysHowMany() {
        val fake = backend()
        showTab(client(fake), RecipesPart.BANK)
        waitForBank("Harissa chickpea stew")
        waitFor("2 ingredients to link after adding")
        compose.onNodeWithContentDescription("Add Harissa chickpea stew to my recipes").performClick()
        waitFor("2 ingredients to link.", substring = true)
        waitFor("Undo")
        compose.onAllNodesWithText("Link").assertCountEquals(0)
    }

    @Test
    fun pressingARecipeOfTheBankOpensItReadOnly() {
        val fake = backend()
        var opened: Long? = null
        showTab(client(fake), RecipesPart.BANK, onOpenFromBank = { opened = it })
        waitForBank("Soba noodle salad")
        compose.onNodeWithText("Soba noodle salad").performClick()
        assertEquals(11L, opened)
    }

    @Test
    fun aSectionNarrowsTheBankAndSeveralAreAddedWithTheBar() {
        val fake = backend()
        showTab(client(fake), RecipesPart.BANK)
        waitForBank("Soba noodle salad")
        compose.onNodeWithText("Dinner").performClick()
        compose.onAllNodesWithText("Soba noodle salad").assertCountEquals(0)
        compose.onNodeWithText("Miso aubergine with sesame rice").assertExists()
        compose.onNodeWithText("All sections").performClick()
        waitFor("Soba noodle salad")

        compose.onNodeWithText("Soba noodle salad").performTouchInput { longClick() }
        waitFor("1 selected")
        compose.onNodeWithText("Banana oat cookies").performClick()
        waitFor("2 selected")
        // The Add buttons give way to the checkboxes while selecting.
        compose.onAllNodesWithContentDescription("Add Soba noodle salad to my recipes").assertCountEquals(0)
        compose.onNodeWithText("Add to my recipes").performClick()
        waitFor("2 recipes added")
        assertEquals(listOf("""PUT /api/recipes/added {"ids":[11,12],"added":true,"inRotation":true}"""), fake.changes)
        compose.onAllNodesWithText("Added").assertCountEquals(2)
    }

    @Test
    fun aRecipeOfTheBankIsReadOnlyUntilAdded() {
        val fake = backend()
        show { RecipeDetailScreen(client(fake), 9, null, onBack = {}, onEdit = {}) }
        waitFor("Add to my recipes")
        waitFor("Ingredients")
        // No rating until it is mine.
        compose.onAllNodesWithText("Rating").assertCountEquals(0)

        compose.onNodeWithText("Add to my recipes").performClick()
        waitFor("“Greek yoghurt pancakes” added")
        assertEquals(listOf("""PUT /api/recipes/9/added {"added":true,"inRotation":true}"""), fake.changes)
        // Now it is one of mine.
        waitFor("Rating")
    }

    @Test
    fun aRecipeNoLongerOnTheSiteSaysSoOnItsScreen() {
        val fake = backend()
        show { RecipeDetailScreen(client(fake), 6, null, onBack = {}, onEdit = {}) }
        waitFor("No longer on the cooking site")
    }

    @Test
    fun aPlannedRecipeCannotBeRemovedFromItsScreenAndTheSentenceIsShown() {
        val fake = backend()
        show { RecipeDetailScreen(client(fake), 2, null, onBack = {}, onEdit = {}) }
        waitFor("Rating")
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("Remove from my recipes").performClick()
        waitFor("Could not remove: “Chickpea salad with feta and roasted peppers” is planned on Fri 20 Nov", substring = true)
        // Still one of mine.
        compose.onNodeWithText("Rating").assertExists()
    }

    @Test
    fun aRecipeFromTheSiteGoesBackToTheBankWithUndoAndAnAppMadeOneOffersDelete() {
        val fake = backend()
        show { RecipeDetailScreen(client(fake), 3, null, onBack = {}, onEdit = {}) }
        waitFor("Rating")
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("Remove from my recipes").performClick()
        waitFor("“Tuna pasta salad” is back in the bank")
        // It is the bank's recipe now: read-only, with the way to add it again.
        waitFor("Add to my recipes")
        compose.onNodeWithText("Undo").performClick()
        waitFor("Rating")
        assertEquals("""PUT /api/recipes/3/added {"added":true,"inRotation":false}""", fake.changes.last())
    }

    @Test
    fun aRecipeRemovedAndAddedAgainFromItsScreenIsAddedAsTheServerTakesIt() {
        val fake = backend()
        show { RecipeDetailScreen(client(fake), 3, null, onBack = {}, onEdit = {}) }
        waitFor("Rating")
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("Remove from my recipes").performClick()
        waitFor("Add to my recipes")
        compose.onNodeWithText("Add to my recipes").performClick()
        waitFor("Rating")
        assertEquals("""PUT /api/recipes/3/added {"added":true,"inRotation":true}""", fake.changes.last())
    }

    @Test
    fun takingOffTheLastTickLeavesSelectingInTheBank() {
        val fake = backend()
        showTab(client(fake), RecipesPart.BANK)
        waitForBank("Soba noodle salad")
        compose.onNodeWithText("Soba noodle salad").performTouchInput { longClick() }
        waitFor("1 selected")
        compose.onNodeWithText("Soba noodle salad").performClick()
        // Nothing is left to act on: the bar is gone and the rows have their Add buttons again.
        waitForDescription("Add Soba noodle salad to my recipes")
        compose.onAllNodesWithText("0 selected").assertCountEquals(0)
    }

    @Test
    fun takingOffTheLastTickLeavesSelectingInMyRecipes() {
        val fake = backend()
        showTab(client(fake), RecipesPart.MINE)
        waitForList("Tuna pasta salad")
        compose.onNodeWithText("Lentil soup").performTouchInput { longClick() }
        waitFor("1 selected")
        waitFor("Select recipes")
        compose.onNodeWithText("Lentil soup").performClick()
        compose.onAllNodesWithText("1 selected").assertCountEquals(0)
        compose.onAllNodesWithText("0 selected").assertCountEquals(0)
        waitFor("New recipe")
    }

    @Test
    fun backWhileSelectingLeavesSelectingFirstAndThenTheTab() {
        val fake = backend()
        var left = 0
        var dispatcher: androidx.activity.OnBackPressedDispatcher? = null
        part = RecipesPart.BANK
        // As App has it: a handler outside the tab, with the tab's inside it.
        show {
            dispatcher = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            BackHandler(enabled = true) { left++ }
            RecipesTab(client(fake), Store.entries.toSet(), part, { part = it }, {}, {}, {}, {}, {})
        }
        waitForBank("Soba noodle salad")
        compose.onNodeWithText("Soba noodle salad").performTouchInput { longClick() }
        waitFor("1 selected")
        compose.runOnUiThread { dispatcher!!.onBackPressed() }
        compose.waitForIdle()
        compose.onAllNodesWithText("1 selected").assertCountEquals(0)
        assertEquals(0, left)
        compose.runOnUiThread { dispatcher!!.onBackPressed() }
        compose.waitForIdle()
        assertEquals(1, left)
    }

    @Test
    fun theCloseInTheTitleLeavesSelecting() {
        val fake = backend()
        showTab(client(fake), RecipesPart.MINE)
        waitForList("Tuna pasta salad")
        compose.onNodeWithText("Tuna pasta salad").performTouchInput { longClick() }
        waitFor("1 selected")
        compose.onNodeWithContentDescription("Stop selecting").performClick()
        waitFor("New recipe")
        compose.onAllNodesWithText("1 selected").assertCountEquals(0)
    }

    @Test
    fun aRecipeMadeInTheAppIsDeletedNotPutBack() {
        val fake = backend()
        var left = false
        show { RecipeDetailScreen(client(fake), 7, null, onBack = { left = true }, onEdit = {}) }
        waitFor("Rating")
        compose.onNodeWithContentDescription("More").performClick()
        compose.onAllNodesWithText("Remove from my recipes").assertCountEquals(0)
        compose.onNodeWithText("Delete").performClick()
        waitFor("Delete “Peanut sauce”?")
        compose.onNodeWithText("The recipe is deleted for good.").assertExists()
        compose.onNode(hasText("Delete") and hasAnyAncestor(isDialog())).performClick()
        waitUntilTrue { left }
        assertEquals(listOf("DELETE /api/recipes/7 "), fake.changes)
    }

    @Test
    fun severalAddedAtOnceSayHowManyIngredientsAreToLink() {
        val fake = backend()
        showTab(client(fake), RecipesPart.BANK)
        waitForBank("Harissa chickpea stew")
        compose.onNodeWithText("Harissa chickpea stew").performTouchInput { longClick() }
        compose.onNodeWithText("Soba noodle salad").performClick()
        waitFor("2 selected")
        compose.onNodeWithText("Add to my recipes").performClick()
        waitFor("2 recipes added. 2 ingredients to link.")
        compose.onAllNodesWithText("Link").assertCountEquals(0)
    }
}
