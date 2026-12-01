package dev.tobins.mealplanner.app.recipes

import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The recipe screen's switches: "In my rotation" first, "As written" last of all; the planner chips above it are toggleable too. */
private val isSwitch = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)

/**
 * What the recipe screen keeps when Android re-creates it (rotation, dark mode, language): "As written" of a recipe
 * opened from a meal, and the message with "Undo" after adding a recipe or putting it back, for the time it had left.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class RecipeRestorationTest {
    @get:Rule
    val compose = createComposeRule()

    private val backend = FakeBackend(false, false, false, false)
    private val api = ApiClient(backend.settings)

    @After
    fun tearDown() {
        api.close()
        backend.close()
    }

    @Test
    fun theAsWrittenSwitchSurvivesARecreatedScreen() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.English) {
                RecipeDetailScreen(api, 4, null, {}, {}, meal = MealToCook(4, 0.75, 1.5, skipped = false))
            }
        }
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(isSwitch).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("525 g chicken thigh fillet", substring = true).assertExists()

        compose.onAllNodes(isSwitch).onLast().performScrollTo().performClick()
        compose.onNodeWithText("700 g chicken thigh fillet", substring = true).assertExists()

        restoration.emulateSavedInstanceStateRestore()
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(isSwitch).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(isSwitch).onLast().assertIsOn()
        compose.onNodeWithText("700 g chicken thigh fillet", substring = true).assertExists()
    }

    private fun waitFor(text: String) =
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    /** Shows recipe [id] where Android makes the activity again, as when the phone turns, at each emulated restore. */
    private fun showRecipe(restoration: StateRestorationTester, id: Long) = restoration.setContent {
        CompositionLocalProvider(LocalStrings provides Strings.English, LocalRecreation provides { true }) { RecipeDetailScreen(api, id, null, {}, {}) }
    }

    @Test
    fun theUndoAfterAddingARecipeStaysThroughARecreatedScreenAndStillTakesItBack() {
        val restoration = StateRestorationTester(compose)
        showRecipe(restoration, 9)
        waitFor("Add to my recipes")
        compose.onNodeWithText("Add to my recipes").performClick()
        waitFor("“Greek yoghurt pancakes” added")
        compose.mainClock.advanceTimeBy(4_000)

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
        // Once the page has taken the older answer (it asks for the routines after it), the recipe is still shown as taken out.
        compose.waitUntil(timeoutMillis = 10_000) { backend.requests.count { it == "GET /api/routines" } == 2 }
        compose.waitForIdle()
        compose.onNodeWithText("Add to my recipes").assertExists()
    }

    @Test
    fun theUndoAfterPuttingARecipeBackStaysThroughARecreatedScreenForTheTimeItHadLeft() {
        val restoration = StateRestorationTester(compose)
        showRecipe(restoration, 3)
        waitFor("In my rotation")
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("Remove from my recipes").performClick()
        waitFor("“Tuna pasta salad” is back in the bank")
        compose.mainClock.advanceTimeBy(4_000)

        restoration.emulateSavedInstanceStateRestore()
        waitFor("“Tuna pasta salad” is back in the bank")
        // A long snackbar shows for 10 s: 4 s before the screen was made again, so 6 s after it, not 10 s again.
        compose.mainClock.advanceTimeBy(5_000)
        compose.onNodeWithText("Undo").assertExists()
        compose.mainClock.advanceTimeBy(1_500)
        compose.onAllNodesWithText("Undo").assertCountEquals(0)
    }

    @Test
    fun theUndoDoesNotComeBackWhenTheEditorWasOpenedAndClosed() {
        var editing by mutableStateOf(false)
        // As the app shows the page and its editor: each in a place of its own, the page saved while the editor covers it.
        compose.setContent {
            val screens = rememberSaveableStateHolder()
            CompositionLocalProvider(LocalStrings provides Strings.English) {
                if (editing) screens.SaveableStateProvider("editor:9") { Text("Editing") }
                else screens.SaveableStateProvider("recipe:9") { RecipeDetailScreen(api, 9, null, {}, { editing = true }) }
            }
        }
        waitFor("Add to my recipes")
        compose.onNodeWithText("Add to my recipes").performClick()
        waitFor("“Greek yoghurt pancakes” added")
        compose.mainClock.advanceTimeBy(2_000)

        editing = true
        waitFor("Editing")
        editing = false
        waitFor("In my rotation")

        // Its time ran on while the editor was open: it comes back after a rotation only (issue 433).
        compose.onAllNodesWithText("Undo").assertCountEquals(0)
        compose.onAllNodesWithText("“Greek yoghurt pancakes” added").assertCountEquals(0)
    }
}
