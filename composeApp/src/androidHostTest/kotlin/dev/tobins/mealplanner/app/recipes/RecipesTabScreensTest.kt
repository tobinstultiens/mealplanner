package dev.tobins.mealplanner.app.recipes

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.fakeImageLoader
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The Recipes tab and the recipe's page on the fake server (issue 472): a recipe picked on the tab is counted in the bar and
 * taken back, the chips and the order ask for a new ranking, the bar leads to the shopping list, and "Log it now" on a page
 * puts a serving in the day; "New recipe" opens the sheet of the ways to start one, and the control above the parts changes the
 * part (issue 533). The state classes are tested without drawing; this tests that the screens are wired to them.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class RecipesTabScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private val backend = FakeBackend()
    private val api = ApiClient(backend.settings)

    /** A tall phone, so that every card is on screen: a lazy list only composes the rows it shows. */
    @Before
    fun tallPhone() {
        RuntimeEnvironment.setQualifiers("en-rGB-w411dp-h2600dp")
    }

    @After
    fun tearDown() {
        api.close()
        backend.close()
    }

    private fun show(content: @androidx.compose.runtime.Composable () -> Unit) =
        compose.setContent { CompositionLocalProvider(LocalStrings provides Strings.English) { content() } }

    private fun waitFor(text: String, substring: Boolean = false) =
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty() }

    /** The part of the tab shown; the tab changes it as App does. */
    private var part by mutableStateOf(RecipesPart.WEEK)

    private fun tab(onOpenShopping: () -> Unit = {}, onOpen: (Long) -> Unit = {}, onNewRecipe: () -> Unit = {}, onPasteRecipe: () -> Unit = {}) =
        show {
            RecipesTab(
                api, Store.entries.toSet(), part, onPart = { part = it }, onOpen = onOpen, onOpenFromBank = {},
                onNewRecipe = onNewRecipe, onPasteRecipe = onPasteRecipe, onOpenShopping = onOpenShopping,
            )
        }

    @Test
    fun theTabOpensOnThisWeekAndTheControlShowsTheOtherPartsWithTheirNumbers() {
        tab()
        waitFor("Pick for this week")
        compose.onNode(hasText("This week") and isSelected()).assertExists()
        waitFor("My recipes\u00A0·\u00A07")
        waitFor("Bank\u00A0·\u00A05")

        compose.onNodeWithText("My recipes\u00A0·\u00A07").performClick()
        assertEquals(RecipesPart.MINE, part)
        waitFor("Tuna pasta salad")
        compose.onNode(hasText("My recipes\u00A0·\u00A07") and isSelected()).assertExists()

        compose.onNodeWithText("Bank\u00A0·\u00A05").performClick()
        assertEquals(RecipesPart.BANK, part)
        waitFor("Greek yoghurt pancakes")
    }

    @Test
    fun newRecipeOpensTheSheetAndTypeItTheEmptyEditor() {
        var typed = 0
        tab(onNewRecipe = { typed++ })
        waitFor("New recipe")
        compose.onNodeWithText("New recipe").performClick()
        waitFor("Type it")
        waitFor("Start empty. One line per ingredient, such as “400 ml coconut milk”.")

        compose.onNodeWithText("Type it").performClick()
        assertEquals(1, typed)
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText("Type it").fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun pasteARecipeIsAboveTypeItInTheSheetAndOpensThePasteScreen() {
        var pasted = 0
        var typed = 0
        tab(onNewRecipe = { typed++ }, onPasteRecipe = { pasted++ })
        waitFor("New recipe")
        compose.onNodeWithText("New recipe").performClick()
        waitFor("Paste a recipe")
        waitFor("Text from anywhere, or a link. The name, servings, ingredients and steps are read from it.")
        val paste = compose.onNodeWithText("Paste a recipe").fetchSemanticsNode().boundsInRoot
        val type = compose.onNodeWithText("Type it").fetchSemanticsNode().boundsInRoot
        assertTrue(paste.bottom <= type.top, "Paste a recipe is above Type it")

        compose.onNodeWithText("Paste a recipe").performClick()
        assertEquals(1 to 0, pasted to typed)
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText("Paste a recipe").fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun newRecipeIsInTheTitleOfEveryPartAndCancelClosesTheSheet() {
        var typed = 0
        tab(onNewRecipe = { typed++ })
        for (shown in RecipesPart.entries) {
            part = shown
            waitFor("New recipe")
            compose.onNodeWithText("New recipe").performClick()
            waitFor("Type it")
            compose.onNodeWithText("Cancel").performClick()
            compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText("Type it").fetchSemanticsNodes().isEmpty() }
        }
        assertEquals(0, typed)
    }

    @Test
    fun aPickedRecipeIsCountedInTheBarAndTakenBack() {
        tab()
        waitFor("Pick for this week")
        waitFor("0 dinners picked, no days attached")

        compose.onAllNodesWithText("Pick for this week").onFirst().performClick()
        waitFor("1 dinner picked, no days attached")
        waitFor("Picked for this week")
        assertTrue(backend.changes.any { it.startsWith("PUT /api/picks/") && it.endsWith("""{"servings":2}""") }, backend.changes.toString())

        compose.onNodeWithText("Picked for this week").performClick()
        waitFor("0 dinners picked, no days attached")
        assertTrue(backend.changes.any { it.startsWith("DELETE /api/picks/") })
    }

    @Test
    fun aCardShowsTheRecipesPhotoBesideItsTitleAndACardWithoutOneHasNoPlaceForIt() {
        compose.setContent {
            CompositionLocalProvider(
                LocalStrings provides Strings.English,
                LocalRecipeImages provides RecipeImages(fakeImageLoader(RuntimeEnvironment.getApplication()), "http://fake", { null }),
            ) {
                RecipesTab(
                    api, Store.entries.toSet(), RecipesPart.WEEK, onPart = {}, onOpen = {}, onOpenFromBank = {},
                    onNewRecipe = {}, onPasteRecipe = {}, onOpenShopping = {},
                )
            }
        }
        val withPhoto = "Slow-cooked chicken thighs with coconut, lemon and spinach"
        val withoutPhoto = "Chickpea salad with feta and roasted peppers"
        waitFor(withPhoto)
        waitFor(withoutPhoto)

        compose.onNode(hasTestTag(RecipePhotoTag) and hasAnySibling(hasText(withPhoto)), useUnmergedTree = true).assertExists()
        compose.onNode(hasTestTag(RecipePhotoTag) and hasAnySibling(hasText(withoutPhoto)), useUnmergedTree = true).assertDoesNotExist()
        // Two of the ranked recipes have a photo (the chicken thighs and the overnight oats); the other four have none.
        assertEquals(2, compose.onAllNodes(hasTestTag(RecipePhotoTag), useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    fun theBarLeadsToTheShoppingListAndACardToItsRecipe() {
        var shopping = 0
        var opened: Long? = null
        tab(onOpenShopping = { shopping++ }, onOpen = { opened = it })
        waitFor("Slow-cooked chicken thighs with coconut, lemon and spinach")

        compose.onNodeWithText("Shopping list").performClick()
        compose.onNodeWithText("Slow-cooked chicken thighs with coconut, lemon and spinach").performClick()

        assertEquals(1, shopping)
        assertEquals(4L, opened)
    }

    @Test
    fun aStoreSwitchedOffAndAnotherOrderAskTheServerForANewRanking() {
        tab()
        waitFor("Slow-cooked chicken thighs with coconut, lemon and spinach")

        compose.onNodeWithText("Jumbo").performClick()
        compose.waitUntil(timeoutMillis = 10_000) { "SAVING AH,LIDL" in backend.rankingsAsked }
        // The order is one word beside the chips (issue 581), which opens the three.
        compose.onNodeWithText("Biggest saving").performClick()
        waitFor("Most fibre")
        compose.onNodeWithText("Most fibre").performClick()
        compose.waitUntil(timeoutMillis = 10_000) { "FIBRE AH,LIDL" in backend.rankingsAsked }
        waitFor("Most fibre")
        assertTrue(compose.onAllNodesWithText("Biggest saving").fetchSemanticsNodes().isEmpty(), "the menu closed and the word says the new order")
    }

    @Test
    fun aRecreatedTabKeepsTheStoresSwitchedOffTheOrderTheSearchAndThePart() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.English) {
                // The part is the app's to keep over a re-created activity, as App does.
                var shown by rememberSaveable(stateSaver = RecipesPart.Saver) { mutableStateOf(RecipesPart.WEEK) }
                RecipesTab(
                    api, Store.entries.toSet(), shown, onPart = { shown = it }, onOpen = {}, onOpenFromBank = {},
                    onNewRecipe = {}, onPasteRecipe = {}, onOpenShopping = {},
                )
            }
        }
        waitFor("Slow-cooked chicken thighs with coconut, lemon and spinach")
        compose.onNodeWithText("Jumbo").performClick()
        compose.onNodeWithText("Biggest saving").performClick()
        waitFor("Most fibre")
        compose.onNodeWithText("Most fibre").performClick()
        compose.waitUntil(timeoutMillis = 10_000) { "FIBRE AH,LIDL" in backend.rankingsAsked }
        compose.onNodeWithText("My recipes", substring = true).performClick()
        waitFor("Tuna pasta salad")
        compose.onNode(hasContentDescription("Search a name, an ingredient or a tag") and hasSetTextAction()).performTextInput("chickpea")
        waitFor("Chickpea salad with feta and roasted peppers")

        backend.rankingsAsked.clear()
        restoration.emulateSavedInstanceStateRestore()
        waitFor("Chickpea salad with feta and roasted peppers")
        compose.onNode(hasText("My recipes", substring = true) and isSelected()).assertExists()
        compose.onNode(hasText("chickpea") and hasSetTextAction()).assertExists()

        compose.onNodeWithText("This week").performClick()
        waitFor("Most fibre")
        compose.waitUntil(timeoutMillis = 10_000) { backend.rankingsAsked.isNotEmpty() }
        assertEquals(listOf("FIBRE AH,LIDL"), backend.rankingsAsked.distinct(), "the ranking is asked for with Jumbo off and the order chosen")
    }

    @Test
    fun theTabsSearchFindsABankRecipeAndStaysTypedAcrossTheParts() {
        part = RecipesPart.MINE
        tab()
        waitFor("Tuna pasta salad")
        compose.onNode(hasContentDescription("Search a name, an ingredient or a tag") and hasSetTextAction()).performTextInput("chickpea")
        waitFor("Chickpea salad with feta and roasted peppers")

        // The part's count comes with the bank's own answer, which can be later than the list of mine: "Bank" has no number until then.
        waitFor("Bank\u00A0·\u00A05")
        compose.onNodeWithText("Bank\u00A0·\u00A05").performClick()
        waitFor("Harissa chickpea stew")
        assertTrue(compose.onAllNodesWithText("Greek yoghurt pancakes").fetchSemanticsNodes().isEmpty(), "a bank recipe that does not match is left out")
        compose.onNode(hasText("chickpea") and hasSetTextAction()).assertExists()

        compose.onNodeWithText("Breakfast").performClick()
        waitFor("No match for “chickpea” in Breakfast; 1 in another section.")
        compose.onNode(hasContentDescription("Search a name, an ingredient or a tag") and hasSetTextAction()).performTextReplacement("")
        waitFor("Greek yoghurt pancakes")
    }

    @Test
    fun logItNowOnThePagePutsAServingInTheDay() {
        show { RecipePageScreen(api, 4, null, onBack = {}, onEdit = {}, onOpen = {}, onDeleted = {}) }
        waitFor("If you eat it today")

        compose.onNodeWithText("Log it now").performClick()

        waitFor("Logged one serving of", substring = true)
        assertTrue(backend.changes.any { it.startsWith("POST /api/diary/recipes") && it.contains(""""recipeId":4""") }, backend.changes.toString())
    }

    @Test
    fun theStepperScalesTheAmountsAndPickingTakesThatManyServings() {
        show { RecipePageScreen(api, 4, null, onBack = {}, onEdit = {}, onOpen = {}, onDeleted = {}) }
        waitFor("Ingredients for 2")
        waitFor("700 g")

        compose.onNodeWithContentDescription("One serving more").performClick()
        waitFor("Ingredients for 3")
        waitFor("1050 g")

        compose.onNodeWithText("Pick for this week").performClick()
        waitFor("Picked for this week")
        assertTrue(backend.changes.any { it.startsWith("PUT /api/picks/") && it.endsWith("""{"servings":3}""") }, backend.changes.toString())
    }
}
