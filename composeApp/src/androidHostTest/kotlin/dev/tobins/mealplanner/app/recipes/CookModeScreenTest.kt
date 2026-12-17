package dev.tobins.mealplanner.app.recipes

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals

/** Cook mode as it is used: opened from the recipe, ticked off, and kept through a re-created screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class CookModeScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val backend = FakeBackend()
    private val api = ApiClient(backend.settings)

    @After
    fun tearDown() {
        api.close()
        backend.close()
    }

    private fun show(initiallyCooking: Boolean = true) {
        compose.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.English) {
                RecipePageScreen(api, 4, null, {}, {}, {}, {}, initiallyCooking = initiallyCooking)
            }
        }
    }

    private fun waitFor(text: String) = compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    private fun tapStep(number: Int) = compose.onNodeWithText("Step $number", substring = true).performScrollTo().performClick()

    @Test
    fun tappingAStepMovesTheCurrentOneOnUntilAllAreDone() {
        show()
        waitFor("Step 1 · Now")
        // The amounts as the recipe writes them, for its 2 servings.
        compose.onNodeWithText("700 g chicken thigh fillet", substring = true).assertExists()

        tapStep(1)
        compose.onNodeWithText("Step 2 · Now").assertExists()
        tapStep(2)
        tapStep(3)
        tapStep(4)
        tapStep(5)
        compose.onNodeWithText("All steps done", substring = true).performScrollTo().assertExists()
        assertEquals(emptyList(), backend.changes, "cook mode sends nothing")
    }

    @Test
    fun theTicksSurviveARecreatedScreen() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.English) {
                RecipePageScreen(api, 4, null, {}, {}, {}, {}, initiallyCooking = true)
            }
        }
        waitFor("Step 1 · Now")
        tapStep(1)
        compose.onNodeWithText("Step 2 · Now").assertExists()

        restoration.emulateSavedInstanceStateRestore()
        waitFor("Step 2 · Now")
        compose.onNodeWithText("Step 1 · Now").assertDoesNotExist()
    }

    @Test
    fun aRecipeWithIngredientsButNoStepsShowsItsIngredientsOnly() {
        val recipe = kotlinx.coroutines.runBlocking { api.recipe(4) }.copy(instructions = "")
        compose.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.English) {
                CookMode(recipe, null, CookProgress(), {})
            }
        }
        waitFor("chicken thigh fillet")
        compose.onNodeWithText("Steps").assertDoesNotExist()
        compose.onNodeWithText("This recipe has no instructions", substring = true).assertDoesNotExist()
    }

    @Test
    fun theSystemBackLeavesCookModeForTheRecipe() {
        var left = false
        compose.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.English) {
                RecipePageScreen(api, 4, null, { left = true }, {}, {}, {}, initiallyCooking = true)
            }
        }
        waitFor("Step 1 · Now")

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("Cook: one step a screen")
        compose.onNodeWithText("Step 1 · Now").assertDoesNotExist()
        assertEquals(false, left, "the recipe stays open")
    }

    @Test
    fun theWayIntoCookModeBesideTheStepsOpensItAndBackLeavesItForTheRecipe() {
        show(initiallyCooking = false)
        waitFor("Cook: one step a screen")
        compose.onNodeWithText("Cook: one step a screen").performScrollTo().performClick()
        waitFor("Step 1 · Now")

        compose.onNodeWithContentDescription("Back").performClick()
        waitFor("Cook: one step a screen")
        compose.onNodeWithText("Step 1 · Now").assertDoesNotExist()
    }
}
