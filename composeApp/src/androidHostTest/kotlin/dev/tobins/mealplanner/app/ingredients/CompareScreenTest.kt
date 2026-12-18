package dev.tobins.mealplanner.app.ingredients

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.printToString
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.ProductVerdict
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.recipes.RecipesMsg
import dev.tobins.mealplanner.app.shopping.ShoppingMsg
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.CountDownLatch
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The comparison of the stores' products (issue 680) on the fake server: a word typed and searched, the list, two ticked and put
 * side by side; a verdict given on a product's sheet (issue 681).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class CompareScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val backend = FakeBackend()
    private val api = ApiClient(backend.settings)

    @After
    fun tearDown() {
        backend.ahComparisonAnswer?.countDown()
        api.close()
        backend.close()
    }

    private fun show() = compose.setContent {
        CompositionLocalProvider(LocalStrings provides Strings.English) { CompareScreen(api, onBack = {}) }
    }

    /**
     * Waits for [text] up to 10 s. On a time-out it prints what the server was asked and what the screen showed, so a failure
     * on a slow machine says whether a store failed or answered late (issue 728).
     */
    private fun waitFor(text: String) {
        val started = System.nanoTime()
        try {
            compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        } catch (e: ComposeTimeoutException) {
            println("Timed out after ${(System.nanoTime() - started) / 1_000_000} ms waiting for text \"$text\". The server was asked: ${backend.requests}")
            println(compose.onRoot(useUnmergedTree = true).printToString(maxDepth = 20))
            throw e
        }
    }

    /**
     * Waits until both stores have answered: the list is ordered again with each answer, so a row tapped, or looked for, before
     * the other store's answer may be gone by then (issue 728). The count of the list's header is of both stores' products.
     */
    private fun waitForBothStores() = waitFor("8 products")

    private fun search(word: String) {
        compose.onNode(hasSetTextAction()).performTextInput(word)
        compose.onNode(hasSetTextAction()).performImeAction()
    }

    @Test
    fun aWordTypedListsTheProductsAndTwoTickedAreComparedSideBySide() {
        show()
        waitFor("Type a food to see what AH and Jumbo sell")
        search("tortilla wraps")
        waitFor("AH Protein wraps")
        waitFor("Jumbo Low carb wraps 4 stuks")
        assertTrue(backend.requests.count { it == "GET /api/products/compare" } == 2, "each store asked on its own")
        waitFor("8 products · most protein and fibre first")

        compose.onNodeWithContentDescription("Compare: AH Protein wraps at AH").performScrollTo().performClick()
        waitFor("Tick two or three")
        compose.onNodeWithContentDescription("Compare: Jumbo Low carb wraps 4 stuks at Jumbo").performScrollTo().performClick()
        compose.onNodeWithText("Compare 2 side by side").performClick()
        waitFor("Protein for €1")
        waitFor("Carbs")
        compose.onNodeWithText("Close").performClick()
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText("Protein for €1").fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun aProductOnOfferShowsTheStoresPromotionTextInTheListAndTheSheetAndOneWithoutShowsNone() {
        show()
        search("tortilla wraps")
        waitFor("Jumbo Tortilla wraps naturel 6 stuks")
        waitForBothStores()
        val promotion = "2e halve prijs bij aankoop van 2 verpakkingen"
        assertEquals(1, compose.onAllNodesWithText(promotion).fetchSemanticsNodes().size, "one product is on offer, once in the list")
        compose.onNodeWithText("Jumbo Tortilla wraps naturel 6 stuks").performScrollTo().performClick()
        waitFor("Save to my foods")
        assertEquals(2, compose.onAllNodesWithText(promotion).fetchSemanticsNodes().size, "in the list and in the sheet")
    }

    @Test
    fun oneStoresProductsShowWhileTheOtherIsStillBeingAsked() {
        val held = CountDownLatch(1)
        backend.ahComparisonAnswer = held
        show()
        search("tortilla wraps")
        waitFor("Jumbo Low carb wraps 4 stuks")
        waitFor("Still asking AH")
        assertTrue(compose.onAllNodesWithText("AH Protein wraps").fetchSemanticsNodes().isEmpty())

        held.countDown()
        waitFor("AH Protein wraps")
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText("Still asking AH", substring = true).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun saveToMyFoodsSavesTheProductWithItsBarcodeAndShowsItIsOneOfYourFoods() {
        show()
        search("tortilla wraps")
        waitForBothStores()
        compose.onNodeWithText("Jumbo Low carb wraps 4 stuks").performScrollTo().performClick()
        waitFor("Save to my foods")
        compose.onNodeWithText("Save to my foods").performClick()
        waitFor("Saved to your foods: Jumbo Low carb wraps 4 stuks")
        waitFor("In your foods")
        val sent = backend.changes.single { it.startsWith("POST /api/ingredients") }
        val input = Json { ignoreUnknownKeys = true }.decodeFromString(IngredientInput.serializer(), sent.substringAfter(' ').substringAfter(' '))
        assertEquals("8718452012345", input.barcode)
        assertEquals(214.0, input.label!!.per100.kcal)
    }

    @Test
    fun notAgainOnTheSheetIsSelectedKeptAndSinksTheProductUntilItIsPressedAgain() {
        show()
        search("tortilla wraps")
        waitForBothStores()
        compose.onNodeWithText("Jumbo Low carb wraps 4 stuks").performScrollTo().performClick()
        waitFor("Tried it? Your verdict is kept for next time")
        compose.onNodeWithText("Not again").assertIsNotSelected()

        compose.onNodeWithText("Not again").performClick()
        compose.onNodeWithText("Not again").assertIsSelected()
        compose.onNodeWithText("Good").assertIsNotSelected()
        compose.waitUntil(timeoutMillis = 10_000) { backend.productVerdicts["JUMBO:778049ZK"] == ProductVerdict.NOT_AGAIN }
        compose.onNodeWithText("Close").performClick()
        waitFor("You did not like these")

        compose.onNodeWithText("Jumbo Low carb wraps 4 stuks").performScrollTo().performClick()
        waitFor("Tried it? Your verdict is kept for next time")
        compose.onNodeWithText("Not again").performClick()
        compose.onNodeWithText("Not again").assertIsNotSelected()
        compose.waitUntil(timeoutMillis = 10_000) { !backend.productVerdicts.containsKey("JUMBO:778049ZK") }
        compose.onNodeWithText("Close").performClick()
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText("You did not like these").fetchSemanticsNodes().isEmpty() }
    }

    /**
     * Issue 682: only the comparison opened from a recipe has "Use in the recipe", on a product that can be counted; it gives
     * the product, and the account's food it became when it was saved from here first.
     */
    @Test
    fun useInTheRecipeIsThereOnlyFromARecipeAndGivesTheProductWithTheFoodItWasSavedAs() {
        val used = mutableListOf<Pair<String, Long?>>()
        var fromRecipe by mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.English) {
                CompareScreen(
                    api, onBack = {},
                    use = if (fromRecipe) CompareUse(RecipesMsg.EDITOR_COMPARE_USE, countedOnly = true) { product, saved -> used += product.name to saved } else null,
                )
            }
        }
        search("tortilla wraps")
        waitForBothStores()
        compose.onNodeWithText("Jumbo Low carb wraps 4 stuks").performScrollTo().performClick()
        waitFor("Save to my foods")
        assertTrue(compose.onAllNodesWithText("Use in the recipe").fetchSemanticsNodes().isEmpty(), "not from the shopping list")

        // A product without values cannot be counted: no "Use in the recipe" even from a recipe.
        fromRecipe = true
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText("AH Maïs tortilla's").performScrollTo().performClick()
        waitFor("cannot be saved as a food")
        assertTrue(compose.onAllNodesWithText("Use in the recipe").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithText("Close").performClick()

        compose.onNodeWithText("Jumbo Low carb wraps 4 stuks").performScrollTo().performClick()
        waitFor("Use in the recipe")
        compose.onNodeWithText("Use in the recipe").performScrollTo().performClick()
        assertEquals(listOf<Pair<String, Long?>>("Jumbo Low carb wraps 4 stuks" to null), used)

        compose.onNodeWithText("Save to my foods").performScrollTo().performClick()
        waitFor("In your foods")
        compose.onNodeWithText("Use in the recipe").performScrollTo().performClick()
        assertTrue(used.last().second != null, "the food it was saved as: $used")
    }

    /**
     * Issue 715: a product saved as a food in an earlier visit is one of the account's foods on the next, as the server says:
     * its sheet shows "In your foods" in place of "Save to my foods", and from a recipe "Use in the recipe" gives that food.
     */
    @Test
    fun aProductSavedInAnEarlierVisitIsInYourFoodsOnTheNext() {
        val used = mutableListOf<Long?>()
        var visit by mutableStateOf(1)
        compose.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.English) {
                key(visit) { CompareScreen(api, onBack = {}, use = CompareUse(RecipesMsg.EDITOR_COMPARE_USE, countedOnly = true) { _, food -> used += food }) }
            }
        }
        search("tortilla wraps")
        waitForBothStores()
        compose.onNodeWithText("Jumbo Low carb wraps 4 stuks").performScrollTo().performClick()
        waitFor("Save to my foods")
        compose.onNodeWithText("Save to my foods").performClick()
        waitFor("Saved to your foods: Jumbo Low carb wraps 4 stuks")
        val made = backend.catalogue.single { it.name == "Jumbo Low carb wraps 4 stuks" }

        visit = 2
        waitFor("Type a food to see what AH and Jumbo sell")
        search("wraps")
        waitForBothStores()
        compose.onNodeWithText("Jumbo Low carb wraps 4 stuks").performScrollTo().performClick()
        waitFor("Use in the recipe")
        assertEquals(1, compose.onAllNodesWithText("In your foods").fetchSemanticsNodes().size, "the sheet says so")
        assertTrue(compose.onAllNodesWithText("Save to my foods").fetchSemanticsNodes().isEmpty(), "and does not offer it again")
        compose.onNodeWithText("Use in the recipe").performScrollTo().performClick()
        assertEquals(listOf<Long?>(made.id), used)
        assertEquals(1, backend.changes.count { it.startsWith("POST /api/ingredients") }, "no second food")
    }

    /**
     * Issue 683: opened from a row of the shopping list, a product's sheet has "To the shopping list" as its main button, also
     * for a product without values, which a recipe cannot count but a list can take; it gives the product.
     */
    @Test
    fun toTheShoppingListIsTheMainButtonFromARowAlsoForAProductWithoutValues() {
        val taken = mutableListOf<String>()
        compose.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.English) {
                CompareScreen(
                    api, onBack = {}, start = CompareState.Place(typed = "tortillawraps", word = "tortillawraps"),
                    use = CompareUse(ShoppingMsg.TO_THE_LIST, countedOnly = false) { product, _ -> taken += "${product.store}:${product.id}" },
                )
            }
        }
        waitFor("AH Maïs tortilla's")
        waitForBothStores()
        compose.onNode(hasSetTextAction(), useUnmergedTree = true).assertTextContains("tortillawraps")
        compose.onNodeWithText("AH Maïs tortilla's").performScrollTo().performClick()
        waitFor("To the shopping list")
        assertTrue(compose.onAllNodesWithText("Use in the recipe").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithText("To the shopping list").performScrollTo().performClick()
        assertEquals(listOf("AH:441230"), taken)
    }

    @Test
    fun aProductWithoutValuesAndNothingFoundSaySo() {
        show()
        search("tortilla wraps")
        waitFor("AH Maïs tortilla's")
        waitForBothStores()
        waitFor("No nutrition values known")
        compose.onNode(hasSetTextAction()).performTextReplacement("nothing at all")
        compose.onNode(hasSetTextAction()).performImeAction()
        waitFor("Nothing found for “nothing at all”.")
        assertTrue(compose.onAllNodesWithText("AH Maïs tortilla's").fetchSemanticsNodes().isEmpty())
    }
}
