package dev.tobins.mealplanner.app.ui

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ingredients.CompareScreen
import dev.tobins.mealplanner.app.ingredients.FoodSource
import dev.tobins.mealplanner.app.ingredients.NewFoodScreen
import dev.tobins.mealplanner.app.recipes.RecipeEditorScreen
import dev.tobins.mealplanner.app.tracking.LogFoodScreen
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertTrue

/**
 * The bars fixed to the bottom of a full screen keep clear of the phone's gesture handle or navigation buttons (issue 765).
 * Robolectric has no system bars, so each screen is handed a navigation bar of 48 pixels and what the bar holds must end above it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class BottomBarsInsetTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val backend = FakeBackend(writing = true, logFood = true)
    private val api = ApiClient(backend.settings)

    @After
    fun tearDown() {
        api.close()
        backend.close()
    }

    private fun show(screen: @Composable () -> Unit): View {
        lateinit var window: View
        compose.setContent {
            window = LocalView.current
            CompositionLocalProvider(LocalStrings provides Strings.English) { screen() }
        }
        return window
    }

    /** Gives [window] a navigation bar of 48 pixels, then checks that what [content] shows ends above it. */
    private fun assertAboveNavigationBar(window: View, content: () -> SemanticsNodeInteraction) {
        compose.waitUntil(10_000) { runCatching { content().assertExists() }.isSuccess }
        compose.runOnUiThread {
            val insets = WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, 48)).build()
            ViewCompat.dispatchApplyWindowInsets(window, insets)
        }
        compose.waitForIdle()
        val limit = compose.onRoot().getBoundsInRoot().bottom.value - 48 / window.resources.displayMetrics.density
        val bottom = content().getBoundsInRoot().bottom.value
        assertTrue(bottom <= limit, "the bar's content ends at $bottom, the navigation bar starts at $limit")
    }

    @Test
    fun theComparisonsBarEndsAboveTheNavigationBar() {
        val window = show { CompareScreen(api, onBack = {}) }
        assertAboveNavigationBar(window) { compose.onNodeWithContentDescription("Tick two or three with the plus", substring = true) }
    }

    @Test
    fun logFoodsBarEndsAboveTheNavigationBar() {
        val window = show { LogFoodScreen(api, FakeBackend.TODAY, {}, {}) }
        assertAboveNavigationBar(window) { compose.onNodeWithText("Log at", substring = true) }
    }

    @Test
    fun theNewFoodFormsBarEndsAboveTheNavigationBar() {
        val window = show { NewFoodScreen(api, FoodSource.TYPED, { _, _ -> }, {}) }
        assertAboveNavigationBar(window) { compose.onNodeWithText("Save and log") }
    }

    @Test
    fun theRecipeEditorsBarEndsAboveTheNavigationBar() {
        val window = show { RecipeEditorScreen(api, null, onDone = {}, onCancel = {}) }
        assertAboveNavigationBar(window) { compose.onAllNodesWithText("Save")[0] }
    }
}
