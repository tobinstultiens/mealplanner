package dev.tobins.mealplanner.app.recipes

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.LocalRecreation
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * What the recipe's page keeps when Android re-creates it (rotation, dark mode, language): the bar with "Undo" after adding a
 * recipe of the bank, for the time it had left (issue 401), which still takes the recipe back.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class RecipeRestorationTest {
    @get:Rule
    val compose = createComposeRule()

    private val backend = FakeBackend()
    private val api = ApiClient(backend.settings)

    @After
    fun tearDown() {
        api.close()
        backend.close()
    }

    private fun waitFor(text: String) =
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    /** Shows recipe [id] where Android makes the activity again, as when the phone turns, at each emulated restore. */
    private fun showRecipe(restoration: StateRestorationTester, id: Long) = restoration.setContent {
        CompositionLocalProvider(LocalStrings provides Strings.English, LocalRecreation provides { true }) {
            RecipePageScreen(api, id, null, onBack = {}, onEdit = {}, onOpen = {}, onDeleted = {})
        }
    }

    @Test
    fun thePlaceOnAPageWithALongNameIsKeptThroughARecreatedScreen() {
        backend.withTitle(4, LONG_NAME)
        RuntimeEnvironment.setQualifiers("en-rGB-w360dp-h640dp")
        RuntimeEnvironment.setFontScale(2f)
        val restoration = StateRestorationTester(compose)
        showRecipe(restoration, 4)
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText("Ingredients for", substring = true).fetchSemanticsNodes().isNotEmpty() }
        // A place in the middle: within the footer's height of the end, the page can come back that much higher, as the
        // footer is not there yet when the place is put back.
        val place = compose.onNodeWithText("Ingredients for", substring = true)
        place.performScrollTo()
        val before = place.getBoundsInRoot()

        restoration.emulateSavedInstanceStateRestore()

        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText("Ingredients for", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        place.assertIsDisplayed()
        assertEquals(before, place.getBoundsInRoot())
    }

    @Test
    fun theUndoAfterAddingARecipeStaysThroughARecreatedScreenAndStillTakesItBack() {
        val restoration = StateRestorationTester(compose)
        showRecipe(restoration, 9)
        waitFor("Add to my recipes")
        compose.onNodeWithText("Add to my recipes").performClick()
        waitFor("“Greek yoghurt pancakes” added")
        compose.mainClock.advanceTimeBy(2_000)

        // The re-created screen asks for the recipe again; that answer, read before the undo, comes after the undo's, as it
        // may when the person taps "Undo" at once (issue 439).
        val reloaded = CountDownLatch(1)
        backend.recipeAnswer = reloaded
        restoration.emulateSavedInstanceStateRestore()
        waitFor("“Greek yoghurt pancakes” added")
        compose.onNodeWithText("Undo").performClick()

        waitFor("Add to my recipes")
        assertEquals("""PUT /api/recipes/9/added {"added":false,"inRotation":true}""", backend.changes.last())
        reloaded.countDown()
        // Once the older answer is sent and the page had a moment to take it, the recipe is still shown as taken out.
        compose.waitUntil(timeoutMillis = 10_000) { backend.answered.count { it == "GET /api/recipes/9" } == backend.requests.count { it == "GET /api/recipes/9" } }
        Thread.sleep(300)
        compose.waitForIdle()
        compose.onNodeWithText("Add to my recipes").assertExists()
    }

    @Test
    fun theUndoAfterAddingStaysThroughARecreatedScreenForTheTimeItHadLeft() {
        val restoration = StateRestorationTester(compose)
        showRecipe(restoration, 9)
        waitFor("Add to my recipes")
        compose.onNodeWithText("Add to my recipes").performClick()
        waitFor("“Greek yoghurt pancakes” added")
        compose.mainClock.advanceTimeBy(3_000)

        restoration.emulateSavedInstanceStateRestore()
        waitFor("“Greek yoghurt pancakes” added")
        // The bar shows for 5 s: 3 s before the screen was made again, so 2 s after it, not 5 s again.
        compose.mainClock.advanceTimeBy(1_500)
        compose.onNodeWithText("Undo").assertExists()
        compose.mainClock.advanceTimeBy(1_000)
        compose.onAllNodesWithText("Undo").assertCountEquals(0)
    }
}
