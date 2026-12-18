package dev.tobins.mealplanner.app.ingredients

import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.bottomCenter
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.OverlayHost
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The camera of the scanners (issue 523, shared by the diary, the recipe editor and the scan in the shop) covers the app and
 * takes its taps from its first frame: right after Android's question about the camera is up and answered, nothing of the
 * screen behind it may be pressed, and "Type the number instead" does not wait for the camera's picture.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ScanCameraScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    /**
     * A phone whose camera asks Android: [answers] is what it says (null: Android's question stays up), and each [asked] and
     * [pictures] made counts the frame it came in, so that a test sees what came before the first frame was drawn.
     */
    private class Phone(private val clock: () -> Long, private val answers: Boolean?) : BarcodeScanner {
        var asked: Long? = null
        var pictures: Long? = null
        override var onResult: ((ScanResult) -> Unit)? = null
        override val cameraAllowed = answers == true
        override fun scan() = Unit
        override fun openSettings() = Unit
        override fun askCamera(onAnswer: (Boolean) -> Unit) {
            asked = clock()
            answers?.let(onAnswer)
        }

        @Composable
        override fun Picture(modifier: Modifier, reading: Boolean, torch: Boolean, onRead: (String) -> Unit, onTorch: (Boolean) -> Unit, onUnavailable: () -> Unit) {
            if (pictures == null) pictures = clock()
        }
    }

    private fun showCamera(phone: BarcodeScanner, onTab: () -> Unit = {}) = compose.setContent {
        CompositionLocalProvider(LocalStrings provides Strings.English) {
            OverlayHost {
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(80.dp).clickable(onClick = onTab)) { Text("Shopping") }
                    ScanCameraScreen(
                        remember { ShopScanCamera() }, phone,
                        title = "Scan", snackbar = remember { SnackbarHostState() },
                        onClose = {}, onBack = {}, onRead = {}, onTyped = {},
                    )
                }
            }
        }
    }

    /** The frames drawn so far, counted from the clock the test holds still. */
    private fun frames() = compose.mainClock.currentTime / FRAME_MILLIS

    @Test
    fun theCameraScreenShowsTypeTheNumberInItsFirstFrameAndTakesTheTapsOfTheScreenBehindIt() {
        var tabTaps = 0
        // Only the frames the test asks for are drawn: what is there after the first is what a person sees while Android's question is up.
        compose.mainClock.autoAdvance = false
        showCamera(Phone(::frames, answers = null)) { tabTaps++ }

        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText("Type the number instead").assertIsDisplayed()
        compose.onRoot().performTouchInput { click(bottomCenter.copy(y = bottomCenter.y - 20f)) }
        assertEquals(0, tabTaps, "the tap stays on the camera")
    }

    @Test
    fun androidsQuestionAboutTheCameraIsAskedOnlyAfterTheScreenWasDrawn() {
        val phone = Phone(::frames, answers = true)
        compose.mainClock.autoAdvance = false
        showCamera(phone)

        assertEquals(null, phone.asked, "not before the first frame is drawn: the question takes the window away at once")
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        assertNotNull(phone.asked)
    }

    @Test
    fun theCamerasPictureIsMadeAFrameAfterTheCameraWasAllowedSoTheControlsDoNotWaitForIt() {
        val phone = Phone(::frames, answers = true)
        compose.mainClock.autoAdvance = false
        showCamera(phone)

        repeat(8) { compose.mainClock.advanceTimeByFrame() }
        val asked = assertNotNull(phone.asked)
        val picture = assertNotNull(phone.pictures)
        // The answer is drawn in the next frame (the camera is live: the torch and the line change); the picture follows that one.
        assertTrue(picture - asked >= 2, "the picture is made in the frame after the one that drew the allowed camera")
        compose.onNodeWithText("Type the number instead").assertIsDisplayed()
    }

    private companion object {
        const val FRAME_MILLIS = 16L
    }
}
