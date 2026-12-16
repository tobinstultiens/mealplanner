package dev.tobins.mealplanner.app

import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import dev.tobins.mealplanner.app.accounts.LoginExchange
import dev.tobins.mealplanner.app.accounts.LoginLauncher
import dev.tobins.mealplanner.app.accounts.Session
import dev.tobins.mealplanner.app.accounts.saveSession
import dev.tobins.mealplanner.app.ui.appClock
import kotlin.test.assertEquals
import kotlinx.coroutines.MainScope
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.TimeZone
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** The whole app on a fake server: a tap on the weigh-in reminder opens Progress, from a closed app and from an open one (issue 504). */
@OptIn(ExperimentalTime::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class NotificationOpeningsTest {
    @get:Rule
    val compose = createComposeRule()

    private val backend = FakeBackend()
    private val restoration by lazy { StateRestorationTester(compose) }

    /** The process's openings: replaced by a test that lets Android kill the process. */
    private var openings = Openings()

    /** What a tap on the weigh-in reminder opens. */
    private val progress = Route.TabRoute(Tab.PROGRESS)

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
        backend.close()
        appClock = Clock.System
    }

    private fun startApp(address: String = "") {
        val storage = MemorySettingsStorage().apply { saveSession(Session("anna-token", expiresAt = Long.MAX_VALUE)) }
        val launcher = object : LoginLauncher {
            override fun redirectUri(serverUrl: String) = "$serverUrl/app/login"
            override fun open(url: String) = Unit
        }
        val logins = LoginExchange(storage, MainScope())
        val routes = object : RouteStore {
            override fun read(): String = address
            override fun write(hash: String) = Unit
        }
        restoration.setContent { App(backend.settings, storage, launcher, logins, routes = routes, openings = openings) }
    }

    private fun waitFor(text: String) =
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    private fun assertProgressIsOpen() {
        waitFor("Today's weight")
        compose.onNode(isSelected() and hasAnyDescendant(hasText("Progress")), useUnmergedTree = true).assertExists()
    }

    @Test
    fun aTapFromAClosedAppOpensProgress() {
        openings.open(progress)
        startApp()
        assertProgressIsOpen()
    }

    @Test
    fun aTapFromAnOpenAppOpensProgress() {
        startApp()
        waitFor("kcal left")
        openings.open(progress)
        assertProgressIsOpen()
    }

    @Test
    fun aTapAfterTheProcessWasKilledOpensProgressOverTheRestoredScreens() {
        startApp()
        waitFor("kcal left")

        // Android killed the process with the task in Recents; a notification tapped then starts a new process,
        // whose openings hold the tap, and re-creates the screen with the saved state of the diary.
        openings = Openings().apply { open(progress) }
        restoration.emulateSavedInstanceStateRestore()
        assertProgressIsOpen()
    }

    /** The profile form, opened after the app started (as a tap on its button does), not by the address it started on. */
    private fun openProfileFromProgress() {
        startApp(address = "#/progress")
        assertProgressIsOpen()
        openings.open(Route.Profile)
        waitFor("Fibre per day (g)")
    }

    private fun isShown(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun aTapKeepsAProfileWithTypingInFrontWithIt() {
        openProfileFromProgress()
        compose.onNodeWithText("Fibre per day (g)").performScrollTo().performTextReplacement("45")
        compose.waitForIdle()

        openings.open(progress)
        compose.waitForIdle()

        compose.onNodeWithText("45").assertExists()
        assertEquals(false, isShown("Today's weight"), "Progress is not opened over the form")
    }

    @Test
    fun aTapKeepsARecipeBeingWrittenInFrontWithItsTyping() {
        startApp(address = "#/recipes")
        waitFor("kcal")
        openings.open(Route.RecipeEditor(null))
        waitFor("None yet")
        compose.onNodeWithText("Name").performTextInput("Plain toast")
        compose.waitForIdle()

        openings.open(progress)
        compose.waitForIdle()

        compose.onNodeWithText("Plain toast").assertExists()
        assertEquals(false, isShown("Today's weight"), "Progress is not opened over the editor")
    }

    @Test
    fun aTapOpensProgressOverAProfileWithNothingUnsaved() {
        openProfileFromProgress()

        openings.open(progress)

        assertProgressIsOpen()
        assertEquals(false, isShown("Fibre per day (g)"))
    }
}
