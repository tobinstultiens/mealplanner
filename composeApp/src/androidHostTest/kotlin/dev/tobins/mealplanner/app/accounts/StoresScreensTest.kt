package dev.tobins.mealplanner.app.accounts

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.tobins.mealplanner.api.ShopsSetting
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.AppLanguage
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.MemorySettingsStorage
import dev.tobins.mealplanner.app.ServerSettings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ThemeMode
import dev.tobins.mealplanner.app.ui.appClock
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.IOException
import java.util.TimeZone
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * What an extra store must save, in Settings (issue 786); and the stores there when the server keeps a choice but its answer comes after the app's 30 seconds (issue 437):
 * the chips show what the server has and say so, with no line that it could not be saved.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class StoresScreensTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val backend = FakeBackend()
    private val api = ApiClient(backend.settings)
    private val storage = MemorySettingsStorage()

    /** The account's stores on the server, which keeps every choice and answers it too late. */
    private var stores = listOf(Store.AH)
    /** What an extra store must save there; null for a server from before that. */
    private var least: Double? = 5.0

    /** What a choice of that amount fails with, unlike one of stores nothing being kept then; null when it is saved and answered. */
    private var amountFails: Exception? = null
    private val shops = AccountShops(storage, { ShopsSetting(stores, least) }, { sent ->
        if (sent.leastSaving != null) amountFails?.let { throw it }
        stores = sent.stores.orEmpty()
        least = sent.leastSaving ?: least
        if (sent.leastSaving == null) throw tooLate()
        ShopsSetting(stores, least)
    })

    private fun tooLate() = HttpRequestTimeoutException("http://server/api/settings", 30_000)

    @Before
    fun fixToday() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        appClock = object : Clock {
            override fun now(): Instant = Instant.parse("${FakeBackend.TODAY}T10:30:00Z")
        }
        runBlocking { shops.sync() }
    }

    @After
    fun tearDown() {
        api.close()
        backend.close()
        appClock = Clock.System
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(text: String) = compose.waitUntil(timeoutMillis = 10_000) { shown(text) }

    private fun showSettings() = compose.setContent {
        CompositionLocalProvider(LocalStrings provides Strings.English) {
            ServerSettingsScreen(
                current = ServerSettings("https://mealplanner.example.nl"),
                account = "Anna",
                loggedIn = true,
                loginError = null,
                loggingIn = false,
                onLogin = {},
                onLogout = {},
                updater = null,
                theme = ThemeMode.SYSTEM,
                onTheme = {},
                language = AppLanguage.ENGLISH,
                onLanguage = {},
                systemColors = false,
                onSystemColors = {},
                accountShops = shops,
                onSave = {},
                onBack = {},
            )
        }
    }

    @Test
    fun aStoreChosenInSettingsWithoutAnAnswerShowsTheAccountsStores() {
        showSettings()
        compose.onNodeWithText("Lidl").performScrollTo().performClick()

        waitFor("No answer from the server. This page shows what is saved now.")
        assertTrue(!shown("Could not save the stores"))
        assertTrue(compose.onAllNodes(hasText("Lidl") and isSelected()).fetchSemanticsNodes().isNotEmpty(), "Lidl, as the server has it")
    }

    private fun selected(text: String) = compose.onAllNodes(hasText(text) and isSelected()).fetchSemanticsNodes().isNotEmpty()

    private fun shopAt(vararg chosen: Store) {
        stores = chosen.toList()
        runBlocking { shops.sync() }
    }

    @Test
    fun theAmountAnExtraStoreMustSaveIsShownAndChanged() {
        shopAt(Store.AH, Store.LIDL)
        showSettings()
        assertTrue(selected("From €5"))
        assertTrue(shown("The store that saves you most always counts."))

        compose.onNodeWithText("Every offer").performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 10_000) { least == 0.0 && selected("Every offer") }
        assertTrue(shown("Every store with the best offer for something on your list counts"))
        assertEquals(listOf(Store.AH, Store.LIDL), stores, "the stores stay as they were")
    }

    @Test
    fun anAmountThatIsNoneOfTheChoicesIsShownUntilAnotherIsChosen() {
        least = 7.5
        shopAt(Store.AH, Store.LIDL)
        showSettings()
        assertTrue(selected("From €7.50"))

        compose.onNodeWithText("From €2").performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 10_000) { least == 2.0 && selected("From €2") }
        assertTrue(!shown("From €7.50"))
    }

    @Test
    fun anAmountThatIsRefusedOrCannotBeSentGoesBackAndSaysSo() {
        shopAt(Store.AH, Store.LIDL)
        showSettings()

        amountFails = AppError("The amount a store must save is from €0 to €100")
        compose.onNodeWithText("From €10").performScrollTo().performClick()
        waitFor("Could not save the amount")
        assertTrue(selected("From €5"))
        compose.onNodeWithText("Details").performScrollTo().performClick()
        waitFor("The amount a store must save is from €0 to €100.")
        compose.onNodeWithText("Close").performClick()

        amountFails = IOException("offline")
        compose.onNodeWithText("From €10").performScrollTo().performClick()
        waitFor("Could not save the amount")
        assertTrue(selected("From €5"))
        compose.onNodeWithText("Details").performScrollTo().performClick()
        waitFor("The server could not be reached.")
        compose.onNodeWithText("Close").performClick()
        assertEquals(listOf(Store.AH, Store.LIDL) to 5.0, stores to least)

        amountFails = null
        compose.onNodeWithText("From €10").performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 10_000) { !shown("Could not save the amount") && selected("From €10") }
    }

    @Test
    fun oneStoreOrAServerWithoutTheAmountHasNoneToChoose() {
        showSettings()
        assertTrue(shown("Stores I shop at") && !shown("Extra store"), "one store has no extra one")

        shopAt(Store.AH, Store.LIDL)
        waitFor("Extra store worth the trip")

        least = null
        shopAt(Store.AH, Store.LIDL)
        compose.waitUntil(timeoutMillis = 10_000) { !shown("Extra store") }
        assertTrue(shown("Stores I shop at"))
    }
}
