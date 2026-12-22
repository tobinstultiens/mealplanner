package dev.tobins.mealplanner.app

import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import dev.tobins.mealplanner.app.accounts.LoginExchange
import dev.tobins.mealplanner.app.accounts.LoginLauncher
import dev.tobins.mealplanner.app.accounts.Session
import dev.tobins.mealplanner.app.accounts.saveSession
import dev.tobins.mealplanner.app.ui.appClock
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.MainScope
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.TimeZone
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * The whole app on a fake server: a screen opened from a tab and closed again leaves the tab where it was
 * (the week, the scroll position, the search, the day), also when Android re-creates the activity in between.
 */
@OptIn(ExperimentalTime::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ScreensKeepPlaceTest {
    @get:Rule
    val compose = createComposeRule()

    private val backend = FakeBackend()
    private val restoration by lazy { StateRestorationTester(compose) }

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

    /** The device's storage, which tells the app of a login made elsewhere as a second browser tab's would ([SettingsStorage.watch]). */
    private val storage = object : SettingsStorage by MemorySettingsStorage() {
        var onChange: () -> Unit = {}

        override fun watch(onChange: () -> Unit): () -> Unit {
            this.onChange = onChange
            return { this.onChange = {} }
        }
    }

    /** The browser's address bar: what the page was opened with, and every address the app shows since. */
    private class AddressBar(var address: String = "") : RouteStore {
        override fun read(): String = address

        override fun write(hash: String) {
            address = hash
        }
    }

    /** The activity's back dispatcher, for the system back. */
    private var dispatcher: androidx.activity.OnBackPressedDispatcher? = null

    private fun startApp(routes: RouteStore = NoRoutes) {
        storage.saveSession(Session("anna-token", expiresAt = Long.MAX_VALUE))
        val launcher = object : LoginLauncher {
            override fun redirectUri(serverUrl: String) = "$serverUrl/app/login"
            override fun open(url: String) = Unit
        }
        val logins = LoginExchange(storage, MainScope())
        restoration.setContent {
            dispatcher = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            CompositionLocalProvider(LocalTextSharing provides sharing, LocalLifecycleOwner provides lifecycle) {
                App(backend.settings, storage, launcher, logins, routes = routes)
            }
        }
    }

    /** The phone's clipboard and share sheet: what was copied or shared, and how often the app read the clipboard. */
    private class FakeSharing : TextSharing {
        var clipboard: String? = null
        var reads = 0
        val shared = mutableListOf<String>()
        override val readsClipboardByItself = true
        override val canShare = true

        /** Whether the person picks an app in the share sheet; false is closing it. */
        var choosesAnApp = true

        override fun share(text: String, onChosen: () -> Unit) {
            shared += text
            if (choosesAnApp) onChosen()
        }

        override suspend fun copy(text: String): Boolean {
            clipboard = text
            return true
        }

        override suspend fun read(): String? {
            reads++
            return clipboard
        }
    }

    private val sharing = FakeSharing()

    /** The activity's lifecycle as the app sees it, so that a test sends the app behind another app and back. */
    private class FakeLifecycle : LifecycleOwner {
        val registry: LifecycleRegistry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        override val lifecycle: Lifecycle get() = registry
    }

    private val lifecycle = FakeLifecycle()

    /** The app goes behind another app (the chat app) and comes back to the front, with [clipboard] copied meanwhile. */
    private fun awayAndBack(clipboard: String?) {
        compose.runOnIdle { lifecycle.registry.currentState = Lifecycle.State.CREATED }
        compose.waitForIdle()
        sharing.clipboard = clipboard
        compose.runOnIdle { lifecycle.registry.currentState = Lifecycle.State.RESUMED }
        compose.waitForIdle()
    }

    /**
     * Waits for [condition] up to 10 s. On a time-out it prints what the screen showed and what the server was asked, so a
     * failure on a slow machine says whether a tap was lost or the screen only came late (issues 488 and 496).
     */
    private fun await(what: String, condition: () -> Boolean) {
        val started = System.nanoTime()
        try {
            compose.waitUntil(timeoutMillis = 10_000, condition)
        } catch (e: ComposeTimeoutException) {
            println("Timed out after ${(System.nanoTime() - started) / 1_000_000} ms waiting for $what. The server was asked: ${backend.requests}")
            println(compose.onRoot().printToString(maxDepth = 20))
            throw e
        }
    }

    private fun waitFor(text: String) =
        await("text \"$text\"") { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    /** Back from the recipe that was opened: the button is there once the recipe's page is. */
    private fun goBack() {
        await("the Back button") { compose.onAllNodesWithContentDescription("Back").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Back").performClick()
    }

    private fun openTab(name: String) {
        compose.onAllNodesWithText(name).onFirst().performClick()
    }

    /**
     * Issue 683: "Compare" on a row opens the comparison at the word the night asks for its food, which it keeps over a
     * re-created activity with the row it came from; "To the shopping list" on a product's sheet takes the product for the
     * food and goes back to the list, where the row shows it.
     */
    @Test
    fun theComparisonOfARowKeepsItsWordAndRowOverARecreatedActivityAndPutsTheProductOnTheRow() {
        startApp()
        waitFor("Today")
        openTab("Shopping")
        waitFor("Spinach")
        compose.onNodeWithContentDescription("Compare Spinach at the stores").performScrollTo().performClick()
        waitFor("AH Protein wraps")
        compose.onNode(hasSetTextAction(), useUnmergedTree = true).assertTextContains("spinazie")

        restoration.emulateSavedInstanceStateRestore()
        waitFor("AH Protein wraps")
        // The row is tapped below: Jumbo's answer, still to come, would order the list again (issue 728).
        waitFor("Jumbo Low carb wraps 4 stuks")
        compose.onNode(hasSetTextAction(), useUnmergedTree = true).assertTextContains("spinazie")
        compose.onNodeWithText("AH Protein wraps").performScrollTo().performClick()
        waitFor("To the shopping list")
        compose.onNodeWithText("To the shopping list").performScrollTo().performClick()

        await("the product taken") { backend.changes.any { it.startsWith("PUT /api/shopping/${FakeBackend.WEEK_START}/product/8") } }
        waitFor("AH\u00A0· 2\u00A0×\u00A06\u00A0stuks\u00A0· €4.98")
        waitFor("Compare products at the stores")
    }

    /** Issue 782: "Probably at home" stays open over another tab and a re-created activity. */
    @Test
    fun probablyAtHomeStaysOpenOverAnotherTabAndARecreatedActivity() {
        backend.pinches = true
        startApp()
        waitFor("Today")
        openTab("Shopping")
        waitFor("Probably at home")
        compose.onNodeWithText("Probably at home").performScrollTo().performClick()
        waitFor("Sugar, 2\u00A0g")

        openTab("Progress")
        await("the list gone") { compose.onAllNodesWithText("Sugar, 2\u00A0g").fetchSemanticsNodes().isEmpty() }
        openTab("Shopping")
        waitFor("Sugar, 2\u00A0g")
        restoration.emulateSavedInstanceStateRestore()
        waitFor("Sugar, 2\u00A0g")
    }

    /**
     * Issue 709: "Scan" on the Shopping tab opens the camera, which back closes again to the list. (What a barcode shows, and
     * how it keeps its place, is `ScanAlternativesScreenTest`'s, with a camera of its own: this phone's is not drawn here.)
     */
    @Test
    fun scanOnTheShoppingTabOpensTheCameraAndBackIsTheListAgain() {
        startApp()
        waitFor("Today")
        openTab("Shopping")
        waitFor("Compare products at the stores")
        compose.onNode(hasText("Scan") and hasClickAction()).performClick()
        waitFor("Type the number instead")
        waitFor("Scan a product")
        compose.runOnUiThread { dispatcher!!.onBackPressed() }
        waitFor("Compare products at the stores")
        assertEquals(0, compose.onAllNodesWithText("Type the number instead").fetchSemanticsNodes().size)
    }

    /**
     * Issue 709: the comparison opened by itself from the Shopping tab has "To the shopping list" on a product's sheet, which
     * puts the product on this week's list as an own item, by its name, and goes back to the list.
     */
    @Test
    fun toTheShoppingListFromTheComparisonByItselfAddsTheProductAsAnOwnItem() {
        startApp()
        waitFor("Today")
        openTab("Shopping")
        waitFor("Compare products at the stores")
        compose.onNodeWithText("Compare products at the stores").performClick()
        await("the search") { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasSetTextAction()).performTextInput("tortilla wraps")
        compose.onNode(hasSetTextAction()).performImeAction()
        // Each store answers on its own and the list is re-ordered with every answer: a tap on Jumbo's row while AH's
        // answer was still to come landed on a row that was gone (CI of 4f077da0), so both are waited for.
        waitFor("Jumbo Low carb wraps 4 stuks")
        waitFor("AH Protein wraps")
        compose.onNodeWithText("Jumbo Low carb wraps 4 stuks").performScrollTo().performClick()
        waitFor("To the shopping list")
        compose.onNodeWithText("To the shopping list").performScrollTo().performClick()
        await("the own item added") { backend.changes.any { it.startsWith("POST /api/shopping/${FakeBackend.WEEK_START}/extras") && "Jumbo Low carb wraps 4 stuks" in it } }
        waitFor("Compare products at the stores")
    }

    /**
     * Issue 680: the comparison opened from the Shopping tab keeps its word, its order, per piece, the ticks and the open
     * side-by-side sheet when Android re-creates the activity; back closes the sheet first, then the comparison.
     */
    @Test
    fun theComparisonKeepsItsPlaceOverARecreatedActivityAndBackClosesTheSheetFirst() {
        startApp()
        waitFor("Today")
        openTab("Shopping")
        waitFor("Compare products at the stores")
        compose.onNodeWithText("Compare products at the stores").performClick()
        await("the search") { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasSetTextAction()).performTextInput("tortilla wraps")
        compose.onNode(hasSetTextAction()).performImeAction()
        waitFor("AH Protein wraps")
        // Each store answers on its own: Jumbo's product is ticked below, so its answer is waited for too.
        waitFor("Jumbo Low carb wraps 4 stuks")
        compose.onNodeWithText("Fibre").performScrollTo().performClick()
        compose.onNodeWithText("Per piece").performClick()
        compose.onNodeWithContentDescription("Compare: AH Protein wraps at AH").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Compare: Jumbo Low carb wraps 4 stuks at Jumbo").performScrollTo().performClick()
        compose.onNodeWithText("Compare 2 side by side").performClick()
        waitFor("Protein for €1")

        restoration.emulateSavedInstanceStateRestore()
        waitFor("Protein for €1")

        // The screen under the sheet is hidden from a screen reader, and so from the test, until the sheet is closed.
        compose.runOnUiThread { dispatcher!!.onBackPressed() }
        waitFor("Compare 2 side by side")
        assertEquals(0, compose.onAllNodesWithText("Protein for €1").fetchSemanticsNodes().size, "back closed the sheet")
        compose.onNode(hasSetTextAction(), useUnmergedTree = true).assertTextContains("tortilla wraps")
        compose.onNode(hasText("Fibre") and isSelected()).assertExists()
        compose.onNode(hasText("Per piece") and isSelected()).assertExists()
        compose.runOnUiThread { dispatcher!!.onBackPressed() }
        waitFor("Compare products at the stores")
        assertEquals(0, compose.onAllNodesWithText("Compare 2 side by side").fetchSemanticsNodes().size, "and then the comparison")
    }

    /**
     * Issue 695: after a re-created activity the side-by-side sheet cannot be drawn until AH has answered again; back in that
     * time closes the sheet, not the whole comparison.
     */
    @Test
    fun backBeforeTheStoresAnswerAfterARecreatedActivityClosesTheOpenSheetAndNotTheComparison() {
        startApp()
        waitFor("Today")
        openTab("Shopping")
        waitFor("Compare products at the stores")
        compose.onNodeWithText("Compare products at the stores").performClick()
        await("the search") { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasSetTextAction()).performTextInput("tortilla wraps")
        compose.onNode(hasSetTextAction()).performImeAction()
        waitFor("AH Protein wraps")
        waitFor("Jumbo Low carb wraps 4 stuks")
        compose.onNodeWithContentDescription("Compare: AH Protein wraps at AH").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Compare: Jumbo Low carb wraps 4 stuks at Jumbo").performScrollTo().performClick()
        compose.onNodeWithText("Compare 2 side by side").performClick()
        waitFor("Protein for €1")

        val ahAnswers = java.util.concurrent.CountDownLatch(1)
        backend.ahComparisonAnswer = ahAnswers
        try {
            restoration.emulateSavedInstanceStateRestore()
            waitFor("Jumbo Low carb wraps 4 stuks")
            assertEquals(0, compose.onAllNodesWithText("Protein for €1").fetchSemanticsNodes().size, "AH has not answered: no table yet")
            compose.runOnUiThread { dispatcher!!.onBackPressed() }
            compose.waitForIdle()
            compose.onNode(hasSetTextAction(), useUnmergedTree = true).assertTextContains("tortilla wraps")
        } finally {
            ahAnswers.countDown()
        }
        waitFor("AH Protein wraps")
        waitFor("Compare 2 side by side")
        assertEquals(0, compose.onAllNodesWithText("Protein for €1").fetchSemanticsNodes().size, "the sheet was closed by back")
    }

    /**
     * Issue 682: the comparison opened from a recipe's search keeps its place and the editor's draft when Android re-creates
     * the activity; Back closes the product's sheet first, then the comparison, and the search is back with its word.
     */
    @Test
    fun theComparisonOpenedFromARecipeKeepsItsPlaceAndTheDraftOverARecreatedActivityAndBackIsTheSearchWithItsWord() {
        startApp(AddressBar("#/recipes/new"))
        waitFor("None yet")
        compose.onNodeWithText("Name").performTextInput("Wrap lunch")
        compose.onNodeWithText("Add ingredient").performScrollTo().performClick()
        val search = hasContentDescription("Search a food, or type an amount and a food") and hasSetTextAction()
        await("the search") { compose.onAllNodes(search).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(search).performTextReplacement("2 tortilla wraps")
        waitFor("Compare at AH and Jumbo")
        compose.onNode(hasText("Compare") and hasClickAction()).performScrollTo().performClick()
        waitFor("Jumbo Low carb wraps 4 stuks")
        // AH's answer, still to come, would order the list again under the tap (issue 728).
        waitFor("AH Protein wraps")
        compose.onNodeWithText("Jumbo Low carb wraps 4 stuks").performScrollTo().performClick()
        waitFor("Use in the recipe")

        restoration.emulateSavedInstanceStateRestore()
        waitFor("Use in the recipe")

        compose.runOnUiThread { dispatcher!!.onBackPressed() }
        waitFor("AH Protein wraps")
        compose.onNode(hasSetTextAction(), useUnmergedTree = true).assertTextContains("tortilla wraps")
        compose.runOnUiThread { dispatcher!!.onBackPressed() }
        waitFor("Compare at AH and Jumbo")
        compose.onNode(search).assertTextContains("2 tortilla wraps")
        compose.onNodeWithText("Cancel").performClick()
        waitFor("Wrap lunch")
    }

    /** Issue 617: New food, opened from the diary's Log food, still asks "Discard your changes?" after a re-created activity. */
    @Test
    fun newFoodOpenedFromTheDiaryAsksAfterARecreatedActivityWithTheTypingKept() {
        startApp()
        waitFor("Today")
        compose.onAllNodesWithText("Log food").onFirst().performClick()
        waitFor("Type")
        compose.onNode(hasText("Type") and hasClickAction()).performScrollTo().performClick()
        val name = hasContentDescription("Name") and hasSetTextAction()
        await("the Name field") { compose.onAllNodes(name).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(name).performTextInput("Oat bar")

        restoration.emulateSavedInstanceStateRestore()
        await("the Name field again") { compose.onAllNodes(name).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(name).assertTextContains("Oat bar")
        compose.runOnUiThread { dispatcher!!.onBackPressed() }
        waitFor("Discard your changes?")
    }

    @Test
    fun theBottomBarHasTheDiaryRecipesShoppingAndProgressInThatOrderAndNoPlan() {
        startApp()
        waitFor("Today")

        // Each tab's label is in the bar, left to right in this order; the Plan has none (issue 473).
        val lefts = listOf("Diary", "Recipes", "Shopping", "Progress").map { name ->
            compose.onAllNodesWithText(name, useUnmergedTree = true).onFirst().getUnclippedBoundsInRoot().left
        }
        assertEquals(lefts.sorted(), lefts)
        assertEquals(4, lefts.toSet().size)
        compose.onAllNodesWithText("Plan").assertCountEquals(0)
    }

    @Test
    fun theFourTabsTitlesSitAtTheSameHeight() {
        startApp()
        // Each tab's title, after the tab it is on; "Shopping" and "Progress" are in the bottom bar too, below the title.
        val titles = listOf("Diary" to "Today", "Recipes" to "Recipes", "Shopping" to "Shopping", "Progress" to "Progress")
        val tops = titles.map { (tab, title) ->
            openTab(tab)
            await("the title \"$title\"") { compose.onAllNodesWithText(title, useUnmergedTree = true).fetchSemanticsNodes().size == if (tab == title) 2 else 1 }
            compose.waitForIdle()
            title to compose.onAllNodesWithText(title, useUnmergedTree = true).fetchSemanticsNodes().minOf { it.boundsInRoot.top }
        }
        assertEquals(1, tops.map { it.second }.toSet().size, "the titles' tops: $tops")
    }

    @Test
    fun anotherLoginOpensOnTheFirstTabNotWhereTheLastAccountLeftOff() {
        startApp()
        waitFor("Today")
        openTab("Progress")
        await("the Settings button") { compose.onAllNodesWithContentDescription("Settings").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Settings").performClick()
        waitFor("Log out")
        compose.onNodeWithText("Log out").performScrollTo().performClick()
        waitFor("You are logged out.")
        storage.saveSession(Session("bert-token", expiresAt = Long.MAX_VALUE))
        compose.runOnIdle { storage.onChange() }

        await("the Recipes tab") { compose.onAllNodesWithText("Recipes").fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(isSelected() and hasAnyDescendant(hasText("Diary")), useUnmergedTree = true).assertExists()
        compose.onNode(isSelected() and hasAnyDescendant(hasText("Progress")), useUnmergedTree = true).assertDoesNotExist()
    }

    /**
     * From the Recipes tab to its part "My recipes" (issue 533). The control above the parts says how many recipes there are
     * once they are loaded, which is when the press lands on the layout that stays.
     */
    private fun openMyRecipes() {
        waitFor("My recipes\u00A0·\u00A07")
        compose.onNodeWithText("My recipes\u00A0·\u00A07").performClick()
    }

    /** From the Recipes tab to its part "Bank", once the bank's number is there. */
    private fun openBank() {
        waitFor("Bank\u00A0·\u00A05")
        compose.onNodeWithText("Bank\u00A0·\u00A05").performClick()
    }

    @Test
    fun theSearchOfMyRecipesSurvivesOpeningARecipe() {
        // Tall enough for every row of the list, so that "Shakshuka" being gone is the search's doing.
        RuntimeEnvironment.setQualifiers("en-rGB-w411dp-h1200dp")
        startApp()
        waitFor("Today")
        openTab("Recipes")
        openMyRecipes()
        waitFor("Shakshuka")
        compose.onNodeWithContentDescription("Search a name, an ingredient or a tag").performTextInput("lentil")
        waitFor("Lentil soup")
        compose.onAllNodesWithText("Shakshuka").assertCountEquals(0)

        compose.onNodeWithText("Lentil soup").performClick()
        goBack()

        waitFor("Lentil soup")
        compose.onAllNodesWithText("Shakshuka").assertCountEquals(0)
        compose.onNodeWithText("lentil").assertExists()
    }

    @Test
    fun thePartAndTheFilterOfMyRecipesSurviveOpeningARecipeAndARecreatedActivity() {
        RuntimeEnvironment.setQualifiers("en-rGB-w411dp-h1200dp")
        startApp()
        waitFor("Today")
        openTab("Recipes")
        openMyRecipes()
        waitFor("Peanut sauce")
        compose.onNodeWithText("Meals").performClick()
        await("the sauce to go") { compose.onAllNodesWithText("Peanut sauce").fetchSemanticsNodes().isEmpty() }

        compose.onNodeWithText("Lentil soup").performClick()
        goBack()
        waitFor("Lentil soup")
        compose.onAllNodesWithText("Peanut sauce").assertCountEquals(0)

        // Android re-creates the activity: still on "My recipes" with "Meals", so the sauce is still not there.
        restoration.emulateSavedInstanceStateRestore()
        waitFor("Lentil soup")
        compose.onAllNodesWithText("Peanut sauce").assertCountEquals(0)

        // Another tab and back: the Recipes tab comes back on the part it was left on.
        openTab("Shopping")
        openTab("Recipes")
        waitFor("Lentil soup")
    }

    @Test
    fun theSectionOfTheBankSurvivesOpeningARecipeAndARecreatedActivity() {
        startApp()
        waitFor("Today")
        openTab("Recipes")
        openBank()
        waitFor("Greek yoghurt pancakes")
        waitFor("cooking site")
        compose.onNodeWithText("Breakfast").performClick()
        await("the soba to go") { compose.onAllNodesWithText("Soba noodle salad").fetchSemanticsNodes().isEmpty() }

        // A bank recipe opens read-only; back from it the bank is as it was.
        compose.onNodeWithText("Greek yoghurt pancakes").performClick()
        waitFor("Add to my recipes")
        goBack()
        waitFor("Greek yoghurt pancakes")
        compose.onAllNodesWithText("Soba noodle salad").assertCountEquals(0)

        restoration.emulateSavedInstanceStateRestore()
        waitFor("Greek yoghurt pancakes")
        compose.onAllNodesWithText("Soba noodle salad").assertCountEquals(0)
    }

    @Test
    fun theScrollOfTheBankSurvivesOpeningARecipeAndARecreatedActivity() {
        // A short phone, so that the five recipes of the bank do not all fit.
        RuntimeEnvironment.setQualifiers("en-rGB-w411dp-h480dp")
        startApp()
        waitFor("Today")
        openTab("Recipes")
        openBank()
        waitFor("Miso aubergine with sesame rice")
        waitFor("cooking site")
        compose.onNodeWithText("Press a recipe to read it before adding.").performScrollTo()
        compose.onNodeWithText("Banana oat cookies").assertIsDisplayed()

        compose.onNodeWithText("Banana oat cookies").performClick()
        waitFor("Add to my recipes")
        goBack()
        waitFor("Banana oat cookies")
        compose.onNodeWithText("Banana oat cookies").assertIsDisplayed()

        restoration.emulateSavedInstanceStateRestore()
        waitFor("Banana oat cookies")
        compose.onNodeWithText("Banana oat cookies").assertIsDisplayed()
    }

    /**
     * Issue 533: the browser's address of "My recipes", the bank and a new recipe opens that part or the editor, and the
     * address the app shows for it is that same one, so that a reload comes back to it.
     */
    @Test
    fun theAddressOfMyRecipesOpensItAndStaysForAReload() {
        val bar = AddressBar("#/recipes/mine")
        startApp(bar)
        waitFor("Tuna pasta salad")
        waitFor("Hold a recipe to select several.")
        compose.onNode(hasText("My recipes", substring = true) and isSelected()).assertExists()
        await("the address") { bar.address == "#/recipes/mine" }

        // A part chosen by hand shows its own address, which a reload opens.
        openBank()
        await("the bank's address") { bar.address == "#/recipes/bank" }
    }

    @Test
    fun theAddressOfTheBankOpensItAndStaysForAReload() {
        val bar = AddressBar("#/recipes/bank")
        startApp(bar)
        waitFor("Greek yoghurt pancakes")
        waitFor("Press a recipe to read it before adding.")
        await("the address") { bar.address == "#/recipes/bank" }

        // Back from a recipe of the bank is the bank, with its address again.
        compose.onNodeWithText("Greek yoghurt pancakes").performClick()
        await("the recipe's address") { bar.address == "#/recipes/9" }
        goBack()
        await("the bank's address") { bar.address == "#/recipes/bank" }
    }

    @Test
    fun theAddressOfANewRecipeOpensTheEditorAndNewRecipeOnTheTabGivesThatAddress() {
        val bar = AddressBar("#/recipes/new")
        startApp(bar)
        waitFor("New recipe")
        await("the address") { bar.address == "#/recipes/new" }
        compose.onAllNodesWithText("This week").assertCountEquals(0)
    }

    @Test
    fun newRecipeIsOnePressFromTheTabAndTypeItOpensTheEditor() {
        val bar = AddressBar("#/recipes")
        startApp(bar)
        waitFor("Pick for this week")
        compose.onNodeWithText("New recipe").performClick()
        waitFor("Type it")
        compose.onNodeWithText("Type it").performClick()
        await("the editor's address") { bar.address == "#/recipes/new" }
    }

    /** From "My recipes" through "New recipe" and "Type it" to the editor. */
    private fun typeANewRecipe(bar: AddressBar) {
        waitFor("Tuna pasta salad")
        compose.onNodeWithText("New recipe").performClick()
        waitFor("Type it")
        compose.onNodeWithText("Type it").performClick()
        await("the editor's address") { bar.address == "#/recipes/new" }
        waitFor("None yet")
    }

    /** Issue 534: a recipe typed from the tab is saved to its page, and Back from there is the part it was started in. */
    @Test
    fun aRecipeTypedFromTheTabOpensOnItsPageAndBackIsThePartItWasStartedIn() {
        val bar = AddressBar("#/recipes/mine")
        startApp(bar)
        typeANewRecipe(bar)
        compose.onNodeWithText("Name").performTextInput("Plain toast")
        // A food found by "Add ingredient" and added in the amount it starts in (issue 639).
        compose.onNodeWithText("Add ingredient").performScrollTo().performClick()
        compose.onNode(hasContentDescription("Search a food, or type an amount and a food") and hasSetTextAction()).performTextReplacement("spinach")
        waitFor("My foods")
        compose.onNode(hasText("Spinach") and hasClickAction()).performClick()
        waitFor("Add to the recipe")
        compose.onNode(hasText("Add to the recipe") and hasClickAction()).performScrollTo().performClick()
        await("the row") { compose.onAllNodesWithText("Add to the recipe").fetchSemanticsNodes().isEmpty() }
        waitFor("Spinach")
        compose.onNode(hasText("Save") and hasClickAction()).performClick()

        // The fake server answers a new recipe with the id of recipe 4, whose page it then serves.
        await("the new recipe's address") { bar.address == "#/recipes/4" }
        assertTrue(backend.changes.any { it.startsWith("POST /api/recipes ") && "Plain toast" in it }, backend.changes.toString())
        goBack()
        await("the part's address") { bar.address == "#/recipes/mine" }
        waitFor("Tuna pasta salad")
        compose.onNode(hasText("My recipes", substring = true) and isSelected()).assertExists()
    }

    @Test
    fun theCrossOfANewRecipeIsBackOnThePartItWasStartedIn() {
        val bar = AddressBar("#/recipes/mine")
        startApp(bar)
        typeANewRecipe(bar)
        compose.onNodeWithContentDescription("Cancel").performClick()

        await("the part's address") { bar.address == "#/recipes/mine" }
        waitFor("Tuna pasta salad")
        compose.onNode(hasText("My recipes", substring = true) and isSelected()).assertExists()
    }

    /** Issue 536: from "My recipes" through "New recipe" and "Paste a recipe" to the paste screen, whose field has the focus. */
    private fun openThePasteScreen(bar: AddressBar) {
        waitFor("Tuna pasta salad")
        compose.onNodeWithText("New recipe").performClick()
        waitFor("Paste a recipe")
        compose.onNodeWithText("Paste a recipe").performClick()
        await("the paste screen's address") { bar.address == "#/recipes/paste" }
        waitFor("Paste the text of a recipe, or a link to it.")
    }

    private val pasteField = hasContentDescription("The recipe's text") and hasSetTextAction()

    /** Issue 536: the text pasted survives a re-created activity, and "Read it" opens the editor filled in and not saved. */
    @Test
    fun aPastedRecipeIsKeptOverARecreatedActivityAndReadItOpensTheFilledEditor() {
        val bar = AddressBar("#/recipes/mine")
        startApp(bar)
        openThePasteScreen(bar)
        compose.onNode(hasText("Read it") and hasClickAction()).assertIsNotEnabled()
        compose.onNode(pasteField).performTextInput("Plain toast\nServes 2\n2 slices bread\nToast the bread.")

        restoration.emulateSavedInstanceStateRestore()
        waitFor("2 slices bread")
        compose.onNode(hasText("Read it") and hasClickAction()).performClick()

        await("the editor's address") { bar.address == "#/recipes/new" }
        waitFor("Toast the bread.")
        waitFor("2 slices bread")
        compose.onNode(hasText("Plain toast") and hasSetTextAction()).assertExists()
        assertTrue(backend.changes.none { it.startsWith("POST /api/recipes ") }, "nothing is saved before Save")

        // Leaving asks, as for any unsaved change; leaving is the part it was started in, not the paste screen.
        compose.onNodeWithContentDescription("Cancel").performClick()
        waitFor("Discard your changes?")
        compose.onNodeWithText("Discard").performClick()
        await("the part's address") { bar.address == "#/recipes/mine" }
    }

    @Test
    fun typeItInsteadOpensTheEmptyEditorAndTheCrossOfThePasteScreenIsBackOnThePart() {
        val bar = AddressBar("#/recipes/mine")
        startApp(bar)
        openThePasteScreen(bar)
        compose.onNodeWithContentDescription("Cancel").performClick()
        await("the part's address") { bar.address == "#/recipes/mine" }

        openThePasteScreen(bar)
        compose.onNodeWithText("Type it instead").performClick()
        await("the editor's address") { bar.address == "#/recipes/new" }
        waitFor("None yet")
    }

    @Test
    fun theAddressOfThePasteScreenOpensIt() {
        val bar = AddressBar("#/recipes/paste")
        startApp(bar)
        waitFor("Paste the text of a recipe, or a link to it.")
        await("the address") { bar.address == "#/recipes/paste" }
        compose.onAllNodesWithText("This week").assertCountEquals(0)
    }

    /** Issue 539: from "My recipes" through "New recipe" and "Ask Claude or ChatGPT" to the request, once it is made. */
    private fun openTheRequest(bar: AddressBar) {
        waitFor("Tuna pasta salad")
        compose.onNodeWithText("New recipe").performClick()
        waitFor("Ask Claude or ChatGPT")
        compose.onNodeWithText("Ask Claude or ChatGPT").performClick()
        await("the request's address") { bar.address == "#/recipes/ask" }
        waitFor("What I feel like eating:")
    }

    /** An answer of a chat assistant as its "copy" gives it: a sentence, the form in a code fence, a sentence after it. */
    private val answer = "Here you go:\n\n```\nMEAL PLANNER RECIPE\nName: Leek and egg skillet\nServes: 2\nTime: 20 min\n\n" +
        "Ingredients:\n2 leek\n4 eggs\n\nSteps:\n1. Soften the leek.\n2. Crack in the eggs and cover.\n```\n\nEnjoy!"

    /**
     * Issue 539: the app reads the clipboard only after the request was copied, once a return; the request itself is no
     * answer; an answer opens the editor filled in and not saved, and "My recipes" has it only after Save.
     */
    @Test
    fun afterTheRequestIsCopiedAnAnswerOnTheClipboardOpensTheEditorUnsaved() {
        val bar = AddressBar("#/recipes/mine")
        startApp(bar)
        openTheRequest(bar)

        awayAndBack(answer)
        assertEquals(0, sharing.reads, "no request has left the app: the clipboard is not read")

        compose.onNodeWithText("Copy the request").performClick()
        await("the request on the clipboard") { sharing.clipboard?.contains("MEAL PLANNER RECIPE") == true }
        waitFor("The request is copied.")
        // The bar stands above the buttons, not over "Share" (seen at font scale 2 on the emulator).
        val copied = compose.onNodeWithText("The request is copied.").getUnclippedBoundsInRoot()
        val share = compose.onNode(hasText("Share") and hasClickAction()).getUnclippedBoundsInRoot()
        assertTrue(copied.bottom <= share.top, "the bar ends at ${copied.bottom}, Share starts at ${share.top}")
        awayAndBack(sharing.clipboard)
        await("one read") { sharing.reads == 1 }
        assertEquals("#/recipes/ask", bar.address, "the request itself is no answer")

        awayAndBack(answer)
        await("the editor's address") { bar.address == "#/recipes/new" }
        waitFor("Soften the leek.")
        compose.onNode(hasText("Leek and egg skillet") and hasSetTextAction()).assertExists()
        assertEquals(2, sharing.reads)
        assertTrue(backend.changes.none { it.startsWith("POST /api/recipes ") }, "nothing is saved before Save")

        // The editor holds unsaved typing: leaving it asks, and leads back to the part, not to the request.
        compose.onNodeWithContentDescription("Cancel").performClick()
        waitFor("Discard your changes?")
        compose.onNodeWithText("Discard").performClick()
        await("the part's address") { bar.address == "#/recipes/mine" }
        compose.onAllNodesWithText("Leek and egg skillet").assertCountEquals(0)
    }

    /** Issue 539: "Share" hands the request to the share sheet, and the same answer opens once, not again over a later request. */
    @Test
    fun shareHandsTheRequestOnAndTheSameAnswerOpensOnce() {
        val bar = AddressBar("#/recipes/mine")
        startApp(bar)
        openTheRequest(bar)
        compose.onNodeWithText("Share").performClick()
        assertTrue(sharing.shared.single().endsWith("What I feel like eating:"))
        awayAndBack(answer)
        await("the editor's address") { bar.address == "#/recipes/new" }
        compose.onNodeWithContentDescription("Cancel").performClick()
        waitFor("Discard your changes?")
        compose.onNodeWithText("Discard").performClick()
        await("the part's address") { bar.address == "#/recipes/mine" }

        openTheRequest(bar)
        compose.onNodeWithText("Share").performClick()
        awayAndBack(answer)
        await("the second read") { sharing.reads == 2 }
        compose.waitForIdle()
        assertEquals("#/recipes/ask", bar.address, "opened before: not again")
    }

    /** Issue 576: a share sheet closed without a choice hands the request to nobody, so the return does not read the clipboard. */
    @Test
    fun aShareSheetClosedWithoutAChoiceDoesNotMakeTheAppReadTheClipboard() {
        val bar = AddressBar("#/recipes/mine")
        startApp(bar)
        openTheRequest(bar)
        sharing.choosesAnApp = false
        compose.onNodeWithText("Share").performClick()
        awayAndBack(answer)
        compose.waitForIdle()
        assertEquals(0, sharing.reads, "nothing was handed on: the phone shows no notice")
        assertEquals("#/recipes/ask", bar.address)
    }

    @Test
    fun theAddressOfTheRequestOpensIt() {
        val bar = AddressBar("#/recipes/ask")
        startApp(bar)
        waitFor("What I feel like eating:")
        await("the address") { bar.address == "#/recipes/ask" }
        compose.onNodeWithContentDescription("Cancel").performClick()
        await("the tab's address") { bar.address == "#/recipes" }
    }

    @Test
    fun theDayOfTheDiarySurvivesAnotherTab() {
        startApp()
        waitFor("Today")
        compose.onNodeWithText("19").performClick()
        waitFor("Thu 19 Nov")

        openTab("Progress")
        await("the Settings button") { compose.onAllNodesWithContentDescription("Settings").fetchSemanticsNodes().isNotEmpty() }
        openTab("Diary")

        waitFor("Thu 19 Nov")
    }
}
