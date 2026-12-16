package dev.tobins.mealplanner.app.tracking

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ingredients.BarcodeScanner
import dev.tobins.mealplanner.app.ingredients.ScanResult
import dev.tobins.mealplanner.app.ui.OverlayHost
import dev.tobins.mealplanner.app.ui.appClock
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.TimeZone
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * A scan logged from the icon's shortcut (issue 526) reaches the diary the way the diary's own scanner hands it over: the
 * screen is [ShortcutScreen], then [DiaryScreen] with what it logged, as `App` wires them; the bar shows and "Undo" takes
 * out exactly those entries.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ShortcutScanTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val backend = FakeBackend(writing = true, diary = true)
    private val api = ApiClient(backend.settings)

    @Before
    fun fixToday() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        appClock = object : Clock {
            override fun now(): Instant = Instant.parse("${FakeBackend.TODAY}T10:30:00Z")
        }
    }

    @After
    fun tearDown() {
        api.close()
        backend.close()
        appClock = Clock.System
    }

    private fun waitFor(text: String) =
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    private fun waitUntil(condition: () -> Boolean) = compose.waitUntil(timeoutMillis = 10_000, condition)

    private fun waitGone(text: String) =
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }

    /** A camera that reads the barcode of the diary's protein bar once, which the account has. */
    private val camera = object : BarcodeScanner {
        override var onResult: ((ScanResult) -> Unit)? = null
        override val cameraAllowed = true
        private var seen = false

        override fun scan() = Unit

        override fun openSettings() = Unit

        @Composable
        override fun Picture(modifier: Modifier, reading: Boolean, torch: Boolean, onRead: (String) -> Unit, onTorch: (Boolean) -> Unit, onUnavailable: () -> Unit) {
            LaunchedEffect(reading) {
                if (reading && !seen) {
                    seen = true
                    onRead(FakeBackend.SCANNED_BAR)
                }
            }
        }
    }

    @Test
    fun aScanLoggedFromTheShortcutShowsTheDiaryWithTheBarAndUndoTakesItOut() {
        compose.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.English) {
                OverlayHost {
                    var open by remember { mutableStateOf(true) }
                    var logged by remember { mutableStateOf<ScannerState.Logged?>(null) }
                    if (open) {
                        ShortcutScreen(api, Shortcut.SCAN, onClose = { open = false; logged = it }, camera)
                    } else {
                        DiaryScreen(api, {}, {}, camera, logged, { logged = null })
                    }
                }
            }
        }
        waitFor("Add, scan next")
        compose.onNodeWithText("Log at", substring = true).performClick()

        // The bar's five seconds run on the test's clock, which waiting for the server moves on: once the bar shows, the clock
        // stands still while "Undo" is pressed, so that a slow machine cannot take the bar away first.
        waitFor("Undo")
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Undo").performSemanticsAction(SemanticsActions.OnClick)
        compose.mainClock.autoAdvance = true
        // The fake server notes a request as it answers it, which may be after the screen has the answer: wait for the requests.
        waitUntil { backend.changes.any { it.startsWith("POST /api/diary/usual") } }
        waitGone("Logged ")
        waitUntil { backend.changes.any { it.startsWith("DELETE /api/diary/entries/") } }
        assertEquals(1, backend.changes.count { it.startsWith("DELETE /api/diary/entries/") })
    }
}
