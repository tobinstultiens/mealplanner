package dev.tobins.mealplanner.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals

/**
 * A layer a screen asks for with [Overlay] (the amount sheet, issue 521) covers the whole app under the [OverlayHost],
 * the bottom bar too, and a screen reader reaches only the layer while it is there; without a host it covers its place.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class OverlayTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun aLayerCoversTheBottomBarAndHidesWhatIsUnderIt() {
        var open by mutableStateOf(true)
        compose.setContent {
            OverlayHost {
                Scaffold(bottomBar = { Text("Diary") }) { padding ->
                    // The layer is asked for inside the screen's padding, and still covers the bar below it.
                    Box(Modifier.fillMaxSize().padding(padding)) {
                        Text("Log food")
                        if (open) Overlay { Box(Modifier.fillMaxSize().testTag("layer")) }
                    }
                }
            }
        }

        compose.waitForIdle()
        assertEquals(compose.onRoot().fetchSemanticsNode().boundsInRoot, compose.onNodeWithTag("layer").fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithText("Diary").assertDoesNotExist()
        compose.onNodeWithText("Log food").assertDoesNotExist()

        open = false
        compose.waitForIdle()
        compose.onNodeWithTag("layer").assertDoesNotExist()
        compose.onNodeWithText("Diary").assertExists()
        compose.onNodeWithText("Log food").assertExists()
    }

    @Test
    fun withoutAHostTheLayerCoversItsPlace() {
        compose.setContent {
            Box(Modifier.fillMaxSize()) {
                Text("Log food")
                Overlay { Box(Modifier.fillMaxSize().testTag("layer")) }
            }
        }

        compose.waitForIdle()
        assertEquals(compose.onRoot().fetchSemanticsNode().boundsInRoot, compose.onNodeWithTag("layer").fetchSemanticsNode().boundsInRoot)
    }
}
