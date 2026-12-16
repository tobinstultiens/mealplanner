package dev.tobins.mealplanner.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ingredients.FoodSource
import dev.tobins.mealplanner.app.ingredients.NewFoodScreen
import dev.tobins.mealplanner.app.ingredients.ProductScreen
import dev.tobins.mealplanner.app.tracking.LogFoodScreen
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Issue 617: a form that asks "Discard your changes?" still asks after Android made the screen anew under it (the phone
 * turned, the language or the font size changed), and what was typed is still there. The profile's and the recipe
 * editor's are in [UnsavedChangesTest]; here are New food (alone and as Log food opens it) and the product form.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class UnsavedAfterRecreationTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val backend = FakeBackend()
    private val api = ApiClient(backend.settings)
    private val restoration by lazy { StateRestorationTester(compose) }
    private var left = 0

    @After
    fun tearDown() {
        api.close()
        backend.close()
    }

    private fun show(content: @Composable () -> Unit) = restoration.setContent {
        CompositionLocalProvider(LocalStrings provides Strings.English) { OverlayHost { content() } }
    }

    private fun waitFor(text: String) =
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun field(description: String) = compose.onNode(hasContentDescription(description) and hasSetTextAction())

    private fun shown(description: String): String = field(description).fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun systemBack() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun questionAsked() = compose.onAllNodesWithText("Discard your changes?").fetchSemanticsNodes().isNotEmpty()

    @Test
    fun newFoodAsksAfterARecreationWithTheTypingStillThere() {
        show { NewFoodScreen(api, FoodSource.TYPED, { _, _ -> }, { left++ }) }
        waitFor("Name")
        field("Name").performScrollTo().performTextReplacement("Oat bar")
        field("kcal").performScrollTo().performTextReplacement("410")

        restoration.emulateSavedInstanceStateRestore()
        waitFor("Name")
        assertEquals("Oat bar", shown("Name"))
        assertEquals("410", shown("kcal"))
        systemBack()
        assertTrue(questionAsked())
        assertEquals(0, left)
    }

    @Test
    fun newFoodOpenedFromLogFoodAsksAfterARecreationWithTheTypingStillThere() {
        show { LogFoodScreen(api, FakeBackend.TODAY, { left++ }, {}) }
        waitFor("Type")
        compose.onNodeWithText("Type").performScrollTo().performClick()
        waitFor("Name")
        field("Name").performScrollTo().performTextReplacement("Oat bar")
        field("kcal").performScrollTo().performTextReplacement("410")

        restoration.emulateSavedInstanceStateRestore()
        waitFor("Name")
        assertEquals("Oat bar", shown("Name"))
        assertEquals("410", shown("kcal"))
        systemBack()
        assertTrue(questionAsked())
        assertEquals(0, left)
    }

    @Test
    fun theProductFormAsksAfterARecreationWithTheTypingStillThere() {
        show { ProductScreen(api, null, onDone = {}, onCancel = { left++ }) }
        waitFor("Name")
        compose.onNodeWithText("Name").performTextReplacement("Snack")

        restoration.emulateSavedInstanceStateRestore()
        waitFor("Name")
        compose.onNodeWithText("Name").assertTextContains("Snack")
        systemBack()
        assertTrue(questionAsked())
        assertEquals(0, left)
    }
}
