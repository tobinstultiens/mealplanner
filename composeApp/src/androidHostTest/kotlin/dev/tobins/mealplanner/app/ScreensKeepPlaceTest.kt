package dev.tobins.mealplanner.app

import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.assertCountEquals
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
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import dev.tobins.mealplanner.app.accounts.LoginExchange
import dev.tobins.mealplanner.app.accounts.LoginLauncher
import dev.tobins.mealplanner.app.accounts.Session
import dev.tobins.mealplanner.app.accounts.saveSession
import dev.tobins.mealplanner.app.ui.appClock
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

    private fun startApp(routes: RouteStore = NoRoutes) {
        storage.saveSession(Session("anna-token", expiresAt = Long.MAX_VALUE))
        val launcher = object : LoginLauncher {
            override fun redirectUri(serverUrl: String) = "$serverUrl/app/login"
            override fun open(url: String) = Unit
        }
        val logins = LoginExchange(storage, MainScope())
        restoration.setContent { App(backend.settings, storage, launcher, logins, routes = routes) }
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

    /** Back from the recipe that was opened: the button is there once the recipe screen is. */
    private fun goBack() {
        await("the Back button") { compose.onAllNodesWithContentDescription("Back").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Back").performClick()
    }

    private fun openTab(name: String) {
        compose.onAllNodesWithText(name).onFirst().performClick()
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
        compose.onNode(hasContentDescription("Add an ingredient") and hasSetTextAction()).performTextInput("2 slices bread")
        compose.onAllNodes(hasText("Add") and hasClickAction())[0].performClick()
        waitFor("2 slices bread")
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
