package dev.tobins.mealplanner.app.accounts

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.tobins.mealplanner.api.ShoppingAdvice
import dev.tobins.mealplanner.api.ShopsSetting
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.AppLanguage
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.MemorySettingsStorage
import dev.tobins.mealplanner.app.ServerSettings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ThemeMode
import dev.tobins.mealplanner.app.ShoppingView
import dev.tobins.mealplanner.app.saveShoppingView
import dev.tobins.mealplanner.app.shopping.ShoppingCache
import dev.tobins.mealplanner.app.shopping.ShoppingScreen
import dev.tobins.mealplanner.app.shopping.ShoppingSession
import dev.tobins.mealplanner.app.shopping.shoppingServer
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
import java.util.TimeZone
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * The stores and the shopping advice, in Settings and on the shopping list, when the server keeps a choice but its answer
 * comes after the app's 30 seconds (issue 437): the chips and switches show what the server has and say so, with no line
 * that it could not be saved.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class StoresAndAdviceScreensTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val backend = FakeBackend()
    private val api = ApiClient(backend.settings)
    private val storage = MemorySettingsStorage()

    /** The account's stores and advice on the server, which keeps every choice and answers it too late. */
    private var stores = listOf(Store.AH)
    private var advice = ShoppingAdvice(stockUp = false)
    private val shops = AccountShops(storage, { ShopsSetting(stores) }, { sent -> stores = sent.stores.orEmpty(); throw tooLate() })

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
                productPictures = true,
                onProductPictures = {},
                accountShops = shops,
                loadShoppingAdvice = { advice },
                saveShoppingAdvice = { advice = it; throw tooLate() },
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

    @Test
    fun anAdviceSwitchFlippedWithoutAnAnswerShowsTheAccountsAdvice() {
        showSettings()
        compose.onNodeWithText("Stock-up advice", substring = true).performScrollTo().performClick()

        waitFor("No answer from the server. This page shows what is saved now.")
        assertTrue(!shown("Could not save the shopping advice"))
        assertTrue(
            compose.onAllNodes(hasText("Stock-up advice", substring = true) and isToggleable() and isOn()).fetchSemanticsNodes().isNotEmpty(),
            "on, as the server has it",
        )
    }

    @Test
    fun aStoreChosenOnTheShoppingListWithoutAnAnswerShowsTheAccountsStores() {
        storage.saveShoppingView(ShoppingView.STORE)
        compose.setContent {
            val scope = rememberCoroutineScope()
            val session = remember { ShoppingSession(scope, api.shoppingServer(), ShoppingCache(storage)) }
            CompositionLocalProvider(LocalStrings provides Strings.English) { ShoppingScreen(session, storage, shops, {}, {}) }
        }
        waitFor("Lidl")
        compose.onNodeWithText("Lidl").performScrollTo().performClick()

        waitFor("No answer from the server. This page shows what is saved now.")
        assertTrue(!shown("Could not save the stores"))
        assertTrue(compose.onAllNodes(hasText("Lidl") and isSelected()).fetchSemanticsNodes().isNotEmpty(), "Lidl, as the server has it")
    }
}
