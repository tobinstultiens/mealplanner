package dev.tobins.mealplanner.app.tracking

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ingredients.FoodSource
import dev.tobins.mealplanner.app.ingredients.ScanResult
import dev.tobins.mealplanner.app.ui.OverlayHost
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
 * The new-food form with the keyboard up (issue 525), framed as `App.kt` frames the diary's screens: under a bottom bar whose
 * height is consumed from the window's insets. The window is handed a keyboard (Robolectric has none of its own): the form's
 * two buttons stay above it and "Save and log" can be pressed while the kcal still have the focus, so that a typed food is
 * logged with no press to close the keyboard. The kcal's key is "Done" and closes it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class NewFoodKeyboardTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val backend = FakeBackend(writing = true, logFood = true)
    private val api = ApiClient(backend.settings)

    @After
    fun tearDown() {
        api.close()
        backend.close()
    }

    /** Log food with the form open from [start], in the frame of the app's tabs; returns the window, to hand it insets. */
    private fun show(start: LogFoodState.Place): View {
        lateinit var window: View
        compose.setContent {
            window = LocalView.current
            CompositionLocalProvider(LocalStrings provides Strings.English) {
                OverlayHost {
                    Scaffold(bottomBar = { Box(Modifier.fillMaxWidth().height(80.dp)) }) { padding ->
                        val bottom = PaddingValues(bottom = padding.calculateBottomPadding())
                        Box(Modifier.padding(bottom).consumeWindowInsets(bottom)) {
                            LogFoodScreen(api, FakeBackend.TODAY, {}, {}, null, start)
                        }
                    }
                }
            }
        }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Save and log").fetchSemanticsNodes().isNotEmpty() }
        return window
    }

    private val kcal = hasContentDescription("kcal") and hasSetTextAction()

    /** Types a name and the kcal, the kcal last so that they keep the focus. */
    private fun typeNameAndKcal() {
        compose.onNode(hasContentDescription("Name") and hasSetTextAction()).performTextReplacement("Oat bar")
        compose.onNode(kcal).performClick().performTextReplacement("400")
    }

    /** The window gets a keyboard [height] high  (and a navigation bar of 48) and the screen makes room for it; returns the keyboard's top. */
    private fun keyboardUp(window: View, height: Int = 250): Float {
        compose.runOnUiThread {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, 48))
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, height))
                .setVisible(WindowInsetsCompat.Type.ime(), true)
                .build()
            ViewCompat.dispatchApplyWindowInsets(window, insets)
        }
        compose.waitForIdle()
        val density = window.resources.displayMetrics.density
        return compose.onRoot().getBoundsInRoot().bottom.value - height / density
    }

    private fun assertButtonsAboveTheKeyboard(top: Float) {
        for (button in listOf("Save only", "Save and log")) {
            val bounds = compose.onNodeWithText(button).assertIsDisplayed().assertIsEnabled().getBoundsInRoot()
            assertTrue(bounds.bottom.value <= top && bounds.top.value > 0f, "$button at $bounds, the keyboard from $top")
        }
    }

    @Test
    fun withTheKeyboardUpOnTheKcalSaveAndLogIsAboveItAndOpensTheSheet() {
        val window = show(LogFoodState.Place(FakeBackend.TODAY, "10:30", newFood = FoodSource.TYPED))
        typeNameAndKcal()

        val top = keyboardUp(window)

        assertButtonsAboveTheKeyboard(top)
        assertTrue(compose.onAllNodes(kcal and isFocused()).fetchSemanticsNodes().isNotEmpty(), "the kcal still have the focus")
        compose.onNodeWithText("Save and log").performClick()
        // The food is saved and its amount sheet is open (what the sheet logs, LogFoodScreenTest checks).
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Log at 10:30").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, backend.changes.count { it.startsWith("POST /api/ingredients ") })
    }

    @Test
    fun theFormOpenedFromTheScannerKeepsItsButtonsAboveTheKeyboardToo() {
        val window = show(
            LogFoodState.Place(FakeBackend.TODAY, "10:30", newFood = FoodSource.BARCODE, scanned = ScanResult.Read("8712345000009")),
        )
        // The scan was looked up and nobody knows it: the form waits for the label, here typed into its fields.
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Not found", substring = true, ignoreCase = true).fetchSemanticsNodes().isNotEmpty() }
        typeNameAndKcal()

        assertButtonsAboveTheKeyboard(keyboardUp(window))
    }

    @Test
    fun theKcalKeyIsDoneAndClosesTheKeyboard() {
        show(LogFoodState.Place(FakeBackend.TODAY, "10:30", newFood = FoodSource.TYPED))
        typeNameAndKcal()

        compose.onNode(kcal).performImeAction()

        compose.waitUntil(10_000) { compose.onAllNodes(kcal and isFocused()).fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("Save and log").assertIsEnabled()
    }
}
