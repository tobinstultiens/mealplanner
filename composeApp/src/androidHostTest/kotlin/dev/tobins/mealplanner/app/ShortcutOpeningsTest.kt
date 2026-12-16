package dev.tobins.mealplanner.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.robolectric.Shadows.shadowOf
import android.content.pm.PackageManager
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performScrollTo
import dev.tobins.mealplanner.app.accounts.LoginExchange
import dev.tobins.mealplanner.app.accounts.LoginLauncher
import dev.tobins.mealplanner.app.accounts.Session
import dev.tobins.mealplanner.app.accounts.Login
import dev.tobins.mealplanner.app.accounts.saveSession
import dev.tobins.mealplanner.app.tracking.Shortcut
import dev.tobins.mealplanner.app.ui.appClock
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.http.headersOf
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.util.TimeZone
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * The whole app on a fake server: each shortcut on the app's icon opens its screen for today, from a closed app and from an open
 * one, after the login when there is none, and leaving it shows the diary (issue 526). With no camera here the scanner is on its
 * own "camera could not be opened" line, as on a phone without one.
 */
@OptIn(ExperimentalTime::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ShortcutOpeningsTest {
    @get:Rule
    val compose = createComposeRule()

    private val backend = FakeBackend(writing = true, diary = true, logFood = true)
    private val restoration by lazy { StateRestorationTester(compose) }
    private val openings = Openings()

    /** The screen's lifecycle, which the test moves to send the app behind and bring it back (what the login page's Custom Tab does). */
    private val lifecycle = object : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        override val lifecycle: Lifecycle get() = registry
    }
    private val storage = MemorySettingsStorage()
    private val scope = MainScope()
    private val loginPages: MutableList<String> = CopyOnWriteArrayList()
    private val launcher = object : LoginLauncher {
        override fun redirectUri(serverUrl: String) = "$serverUrl/app/login"
        override fun open(url: String) {
            loginPages += url
        }
    }
    private val provider = HttpClient(
        MockEngine { request ->
            val json = headersOf(HttpHeaders.ContentType, "application/json")
            when (request.url.encodedPath) {
                "/api/auth/config" -> respond(
                    """{"issuer":"https://auth.example.org","clientId":"mealplanner","authorizationEndpoint":"https://auth.example.org/api/oidc/authorization","tokenEndpoint":"https://auth.example.org/api/oidc/token","scopes":["openid","offline_access"]}""",
                    headers = json,
                )
                "/api/oidc/token" -> respond("""{"access_token":"anna-token","refresh_token":"anna-refresh","expires_in":3600}""", headers = json)
                else -> respond("", io.ktor.http.HttpStatusCode.NotFound)
            }
        },
    )
    private val logins = LoginExchange(storage, scope, Login(storage, provider, object : Clock {
        override fun now() = Instant.parse("${FakeBackend.TODAY}T10:30:00Z")
    }))

    @Before
    fun fixTimeAndLanguage() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        appClock = object : Clock {
            override fun now(): Instant = Instant.parse("${FakeBackend.TODAY}T10:30:00Z")
        }
        RuntimeEnvironment.setQualifiers("en-rGB-w411dp-h900dp")
    }

    @After
    fun tearDown() {
        scope.cancel()
        backend.close()
        appClock = Clock.System
    }

    private fun startApp(loggedIn: Boolean = true, address: String = "") {
        if (loggedIn) storage.saveSession(Session("anna-token", expiresAt = Long.MAX_VALUE))
        restoration.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycle) { App(backend.settings, storage, launcher, logins, routes = AddressBar(address), openings = openings) }
        }
    }

    /** The page's address, which the app starts on (a link or a reload): how a test starts the app on a screen. */
    private class AddressBar(var address: String) : RouteStore {
        override fun read(): String = address

        override fun write(hash: String) {
            address = hash
        }
    }

    private fun assertGone(text: String) = assertEquals(false, isShown(text), "$text should not show")

    /** The app goes behind, as for the login page, and comes back to the front. */
    private fun leaveAndReturn(between: () -> Unit = {}) {
        compose.runOnUiThread { lifecycle.registry.currentState = Lifecycle.State.CREATED }
        compose.waitForIdle()
        between()
        compose.runOnUiThread { lifecycle.registry.currentState = Lifecycle.State.RESUMED }
        compose.waitForIdle()
    }

    private fun waitUntil(condition: () -> Boolean) = compose.waitUntil(timeoutMillis = 10_000) {
        ShadowLooper.idleMainLooper()
        condition()
    }

    private fun waitFor(text: String) = waitUntil { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    private fun isShown(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    /** The scanner, which says on which day and when it logs. */
    private fun waitForScanner() = waitFor("Logs on")

    /** Log food, whose search field is not on any other screen. */
    private fun waitForLogFood() = waitFor("Search foods, products and recipes")

    /** The diary again: its summary is there and neither screen is. */
    private fun assertDiaryIsShown() {
        waitFor("kcal left")
        assertEquals(false, isShown("Logs on"))
        assertEquals(false, isShown("Search foods, products and recipes"))
    }

    /** The login finished as the login page's answer: what [LoginFlowTest] does too. */
    private fun logIn() {
        waitUntil { loginPages.size == 1 }
        val state = Url(loginPages.single()).parameters["state"]!!
        logins.deliver("${backend.settings.url}/app/login?code=the-code&state=$state")
    }

    @Test
    fun theScanShortcutOpensTheScannerFromAClosedAppAndLeavingItShowsTheDiary() {
        openings.open(Shortcut.SCAN)
        startApp()

        waitForScanner()
        compose.onNodeWithContentDescription("Close the scanner").performClick()
        assertDiaryIsShown()
    }

    @Test
    fun theLogFoodShortcutOpensLogFoodFromAClosedAppAndLeavingItShowsTheDiary() {
        openings.open(Shortcut.LOG_FOOD)
        startApp()

        waitForLogFood()
        compose.onNodeWithContentDescription("Close").performClick()
        assertDiaryIsShown()
    }

    @Test
    fun eachShortcutOpensItsScreenInAnOpenApp() {
        startApp()
        waitFor("kcal left")

        openings.open(Shortcut.LOG_FOOD)
        waitForLogFood()
        openings.open(Shortcut.SCAN)
        waitForScanner()
        assertEquals(false, isShown("Search foods, products and recipes"))
    }

    @Test
    fun aShortcutPressedTwiceOpensOneScreen() {
        startApp()
        waitFor("kcal left")

        openings.open(Shortcut.SCAN)
        waitForScanner()
        openings.open(Shortcut.SCAN)
        compose.waitForIdle()
        assertEquals(1, compose.onAllNodesWithContentDescription("Close the scanner").fetchSemanticsNodes().size)

        compose.onNodeWithContentDescription("Close the scanner").performClick()
        assertDiaryIsShown()
    }

    @Test
    fun withoutALoginTheLoginComesFirstAndThenTheScreenAskedFor() {
        openings.open(Shortcut.SCAN)
        startApp(loggedIn = false)

        waitFor("Logs in at")
        assertEquals(false, isShown("Logs on"))
        logIn()

        waitForScanner()
        compose.onNodeWithContentDescription("Close the scanner").performClick()
        assertDiaryIsShown()
    }

    @Test
    fun withoutALoginLogFoodOpensAfterIt() {
        openings.open(Shortcut.LOG_FOOD)
        startApp(loggedIn = false)

        waitFor("Logs in at")
        assertEquals(false, isShown("Search foods, products and recipes"))
        logIn()

        waitForLogFood()
    }

    @Test
    fun aLoginGivenUpOpensNothingWhenItIsDoneLater() {
        openings.open(Shortcut.SCAN)
        startApp(loggedIn = false)
        waitFor("Logs in at")

        // The screen is made again without the shortcut being pressed again: what waited was forgotten with the screen.
        restoration.emulateSavedInstanceStateRestore()
        waitFor("Logs in at")
        logIn()

        assertDiaryIsShown()
    }

    @Test
    fun aLoginGivenUpAndTheAppBroughtBackOpensNothingWhenItIsDoneLater() {
        openings.open(Shortcut.SCAN)
        startApp(loggedIn = false)
        waitFor("Logs in at")
        waitUntil { loginPages.size == 1 }

        // The login page was closed without logging in: the app is back in front, with no answer on its way.
        leaveAndReturn()
        compose.waitForIdle()
        logIn()

        assertDiaryIsShown()
    }

    @Test
    fun theAppComingBackFromTheLoginPageWithItsAnswerStillOpensTheScreenAskedFor() {
        openings.open(Shortcut.SCAN)
        startApp(loggedIn = false)
        waitFor("Logs in at")

        // The page's answer reaches the screen before it is in front again, as onNewIntent comes before onStart.
        leaveAndReturn(between = ::logIn)

        waitForScanner()
    }

    // --- Leaving a shortcut's screen shows the diary, whatever was open before: only typing not saved stays (issue 526)

    private fun leaveScanner() = compose.onNodeWithContentDescription("Close the scanner").performClick()

    @Test
    fun leavingAShortcutOverAnUnchangedProfileShowsTheDiary() {
        startApp(address = "#/profile")
        waitFor("Fibre per day (g)")

        openings.open(Shortcut.SCAN)
        waitForScanner()
        leaveScanner()

        assertDiaryIsShown()
        assertGone("Fibre per day (g)")
    }

    @Test
    fun leavingAShortcutOverThePasteScreenShowsTheDiary() {
        startApp(address = "#/recipes/paste")
        waitFor("Paste the text of a recipe")

        openings.open(Shortcut.LOG_FOOD)
        waitForLogFood()
        compose.onNodeWithContentDescription("Close").performClick()

        assertDiaryIsShown()
        assertGone("Paste the text of a recipe")
    }

    @Test
    fun leavingAShortcutOverTheRequestToAChatAssistantShowsTheDiary() {
        startApp(address = "#/recipes/ask")
        waitFor("What I feel like eating:")

        openings.open(Shortcut.SCAN)
        waitForScanner()
        leaveScanner()

        assertDiaryIsShown()
        assertGone("What I feel like eating:")
    }

    @Test
    fun leavingAShortcutOverARecipeShowsTheDiary() {
        startApp(address = "#/recipes/3")
        waitFor("Tuna pasta salad")
        assertGone("Shopping")
        openings.open(Shortcut.SCAN)
        waitForScanner()
        leaveScanner()
        assertDiaryIsShown()
    }

    @Test
    fun leavingAShortcutOverAnotherTabShowsTheDiary() {
        startApp(address = "#/shopping")
        waitUntil { isShown("Shopping") && !isShown("kcal left") }
        openings.open(Shortcut.SCAN)
        waitForScanner()
        leaveScanner()
        assertDiaryIsShown()
    }

    @Test
    fun aProfileWithChangesNotSavedShowsAgainWithThemAfterAShortcut() {
        startApp(address = "#/profile")
        waitFor("Fibre per day (g)")
        compose.onNodeWithText("Fibre per day (g)").performScrollTo().performTextReplacement("45")

        openings.open(Shortcut.SCAN)
        waitForScanner()
        leaveScanner()

        waitFor("Fibre per day (g)")
        compose.onNodeWithText("45").assertExists()
        assertGone("kcal left")
    }

    @Test
    fun aRecipeBeingWrittenShowsAgainWithItsTypingAfterAShortcut() {
        startApp(address = "#/recipes/new")
        waitFor("None yet")
        compose.onNodeWithText("Name").performTextInput("Plain toast")

        openings.open(Shortcut.LOG_FOOD)
        waitForLogFood()
        compose.onNodeWithContentDescription("Close").performClick()

        waitFor("None yet")
        compose.onNodeWithText("Plain toast").assertExists()
        // A second press while the shortcut is open changes nothing under it.
        openings.open(Shortcut.SCAN)
        waitForScanner()
        openings.open(Shortcut.LOG_FOOD)
        waitForLogFood()
        compose.onNodeWithContentDescription("Close").performClick()
        waitFor("None yet")
        compose.onNodeWithText("Plain toast").assertExists()
    }

    @Test
    fun theDiarysOwnLogFoodIsClosedByTheShortcutAndNotBackAfterIt() {
        startApp()
        waitFor("kcal left")
        compose.onNodeWithText("Log food").performClick()
        waitForLogFood()

        openings.open(Shortcut.LOG_FOOD)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Close").performClick()

        assertDiaryIsShown()
    }

    @Test
    fun theDiarysOwnScannerIsClosedByTheShortcutAndNotBackAfterIt() {
        shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, true)
        startApp()
        waitFor("kcal left")
        compose.onNodeWithContentDescription("Scan a barcode").performClick()
        waitForScanner()

        openings.open(Shortcut.SCAN)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Close the scanner").performClick()

        assertDiaryIsShown()
    }
}
