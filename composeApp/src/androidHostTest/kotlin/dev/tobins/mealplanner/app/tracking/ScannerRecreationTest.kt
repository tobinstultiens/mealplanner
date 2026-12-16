package dev.tobins.mealplanner.app.tracking

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ingredients.BarcodeScanner
import dev.tobins.mealplanner.app.ingredients.ScanResult
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals

/**
 * The scanner opened over the diary when the phone is turned (issue 551): what the camera's permission came to is kept, so
 * that a refusal is not asked again by every turn, and a camera allowed in the settings meanwhile is used.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ScannerRecreationTest {
    @get:Rule
    val compose = createComposeRule()

    private val restoration by lazy { StateRestorationTester(compose) }
    private val backend = FakeBackend(writing = true, diary = true)
    private val api = ApiClient(backend.settings)

    @After
    fun tearDown() {
        api.close()
        backend.close()
    }

    /** A scanner that answers the camera's question with [allows], and counts how often it was asked. */
    private class Scanner(allows: Boolean) : BarcodeScanner {
        var asked = 0
        var allowed by mutableStateOf(allows)
        override var onResult: ((ScanResult) -> Unit)? = null
        override val cameraAllowed get() = allowed

        override fun scan() = Unit

        override fun openSettings() = Unit

        override fun askCamera(onAnswer: (Boolean) -> Unit) {
            asked++
            onAnswer(allowed)
        }

        @Composable
        override fun Picture(modifier: Modifier, reading: Boolean, torch: Boolean, onRead: (String) -> Unit, onTorch: (Boolean) -> Unit, onUnavailable: () -> Unit) = Unit
    }

    private fun show(scanner: Scanner) = restoration.setContent {
        CompositionLocalProvider(LocalStrings provides Strings.English) {
            OpenScanner(api, { ScannerState.start("2026-12-09", "16:00") }, scanner, onClose = {}, onNew = { _, _ -> })
        }
    }

    private fun turnThePhone() {
        compose.runOnIdle { restoration.emulateSavedInstanceStateRestore() }
        compose.waitForIdle()
    }

    private fun shows(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun aRefusedCameraIsNotAskedAgainWhenThePhoneIsTurnedAndTheRefusalShows() {
        val scanner = Scanner(allows = false)
        show(scanner)
        compose.waitForIdle()
        assertEquals(1, scanner.asked)
        assertEquals(true, shows("The camera is not allowed"))

        turnThePhone()
        turnThePhone()

        assertEquals(1, scanner.asked, "a turn is not the person opening the scanner")
        assertEquals(true, shows("The camera is not allowed"))
    }

    @Test
    fun aCameraAllowedInTheSettingsMeanwhileWorksWhenThePhoneComesBack() {
        val scanner = Scanner(allows = false)
        show(scanner)
        compose.waitForIdle()
        assertEquals(true, shows("The camera is not allowed"))

        scanner.allowed = true
        compose.waitForIdle()

        assertEquals(false, shows("The camera is not allowed"))
        assertEquals(1, scanner.asked)
    }
}
