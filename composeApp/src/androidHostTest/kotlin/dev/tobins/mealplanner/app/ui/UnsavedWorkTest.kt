package dev.tobins.mealplanner.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals

/** What the guards on screen say is unsaved, together: a form over another (issue 526). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class UnsavedWorkTest {
    @get:Rule
    val compose = createComposeRule()

    private val work = UnsavedWork()

    @Test
    fun aFormOverAnotherThatIsCancelledLeavesTheOnesChangesStanding() {
        var recipeChanged by mutableStateOf(true)
        var productOpen by mutableStateOf(false)
        var productChanged by mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.English, LocalUnsavedWork provides work) {
                UnsavedChangesGuard(recipeChanged) {}
                // The recipe's guard stays composed while the product's form is in front of it, as the editor's does.
                if (productOpen) UnsavedChangesGuard(productChanged) {}
            }
        }
        compose.waitForIdle()
        assertEquals(true, work.dirty)

        productOpen = true
        compose.waitForIdle()
        productChanged = true
        compose.waitForIdle()
        productChanged = false
        compose.waitForIdle()
        assertEquals(true, work.dirty, "the product form reporting nothing unsaved does not say the recipe has none")

        productOpen = false
        compose.waitForIdle()
        assertEquals(true, work.dirty, "cancelling the product form leaves the recipe's changes")

        recipeChanged = false
        compose.waitForIdle()
        assertEquals(false, work.dirty)
    }
}
