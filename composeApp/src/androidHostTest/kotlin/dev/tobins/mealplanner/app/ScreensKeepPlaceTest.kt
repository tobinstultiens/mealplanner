package dev.tobins.mealplanner.app

import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToIndexAction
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
import androidx.compose.ui.test.performScrollToIndex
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

    private fun startApp() {
        storage.saveSession(Session("anna-token", expiresAt = Long.MAX_VALUE))
        val launcher = object : LoginLauncher {
            override fun redirectUri(serverUrl: String) = "$serverUrl/app/login"
            override fun open(url: String) = Unit
        }
        val logins = LoginExchange(storage, MainScope())
        restoration.setContent { App(backend.settings, storage, launcher, logins) }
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
        val titles = listOf("Diary" to "Today", "Recipes" to "Cook this week", "Shopping" to "Shopping", "Progress" to "Progress")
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
     * From the Recipes tab to the list of every recipe, which has the search, the choice and the bank. The title is there
     * at once, but the ranking comes with a later answer and replaces the spinner with the cards, which moves "All my
     * recipes" far down; a scroll and a tap before that land on a layout that is gone (issue 496). So it waits for a card.
     */
    private fun openAllRecipes() {
        waitFor("Cook this week")
        waitFor("Pick for this week")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("All my recipes"))
        compose.onNodeWithText("All my recipes").performClick()
    }

    @Test
    fun theSearchOfTheRecipeListSurvivesOpeningARecipe() {
        // Tall enough for every row of the list, so that "Shakshuka" being gone is the search's doing.
        RuntimeEnvironment.setQualifiers("en-rGB-w411dp-h1200dp")
        startApp()
        waitFor("Today")
        openTab("Recipes")
        openAllRecipes()
        waitFor("Shakshuka")
        compose.onNodeWithText("Search title or tag").performTextInput("lentil")
        waitFor("Lentil soup")
        compose.onAllNodesWithText("Shakshuka").assertCountEquals(0)

        compose.onNodeWithText("Lentil soup").performClick()
        goBack()

        waitFor("Lentil soup")
        compose.onAllNodesWithText("Shakshuka").assertCountEquals(0)
        compose.onNodeWithText("lentil").assertExists()
    }

    @Test
    fun theChoiceOfTheRecipeListSurvivesOpeningARecipeAndARecreatedActivity() {
        startApp()
        waitFor("Today")
        openTab("Recipes")
        openAllRecipes()
        waitFor("Not in rotation (2)")
        compose.onNodeWithText("Rotation (4)").performClick()
        waitFor("Lentil soup")
        compose.onAllNodesWithText("Tuna pasta salad").assertCountEquals(0)

        compose.onNodeWithText("Lentil soup").performClick()
        goBack()
        waitFor("Lentil soup")
        compose.onAllNodesWithText("Tuna pasta salad").assertCountEquals(0)

        // Android re-creates the activity: still the rotation, still without the recipes outside it.
        restoration.emulateSavedInstanceStateRestore()
        waitFor("Lentil soup")
        compose.onAllNodesWithText("Tuna pasta salad").assertCountEquals(0)
        compose.onAllNodesWithText("Shakshuka").assertCountEquals(0)
    }

    @Test
    fun theSearchOfTheBankSurvivesOpeningARecipeAndARecreatedActivity() {
        startApp()
        waitFor("Today")
        openTab("Recipes")
        openAllRecipes()
        waitFor("Browse the bank")
        compose.onNodeWithText("Browse the bank").performClick()
        waitFor("Greek yoghurt pancakes")
        compose.onNodeWithText("Search title or tag").performTextInput("quick")
        waitFor("Greek yoghurt pancakes")
        compose.onAllNodesWithText("Soba noodle salad").assertCountEquals(0)

        // A bank recipe opens read-only; back from it the bank is as it was.
        compose.onNodeWithText("Greek yoghurt pancakes").performClick()
        waitFor("Add to my recipes")
        goBack()
        waitFor("Greek yoghurt pancakes")
        compose.onAllNodesWithText("Soba noodle salad").assertCountEquals(0)

        restoration.emulateSavedInstanceStateRestore()
        waitFor("Greek yoghurt pancakes")
        compose.onAllNodesWithText("Soba noodle salad").assertCountEquals(0)
        compose.onNodeWithText("quick").assertExists()
    }

    @Test
    fun theScrollOfTheBankSurvivesOpeningARecipeAndARecreatedActivity() {
        // A short phone, so that the five recipes of the bank do not all fit.
        RuntimeEnvironment.setQualifiers("en-rGB-w411dp-h480dp")
        startApp()
        waitFor("Today")
        openTab("Recipes")
        openAllRecipes()
        waitFor("Browse the bank")
        compose.onNodeWithText("Browse the bank").performClick()
        waitFor("Miso aubergine with sesame rice")
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(5)
        waitFor("Banana oat cookies")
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
