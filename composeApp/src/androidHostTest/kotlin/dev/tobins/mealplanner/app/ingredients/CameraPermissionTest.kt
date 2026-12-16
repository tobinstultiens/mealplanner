package dev.tobins.mealplanner.app.ingredients

import android.content.pm.PackageManager
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals

/**
 * Android's question about the camera (issue 551): the phone may be turned while it is up, which makes the screen again, and
 * the answer must still reach the scanner that asked, not open the old scan screen.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class CameraPermissionTest {
    @get:Rule
    val compose = createComposeRule()

    private val restoration by lazy { StateRestorationTester(compose) }

    /** Android's registry, which outlives the screen: it only records the questions and lets the test answer them. */
    private class Registry : ActivityResultRegistry() {
        var asked = 0
        var code = 0

        override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
            asked++
            code = requestCode
        }

        fun answer(granted: Boolean) = dispatchResult(code, granted)
    }

    private val registry = Registry()
    private val owner = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = registry
    }
    private val answers = mutableListOf<Boolean>()
    private val results = mutableListOf<ScanResult>()
    private var scanner: BarcodeScanner? = null
    private var asksOnOpening = true

    @Before
    fun phoneWithACamera() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, true)
    }

    /** What the diary's scanner does on opening: asks for the camera and waits for the answer. */
    @Composable
    private fun AskingScreen() {
        val found = rememberBarcodeScanner()
        scanner = found
        found?.onResult = { results += it }
        LaunchedEffect(found) { if (asksOnOpening) found?.askCamera { answers += it } }
    }

    private fun show() = restoration.setContent {
        CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) { AskingScreen() }
    }

    private fun turnThePhone() {
        compose.runOnIdle { restoration.emulateSavedInstanceStateRestore() }
        compose.waitForIdle()
    }

    private fun assertOldScanScreen(open: Boolean) =
        assertEquals(open, compose.onAllNodesWithText("Hold the barcode inside the frame.").fetchSemanticsNodes().isNotEmpty())

    @Test
    fun theAnswerGoesToTheScannerThatAskedWhenNothingHappenedMeanwhile() {
        show()
        compose.waitForIdle()
        assertEquals(1, registry.asked)
        registry.answer(true)
        compose.waitForIdle()
        assertEquals(listOf(true), answers)
        assertOldScanScreen(open = false)
    }

    @Test
    fun theAnswerGoesToTheScannerThatAskedWhenThePhoneIsTurnedWhileItIsAsked() {
        show()
        compose.waitForIdle()
        turnThePhone()
        assertEquals(1, registry.asked, "the question is asked once, not again by the screen made anew")
        registry.answer(true)
        compose.waitForIdle()
        assertEquals(listOf(true), answers, "the scanner that asked is told, even though it is a new one")
        assertOldScanScreen(open = false)
    }

    @Test
    fun aRefusalAfterTheTurnIsToldToo() {
        show()
        compose.waitForIdle()
        turnThePhone()
        registry.answer(false)
        compose.waitForIdle()
        assertEquals(listOf(false), answers)
        assertOldScanScreen(open = false)
    }

    @Test
    fun theOldScanScreenIsStillOpenedByItsOwnScanButton() {
        asksOnOpening = false
        show()
        compose.waitForIdle()
        scanner!!.scan()
        compose.waitForIdle()
        assertEquals(1, registry.asked)
        registry.answer(true)
        compose.waitForIdle()
        assertEquals(emptyList(), answers)
        assertOldScanScreen(open = true)
    }
}
