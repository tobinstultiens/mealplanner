package dev.tobins.mealplanner.app.shopping

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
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

    /** Issue 786: the stops say what they save, and an offer of another store is named with that store under "Any store". */
    @Test
    fun aStopSaysWhatItSavesAndAnOfferElsewhereNamesItsStore() {
        waitFor("Saves €3.50")
        waitFor("Saves €2.30")
        waitFor("€6.55 saved")
        assertTrue(!shown("elsewhere"))

        backend.stops = setOf(Store.JUMBO)
        session.retry()
        waitFor("€3.50 saved")
        waitFor("At Lidl: 1+1 gratis, €1.79")
        waitFor("At AH: 25% korting, €2.24")
        waitFor("What is on offer elsewhere saves too little for an extra store.")
        assertEquals(1, compose.onAllNodesWithText("Saves", substring = true).fetchSemanticsNodes().size, "only the stop")

        // Ticked, the row keeps its offer in view, so that nothing moves, and saves nothing.
        compose.onNodeWithText("Feta", substring = true).performScrollTo().performClick()
        waitForChange("""PUT /api/shopping/${FakeBackend.WEEK_START} {"key":"i2","checked":true,"shown":{"grams":400.0,"saving":0.0,"tickedOn":"${FakeBackend.TODAY}"}}""")
        assertTrue(shown("At Lidl: 1+1 gratis, €1.79"))
        assertTrue(shown("€3.50 saved"))

        // The comparison opens for such a row as for any other.
        compose.onNodeWithContentDescription("Compare Feta at the stores").performScrollTo().performClick()
        assertEquals(listOf(RowComparison(2, "feta")), compared)
    }

    /** Issue 787: a row's price is read as what it costs, and the sums are of the rows shown, also before the server has the price of a new one. */
    @Test
    fun theRowsSayWhatTheyCostAndTheListTheSumWithoutTheRowsThatHaveNoPrice() {
        waitFor("1 of 5 ticked")
        assertTrue(!shown("Total") && !shown("without a price"), "a server from before prices")

        backend.prices = true
        backend.pinches = true
        session.retry()
        waitFor("Total about\u00A0€22.11 +\u00A01\u00A0without\u00A0a\u00A0price")
        compose.onNode(hasContentDescription("Costs €3.58") and hasText("Feta", substring = true)).assertExists("read with its row, no store as the card names it")
        compose.onNode(hasContentDescription("Costs €1.29 at\u00A0AH") and hasText("Rolled oats", substring = true)).assertExists()
        assertTrue(compose.onAllNodes(hasContentDescription("Costs about\u00A0€22.11, not counting 1\u00A0without\u00A0a\u00A0price")).fetchSemanticsNodes().isNotEmpty())

        compose.onNodeWithText("Feta", substring = true).performScrollTo().performClick()
        waitFor("2 of 5 ticked")
        assertTrue(shown("Total about\u00A0€22.11"), "a tick changes no sum")

        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Expand)).performScrollTo().performClick()
        waitForNode(adds)
        compose.onNode(adds).performScrollTo().performClick()
        waitFor("Total about\u00A0€23.30")
    }

    @Test
    fun aTickedRowReachesTheServerAndCountsAtOnce() {
        waitFor("1 of 5 ticked")
        compose.onNodeWithText("Feta", substring = true).performScrollTo().performClick()

        waitFor("2 of 5 ticked")
        waitForChange("""PUT /api/shopping/${FakeBackend.WEEK_START} {"key":"i2","checked":true,"shown":{"grams":400.0,"saving":2.3,"savingStore":"LIDL","tickedOn":"${FakeBackend.TODAY}"}}""")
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

    /** Issue 783: a row says what to pick up, with what the picks need on the line under it when the packs are not just that. */
    @Test
    fun aRowSaysWhatToPickUpAndTheNeedUnderIt() {
        waitFor("Red bell pepper, 4")
        waitFor("Chicken thigh fillet, 3\u00A0×\u00A0600\u00A0g")
        waitFor("1.4\u00A0kg needed\u00A0· Slow-cooked")
        waitFor("Rolled oats, 1\u00A0×\u00A0500\u00A0g")
        waitFor("350\u00A0g needed\u00A0· Overnight oats")
        waitFor("Feta, 2\u00A0×\u00A0200\u00A0g")
        assertTrue(!shown("400\u00A0g needed"), "two packs of 200 g are just the 400 g")
        waitFor("Spinach, 450\u00A0g")
        assertTrue(!shown("430"), "no known pack: the rounded weight alone")
    }

    /** Issue 816: a ticked row that needs more is one to buy, for the rest of it; one tap ticks that off, and another un-ticks the row. */
    @Test
    fun aTickedRowThatNeedsMoreIsToBuyAgainUntilItsRestIsTicked() {
        backend.grownNeeds = true
        session.retry()
        waitFor("1 of 7 ticked")
        waitFor("Partly bought\u00A0· 2\u00A0kg needed")
        compose.onNodeWithText("Tomato, 800\u00A0g\u00A0more", substring = true).performScrollTo().assertIsOff().performClick()

        waitFor("2 of 7 ticked")
        waitFor("Tomato, 2\u00A0kg")
        waitForChange("""PUT /api/shopping/${FakeBackend.WEEK_START}/again {"key":"i61","shown":{"grams":2000.0,"saving":0.0,"tickedOn":"${FakeBackend.TODAY}"}}""")
        compose.onNodeWithText("Tomato, 2\u00A0kg", substring = true).assertIsOn().performClick()
        waitFor("1 of 7 ticked")
        waitForChange("""PUT /api/shopping/${FakeBackend.WEEK_START} {"key":"i61","checked":false}""")
    }

    /** Issue 793: a tin and a drink say so, cloves and millilitres are what is needed of their packs. */
    @Test
    fun whatNobodyWeighsIsSaidAsItIsBought() {
        backend.buyingWords = true
        session.retry()
        waitFor("Sweetcorn (canned), 1\u00A0can")
        waitFor("Red wine, 150\u00A0ml")
        waitFor("Garlic, 1\u00A0×\u00A0100\u00A0g")
        waitFor("5\u00A0cloves needed")
        waitFor("80\u00A0ml needed")
    }

    private val adds = hasContentDescription("Add Sugar to the list")

    /** Issue 782: the pinches are named and not counted; "Add" makes one a row, which says how to undo it. */
    @Test
    fun aFoodProbablyAtHomeIsNamedAddedAndTakenBack() {
        backend.pinches = true
        session.retry()
        waitFor("Black pepper\u00A0· Soy sauce, less salt\u00A0· Garam masala\u00A0· Sugar")
        waitFor("4 foods")
        waitFor("1 of 5 ticked")
        waitFor("€6.55 saved")
        assertTrue(compose.onAllNodes(adds).fetchSemanticsNodes().isEmpty(), "closed at first")

        val card = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Expand))
        card.performScrollTo().performClick()
        waitFor("Check that you have these")
        compose.onNode(adds).performScrollTo().performClick()
        waitForChange("PUT /api/shopping/${FakeBackend.WEEK_START}/to-buy/43")
        waitFor("1 of 6 ticked")
        waitFor("3 foods")
        assertTrue(compose.onAllNodes(adds).fetchSemanticsNodes().isEmpty())
        waitFor("Sugar, 1\u00A0×\u00A01\u00A0kg")
        waitFor("2\u00A0g needed")

        val undo = "I have Sugar at home, take it off the list"
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(hasContentDescription(undo) and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription(undo).performScrollTo().performClick()
        waitForChange("DELETE /api/shopping/${FakeBackend.WEEK_START}/to-buy/43")
        waitFor("1 of 5 ticked")
        waitFor("4 foods")
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Collapse)).performScrollTo().performClick()
        waitFor("Black pepper\u00A0· Soy sauce, less salt\u00A0· Garam masala\u00A0· Sugar")
    }

    /** Issue 782: picks of which everything is probably at home are not "no dinners picked". */
    @Test
    fun picksWithOnlyPinchesSayThatAllIsProbablyAtHome() {
        backend.pinches = true
        backend.onlyPinches = true
        session.retry()
        waitFor("Nothing to buy: what your picks need is probably at home.")
        waitFor("What your 2 dinner picks need")
        waitFor("0 of 0 ticked")
        assertTrue(!shown("Any store"))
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
        assertTrue(compose.onAllNodesWithText("Spinach, 450\u00A0g").fetchSemanticsNodes().isEmpty(), "the product in place of the food")

        compose.onNodeWithText("AH Protein wraps").performScrollTo().performTouchInput { longClick() }
        waitFor("Clear the product")
        compose.onNodeWithText("Clear the product").performClick()
        waitForChange("DELETE /api/shopping/${FakeBackend.WEEK_START}/product/8")
        waitFor("Spinach, 450\u00A0g")
    }

    private fun waitForNode(matcher: SemanticsMatcher) =
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private val always = "/api/shopping/${FakeBackend.WEEK_START}/always"

    /** Issue 784: a long press on a row sets its food for every week; under "Probably at home" its name does, and it says what is set. */
    @Test
    fun aFoodIsSetForEveryWeekFromItsRowAndFromProbablyAtHome() {
        waitFor("Spinach")
        compose.onNodeWithText("Spinach", substring = true).performScrollTo().performTouchInput { longClick() }
        waitFor("What you choose counts for every week.")
        compose.onNodeWithText("Let the app judge").assertIsSelected()
        compose.onNodeWithText("Always at home").performClick()
        waitForChange("""PUT $always/8 {"always":"AT_HOME"}""")
        waitFor("Spinach: always at home")
        waitFor("1 of 4 ticked")
        assertTrue(!shown("What you choose counts"), "choosing closes the sheet")

        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Expand)).performScrollTo().performClick()
        waitForNode(hasText("Spinach", substring = true) and hasText("Always at home") and hasClickAction())
        compose.onNode(hasText("Spinach", substring = true) and hasText("Always at home")).performScrollTo().performClick()
        waitFor("What you choose counts for every week.")
        compose.onNode(hasText("Always at home") and isSelectable()).assertIsSelected()
        compose.onNodeWithText("Let the app judge").performClick()
        waitForChange("DELETE $always/8")
        waitFor("Spinach: the app judges again")
        waitFor("1 of 5 ticked")
    }

    /** Issue 795: a row of a line linked to no food asks which one it is; choosing says what it changes, and can be undone. */
    @Test
    fun aRowLinkedToNoFoodIsJoinedWithTheFoodChosenForItAndUndone() {
        backend.unlinkedLine = true
        session.retry()
        waitFor("Which food is this?")
        compose.onNodeWithText("Which food is this?").performScrollTo().performClick()
        waitFor("Which food is “Light mayo”?")
        compose.onNode(hasContentDescription("Search your foods") and hasSetTextAction()).performTextInput("gochujang")
        waitFor("None of your foods is called that.")
        compose.onNode(hasContentDescription("Search your foods") and hasSetTextAction()).performTextReplacement("spin")
        waitForNode(hasText("Spinach") and hasClickAction())
        compose.onNode(hasText("Spinach") and hasClickAction()).performClick()
        waitFor("Every recipe with “Light mayo” then counts Spinach too, so its calories, macros and cost change.")
        assertTrue(backend.changes.none { "mappings" in it }, "nothing is linked before it is confirmed")
        compose.onNodeWithText("Choose this food").performScrollTo().performClick()

        waitForChange("""PUT /api/mappings {"text":"light mayo","ingredientId":8,"nevoCode":null,"name":null,"gramsPerPiece":null,"gramsPerMl":null}""")
        waitFor("Counts as Spinach")
        waitFor("1 of 5 ticked")
        assertTrue(!shown("Which food is this?"))
        compose.onNodeWithText("Undo").performClick()
        waitForChange("DELETE /api/mappings light mayo")
        waitFor("Which food is this?")
        waitFor("1 of 6 ticked")
    }

    @Test
    fun undoRightAfterChoosingSetsBackWhatWas() {
        waitFor("Spinach")
        compose.onNodeWithText("Spinach", substring = true).performScrollTo().performTouchInput { longClick() }
        waitFor("Always buy")
        compose.onNodeWithText("Always buy").performClick()
        waitFor("Spinach: always buy")
        compose.onNodeWithText("Undo").performClick()
        waitForChange("DELETE $always/8")
        compose.waitUntil(timeoutMillis = 10_000) { !shown("Always buy") && !shown("Undo") }
    }

    @Test
    fun anOwnItemOffersNothingForEveryWeek() {
        backend.ownItems += dev.tobins.mealplanner.api.ShoppingRow("x:1", "Coffee", "Other")
        session.retry()
        waitFor("Coffee")
        compose.onNode(hasText("Coffee") and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnLongClick))
        compose.onNode(hasText("Spinach", substring = true) and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick))
    }
}
