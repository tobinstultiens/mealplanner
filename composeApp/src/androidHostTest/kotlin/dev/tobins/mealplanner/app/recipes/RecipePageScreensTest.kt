package dev.tobins.mealplanner.app.recipes

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.printToString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A recipe's page and its menu on the fake server (issue 535): "Add to my recipes" on a recipe of the bank, "Duplicate",
 * "Not a meal" and "Delete" on one of mine, each "Undo" on its bar, and "Copy one of mine" in the New recipe sheet. The page
 * and "My recipes" are shown one after the other as the app shows them, with the app's one bar between them.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class RecipePageScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private val backend = FakeBackend()
    private val api = ApiClient(backend.settings)

    /** The recipe whose page is open, as App's `openRecipeId`; null for "My recipes". */
    private var opened by mutableStateOf<Long?>(null)

    /** What "Copy one of mine" opened the editor with, as App's `copiedRecipe`. */
    private var copied: RecipeDraft? = null

    /** A tall phone, so that the whole page is on screen. */
    @Before
    fun tallPhone() {
        RuntimeEnvironment.setQualifiers("en-rGB-w411dp-h1600dp")
    }

    @After
    fun tearDown() {
        api.close()
        backend.close()
    }

    /** The page of recipe [start], or "My recipes" for null, and what the page and the tab open, as App does it. */
    private fun showApp(start: Long?, strings: Strings = Strings.English) {
        opened = start
        compose.setContent {
            CompositionLocalProvider(LocalStrings provides strings) {
                val undo = rememberRecipeUndo()
                val id = opened
                if (id != null) {
                    key(id) {
                        RecipePageScreen(
                            api, id, null,
                            onBack = { opened = null },
                            onEdit = {},
                            onOpen = { opened = it },
                            onDeleted = { opened = null; undo.offer(RecipeUndoOffer.Deleted(it.recipeId, it.title)) },
                            undo = undo,
                        )
                    }
                } else {
                    RecipesTab(
                        api, Store.entries.toSet(), RecipesPart.MINE, {}, onOpen = { opened = it }, onOpenFromBank = { opened = it },
                        onNewRecipe = {}, onPasteRecipe = {}, onOpenShopping = {}, onCopied = { copied = it }, undo = undo,
                    )
                }
            }
        }
    }

    /** Waits for [condition] up to 10 s; on a time-out it prints what the screen showed and what the server was asked. */
    private fun await(what: String, condition: () -> Boolean) {
        try {
            compose.waitUntil(timeoutMillis = 10_000, condition)
        } catch (e: ComposeTimeoutException) {
            println("Timed out waiting for $what. The server was asked: ${backend.requests}")
            println(compose.onRoot().printToString(maxDepth = 20))
            throw e
        }
    }

    private fun waitFor(text: String) = await("text \"$text\"") { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    /** Waits for the stars, which only one of my recipes has. */
    private fun waitForStars() = await("the stars") { compose.onAllNodesWithContentDescription("Rate 5 stars").fetchSemanticsNodes().isNotEmpty() }

    /** Chooses [choice] in the menu of the page. */
    private fun fromTheMenu(choice: String) {
        compose.onNodeWithContentDescription("More for this recipe").performClick()
        waitFor(choice)
        compose.onAllNodesWithText(choice).onLast().performClick()
    }

    /** A narrow phone with the largest of Android's usual font sizes. */
    private fun smallPhoneWithLargeText() {
        RuntimeEnvironment.setQualifiers("en-rGB-w360dp-h640dp")
        RuntimeEnvironment.setFontScale(2f)
    }

    /** The one Back there is: the page's, or the one that stays at the upper edge once that scrolled away. */
    private fun assertBackAtHand() = compose.onNodeWithContentDescription("Back").assertIsDisplayed()

    @Test
    fun aLongNameAtALargeFontLeavesTheWholePageWithinReach() {
        assertEquals(130, LONG_NAME.length)
        backend.withTitle(4, LONG_NAME)
        smallPhoneWithLargeText()
        showApp(4)
        waitFor("Ingredients for")
        assertBackAtHand()

        compose.onNodeWithText("Serve with rice or flatbread.", substring = true).performScrollTo().assertIsDisplayed()

        assertBackAtHand()
        compose.onNodeWithText("Edit").assertIsDisplayed()
        compose.onNodeWithContentDescription("More for this recipe").assertIsDisplayed()
    }

    @Test
    fun theHeaderOfAShortNameStaysWhereItIsWhenThePageIsScrolled() {
        backend.withTitle(4, "Chicken stew")
        RuntimeEnvironment.setQualifiers("en-rGB-w411dp-h640dp")
        showApp(4)
        waitFor("Ingredients for")
        val before = compose.onNodeWithContentDescription("Back").getBoundsInRoot()

        compose.onNodeWithText("Serve with rice or flatbread.", substring = true).performScrollTo()

        assertBackAtHand()
        assertEquals(before, compose.onNodeWithContentDescription("Back").getBoundsInRoot())
    }

    @Test
    fun aRecipeOfTheBankWithALongNameKeepsAddWithinReachWhenScrolled() {
        backend.withTitle(9, LONG_NAME)
        smallPhoneWithLargeText()
        showApp(9)
        waitFor("Ingredients for")

        compose.onNodeWithText("Serve with rice or flatbread.", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Add to my recipes").assertIsDisplayed().performClick()

        waitForStars()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun whatGetsTheFocusIsScrolledToBelowTheHeaderThatStays() {
        backend.withTitle(4, "Chicken stew")
        RuntimeEnvironment.setQualifiers("en-rGB-w411dp-h500dp")
        // A keyboard user: only then does a star take the focus.
        val keyboard = object : InputModeManager {
            override val inputMode = InputMode.Keyboard

            override fun requestInputMode(inputMode: InputMode) = inputMode == InputMode.Keyboard
        }
        compose.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.English, LocalInputModeManager provides keyboard) {
                RecipePageScreen(api, 4, null, onBack = {}, onEdit = {}, onOpen = {}, onDeleted = {})
            }
        }
        waitFor("Ingredients for")
        compose.onNodeWithText("Serve with rice or flatbread.", substring = true).performScrollTo()

        compose.onNodeWithContentDescription("Rate 3 stars").requestFocus().assertIsFocused()
        compose.waitForIdle()

        val header = compose.onNodeWithContentDescription("Back").getBoundsInRoot()
        val star = compose.onNodeWithContentDescription("Rate 3 stars").getBoundsInRoot()
        assertTrue(star.top >= header.bottom, "the star at $star is under the header's Back at $header")
    }

    @Test
    fun aRecipeOfTheBankHasAddInPlaceOfEditAndTheMenuAndIsRatedOnceAdded() {
        showApp(9)
        waitFor("Ingredients for")
        compose.onAllNodesWithText("Edit").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("More for this recipe").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("Rate 5 stars").assertCountEquals(0)

        compose.onNodeWithText("Add to my recipes").performClick()
        waitFor("“Greek yoghurt pancakes” added")
        assertEquals(listOf("""PUT /api/recipes/9/added {"added":true,"inRotation":true}"""), backend.changes)
        // Now it is one of mine: rated, edited, with its menu.
        waitForStars()
        compose.onNodeWithText("Edit").assertExists()
    }

    @Test
    fun deleteGoesToMyRecipesWhereUndoBringsTheRecipeBackAndOpensIt() {
        showApp(3)
        waitForStars()

        fromTheMenu("Delete")
        waitFor("Deleted Tuna pasta salad")
        assertNull(opened)
        // Taken from the cooking site and not changed in the app, it went back to the bank.
        assertFalse(backend.row(3).added)

        compose.onNodeWithText("Undo").performClick()
        await("the page again") { opened == 3L }
        waitForStars()
        assertTrue(backend.row(3).added)
        assertEquals(listOf("POST /api/recipes/3/delete ", "POST /api/recipes/3/restore "), backend.changes)
    }

    @Test
    fun aRecipeMadeInTheAppIsDeletedWithoutAQuestionAndLeavesThePage() {
        showApp(7)
        waitForStars()

        fromTheMenu("Delete")
        waitFor("Deleted Peanut sauce")

        assertEquals(listOf("POST /api/recipes/7/delete "), backend.changes)
        assertTrue(backend.rows.none { it.id == 7L })
    }

    @Test
    fun aPlannedRecipeCannotBeDeletedAndTheSentenceIsShown() {
        showApp(2)
        waitForStars()

        fromTheMenu("Delete")

        waitFor("Could not delete: “Chickpea salad with feta and roasted peppers” is planned on Fri 20 Nov")
        assertEquals(2L, opened, "still on its page")
        assertTrue(backend.row(2).added)
    }

    @Test
    fun duplicateOpensTheCopyWithTheBarAndUndoDeletesTheCopyAndOpensTheOriginal() {
        showApp(4)
        waitForStars()

        fromTheMenu("Duplicate")
        waitFor("Copy made, open here")
        assertEquals(13L, opened)
        waitFor("Slow-cooked chicken thighs with coconut, lemon and spinach (copy)")

        compose.onNodeWithText("Undo").performClick()
        await("the original again") { opened == 4L }
        assertEquals(listOf("POST /api/recipes/4/copy ", "DELETE /api/recipes/13 "), backend.changes)
        assertTrue(backend.rows.none { it.id == 13L })
    }

    @Test
    fun notAMealKeepsItsSlotsAndTheMenuOffersToTurnItBack() {
        showApp(4)
        waitForStars()

        fromTheMenu("Not a meal")
        waitFor("stays out of This week")
        assertTrue(backend.changes.single().startsWith("""PUT /api/recipes/4/settings {"kind":"COMPONENT""""), backend.changes.toString())

        fromTheMenu("A meal after all")
        waitFor("is a meal again")
        assertTrue(backend.changes.last().startsWith("""PUT /api/recipes/4/settings {"kind":"MEAL""""), backend.changes.toString())
    }

    @Test
    fun copyOneOfMineAsksWhichRecipeAndOpensItsCopyInTheEditorWithoutSavingIt() {
        showApp(null)
        waitFor("Lentil soup")

        compose.onNodeWithText("New recipe").performClick()
        waitFor("Copy one of mine")
        compose.onNodeWithText("Copy one of mine").performClick()
        await("the sheet's rows") { compose.onAllNodesWithText("Lentil soup").fetchSemanticsNodes().size > 1 }
        compose.onAllNodesWithText("Lentil soup").onLast().performClick()

        await("the editor") { copied != null }
        assertEquals("Lentil soup (copy)", copied?.title)
        assertEquals(emptyList(), backend.changes, "nothing is saved before Save")
        assertTrue(backend.rows.none { it.id == 13L })
    }

    /**
     * The "Add to my recipes" of a bank recipe's page: under the title, inside the page's margin of 16 dp and on one line, on
     * the phone of the emulator check (411 dp).
     */
    private fun assertTheAddButtonStandsUnderTheTitle(strings: Strings, title: String, label: String) {
        showApp(9, strings)
        waitFor(label)
        val button = compose.onNodeWithText(label).getBoundsInRoot()
        val page = compose.onRoot().getBoundsInRoot()
        assertTrue(button.top >= compose.onNodeWithText(title).getBoundsInRoot().bottom, "the button is not under the title")
        assertTrue(button.right <= page.right - 16.dp, "the button ends at ${button.right}, the margin at ${page.right - 16.dp}")
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(label, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.single().lineCount, "$label takes ${layouts.single().lineCount} lines")
    }

    @Test
    fun theAddButtonOfABankRecipeStandsUnderTheTitleOnOneLine() = assertTheAddButtonStandsUnderTheTitle(Strings.English, "Greek yoghurt pancakes", "Add to my recipes")

    @Test
    fun theAddButtonOfABankRecipeStandsUnderTheTitleOnOneLineInDutch() = assertTheAddButtonStandsUnderTheTitle(Strings.Dutch, "Greek yoghurt pancakes", "Aan mijn recepten toevoegen")
}
