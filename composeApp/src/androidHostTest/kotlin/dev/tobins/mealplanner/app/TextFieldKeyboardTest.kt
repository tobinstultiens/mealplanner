package dev.tobins.mealplanner.app

import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import dev.tobins.mealplanner.app.ingredients.FoodSource
import dev.tobins.mealplanner.app.recipes.RecipeEditorScreen
import dev.tobins.mealplanner.app.tracking.LogFoodScreen
import dev.tobins.mealplanner.app.tracking.LogFoodState
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * What a field asks of the keyboard when it is focused, read as the keyboard reads it (the `EditorInfo` the field hands
 * the input method): the recipe's name and the new food's name start a sentence with a capital, the food search does not
 * (issue 672). `TextFieldsSayTheirKeyboardTest` makes sure every field says which of the two it is; this one checks that
 * what it says reaches the keyboard.
 */
@OptIn(ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class TextFieldKeyboardTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val backend = FakeBackend(writing = true, logFood = true)
    private val api = ApiClient(backend.settings)

    /** The editor info of the field that started the last input session. */
    private var asked: EditorInfo? = null

    @After
    fun tearDown() {
        api.close()
        backend.close()
    }

    private fun show(screen: @Composable () -> Unit) = compose.setContent {
        CompositionLocalProvider(LocalStrings provides Strings.English) {
            InterceptPlatformTextInput(
                interceptor = { request, next ->
                    asked = EditorInfo().also { request.createInputConnection(it) }
                    next.startInputMethod(request)
                },
                content = screen,
            )
        }
    }

    /**
     * Focuses [field] and says whether the keyboard was asked to start the text with a capital. A field that has the focus when
     * the screen opens has asked already, so the last request is read once [field] has the focus.
     */
    private fun startsWithCapital(field: SemanticsMatcher): Boolean {
        compose.onNode(field).performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(field and isFocused()).fetchSemanticsNodes().isNotEmpty() && asked != null }
        return assertNotNull(asked).inputType and InputType.TYPE_TEXT_FLAG_CAP_SENTENCES != 0
    }

    @Test
    fun aRecipesNameStartsWithACapital() {
        show { RecipeEditorScreen(api, null, onDone = {}, onCancel = {}) }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Name").fetchSemanticsNodes().isNotEmpty() }

        assertEquals(true, startsWithCapital(hasText("Name") and hasSetTextAction()))
    }

    @Test
    fun aNewFoodsNameStartsWithACapitalAndTheFoodSearchDoesNot() {
        show { LogFoodScreen(api, FakeBackend.TODAY, {}, {}, null, LogFoodState.Place(FakeBackend.TODAY, "10:30")) }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("skyr", substring = true).fetchSemanticsNodes().isNotEmpty() }

        assertEquals(false, startsWithCapital(hasText("skyr", substring = true) and hasSetTextAction()))
    }

    @Test
    fun theNameOfAFoodTypedByHandStartsWithACapital() {
        show { LogFoodScreen(api, FakeBackend.TODAY, {}, {}, null, LogFoodState.Place(FakeBackend.TODAY, "10:30", newFood = FoodSource.TYPED)) }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Save and log").fetchSemanticsNodes().isNotEmpty() }

        assertEquals(true, startsWithCapital(hasContentDescription("Name") and hasSetTextAction()))
    }
}
