package dev.tobins.mealplanner.app.shopping

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.MemorySettingsStorage
import dev.tobins.mealplanner.app.Strings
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
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

/** The Shopping tab as the account uses it: a tick, a suggestion put on the list and an own item, each reaching the server. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ShoppingScreensTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val backend = FakeBackend()
    private val api = ApiClient(backend.settings)
    private lateinit var session: ShoppingSession
    private val compared = mutableListOf<RowComparison>()

    @Before
    fun fixToday() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        appClock = object : Clock {
            override fun now(): Instant = Instant.parse("${FakeBackend.TODAY}T10:30:00Z")
        }
        compose.setContent {
            val scope = rememberCoroutineScope()
            val session = remember { ShoppingSession(scope, api.shoppingServer(), ShoppingCache(MemorySettingsStorage())) }
            this.session = session
            CompositionLocalProvider(LocalStrings provides Strings.English) { ShoppingScreen(session, onCompare = {}, onCompareRow = { compared += it }) }
        }
    }

    @After
    fun tearDown() {
        api.close()
        backend.close()
        appClock = Clock.System
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(text: String) = compose.waitUntil(timeoutMillis = 10_000) { shown(text) }

    private fun waitForChange(change: String) = compose.waitUntil(timeoutMillis = 10_000) { change in backend.changes }

    @Test
    fun theListShowsTheStoresWithTheirDealsAndHowManyAreTicked() {
        waitFor("1 of 5 ticked")
        waitFor("Jumbo")
        waitFor("AH")
        waitFor("Any store")
        waitFor("Skyr")
    }

    @Test
    fun aTickedRowReachesTheServerAndCountsAtOnce() {
        waitFor("1 of 5 ticked")
        compose.onNodeWithText("Feta", substring = true).performScrollTo().performClick()

        waitFor("2 of 5 ticked")
        waitForChange("""PUT /api/shopping/${FakeBackend.WEEK_START} {"key":"i2","checked":true}""")
    }

    @Test
    fun aSuggestionPutOnTheListBecomesARowAndStopsBeingSuggested() {
        waitFor("Skyr")
        compose.onNodeWithContentDescription("Add Skyr, plain, 500 g to the list").performScrollTo().performClick()

        waitForChange("PUT /api/shopping/${FakeBackend.WEEK_START}/stock-up/31")
        waitFor("1 of 6 ticked")
        waitFor("On list")
        waitFor("Skyr, plain, 500 g")
        assertTrue(compose.onAllNodes(hasContentDescription("Add Skyr, plain, 500 g to the list")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun anOwnItemIsAddedAndRemoved() {
        waitFor("Something else to buy")
        compose.onNodeWithText("coffee, dish soap").performScrollTo().performTextInput("Coffee")
        compose.onNodeWithText("Coffee").performImeAction()
        

        waitForChange("""POST /api/shopping/${FakeBackend.WEEK_START}/extras {"name":"Coffee"}""")
        waitFor("1 of 6 ticked")
        compose.onNodeWithContentDescription("Remove Coffee from the list").performScrollTo().performClick()
        waitForChange("DELETE /api/shopping/${FakeBackend.WEEK_START}/extras/1")
    }

    /**
     * Issue 683: a row of a food has "Compare", which opens the comparison with its food and the word the night asks for it;
     * a product taken for it shows on the row in place of the food, and a long press on the row clears it again.
     */
    @Test
    fun compareOnARowOpensItsFoodAndAProductTakenShowsOnTheRowUntilItIsCleared() {
        waitFor("Spinach")
        compose.onNodeWithContentDescription("Compare Spinach at the stores").performScrollTo().performClick()
        assertEquals(listOf(RowComparison(8, "spinazie")), compared)

        session.chooseProduct(8, Store.AH, "441215")
        waitForChange("""PUT /api/shopping/${FakeBackend.WEEK_START}/product/8 {"store":"AH","id":"441215"}""")
        waitFor("AH Protein wraps")
        waitFor("AH\u00A0· 2\u00A0×\u00A06\u00A0stuks\u00A0· €4.98")
        assertTrue(compose.onAllNodesWithText("Spinach, 450 g").fetchSemanticsNodes().isEmpty(), "the product in place of the food")

        compose.onNodeWithText("AH Protein wraps").performScrollTo().performTouchInput { longClick() }
        waitFor("Clear the product")
        compose.onNodeWithText("Clear the product").performClick()
        waitForChange("DELETE /api/shopping/${FakeBackend.WEEK_START}/product/8")
        waitFor("Spinach, 450 g")
    }
}
