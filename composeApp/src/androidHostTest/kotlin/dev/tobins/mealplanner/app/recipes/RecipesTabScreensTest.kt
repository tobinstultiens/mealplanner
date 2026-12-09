package dev.tobins.mealplanner.app.recipes

import androidx.compose.runtime.CompositionLocalProvider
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
 * puts a serving in the day. The state classes are tested without drawing; this tests that the screens are wired to them.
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

    private fun tab(onOpenShopping: () -> Unit = {}, onOpen: (Long) -> Unit = {}) =
        show { RecipesTab(api, Store.entries.toSet(), onOpen = onOpen, onOpenAll = {}, onOpenShopping = onOpenShopping) }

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
        compose.onNodeWithText("Most fibre").performClick()
        compose.waitUntil(timeoutMillis = 10_000) { "FIBRE AH,LIDL" in backend.rankingsAsked }
    }

    @Test
    fun logItNowOnThePagePutsAServingInTheDay() {
        show { RecipePageScreen(api, 4, onBack = {}, onEdit = {}, onOpenMapping = {}, onOpenSettings = {}, onNotMine = {}) }
        waitFor("If you eat it today")

        compose.onNodeWithText("Log it now").performClick()

        waitFor("Logged one serving of", substring = true)
        assertTrue(backend.changes.any { it.startsWith("POST /api/diary/recipes") && it.contains(""""recipeId":4""") }, backend.changes.toString())
    }

    @Test
    fun theStepperScalesTheAmountsAndPickingTakesThatManyServings() {
        show { RecipePageScreen(api, 4, onBack = {}, onEdit = {}, onOpenMapping = {}, onOpenSettings = {}, onNotMine = {}) }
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
