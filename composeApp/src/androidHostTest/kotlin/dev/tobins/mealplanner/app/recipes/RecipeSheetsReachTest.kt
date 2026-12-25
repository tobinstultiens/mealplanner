package dev.tobins.mealplanner.app.recipes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import kotlin.test.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The sheets of a recipe's menu and photo show its whole name (issue 818), which on a small phone with a large font leaves
 * no room for all the choices: the last one is still in reach.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class RecipeSheetsReachTest {
    @get:Rule
    val compose = createComposeRule()

    private val name = "Slow-cooked chicken thighs with coconut, lemon and spinach, roasted sweet potatoes and a yoghurt dressing"
    private var chosen = 0

    @Before
    fun smallPhone() {
        RuntimeEnvironment.setQualifiers("en-rGB-w360dp-h640dp")
    }

    private fun show(sheet: @Composable () -> Unit) = compose.setContent {
        val density = LocalDensity.current.density
        CompositionLocalProvider(LocalStrings provides Strings.English, LocalDensity provides Density(density, fontScale = 2f), content = sheet)
    }

    private fun choose(text: String) {
        compose.onNodeWithText(text).performScrollTo().assertIsDisplayed().performClick()
        assertEquals(1, chosen)
    }

    @Test
    fun deleteIsInReachUnderALongName() {
        show { RecipeMenu(name, isMeal = true, canCook = true, RecipeMenuActions({}, {}, {}, { chosen++ }), onDismiss = {}) }

        choose("Delete")
    }

    @Test
    fun removingThePhotoIsInReachUnderALongName() {
        show { PhotoMenu(name, canPhotograph = true, canRemove = true, PhotoMenuActions({}, {}, { chosen++ }), onDismiss = {}) }

        choose("Remove the photo")
    }
}
