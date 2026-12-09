package dev.tobins.mealplanner.app.tracking

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.LocalStrings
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
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** The Progress tab's week (issue 477): the days of the week, their averages against the targets, and the way to the targets. */
@OptIn(ExperimentalTime::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ProgressWeekTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val backend = FakeBackend()
    private val api = ApiClient(backend.settings)
    private var openedTargets = 0

    @Before
    fun today() {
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

    private fun show() = compose.setContent {
        CompositionLocalProvider(LocalStrings provides Strings.English) { ProgressScreen(api, onOpenProfile = { openedTargets++ }, onOpenServer = {}) }
    }

    private fun waitFor(text: String) =
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun theWeekShowsItsDaysAndTheAveragesOfTheFullDaysAgainstTheTargets() {
        show()
        // Monday 1880 kcal, Tuesday 1790 and Wednesday (today, still going) 980: the averages are of Monday and Tuesday.
        waitFor("1835")
        compose.onNodeWithText("1880").assertExists()
        compose.onNodeWithText("980").assertExists()
        compose.onNodeWithText("146 g").assertExists()
        compose.onNodeWithText("28 g").assertExists()
        compose.onNodeWithText("kcal, of 2100").assertExists()
        compose.onNodeWithText("protein, of 130").assertExists()
        compose.onNodeWithText("fibre, of 30").assertExists()
        compose.onNodeWithText("line = 2100 target").assertExists()
        compose.onNodeWithText("Averages of the 2 full days. Today counts once it is over.").assertExists()
    }

    @Test
    fun aWeekWithoutEntriesShowsDashesAndSaysThereIsNoFullDayYet() {
        backend.diaryWeekLogged = emptyList()
        show()
        waitFor("No full day yet")
        assertEquals(3, compose.onAllNodesWithText("–").fetchSemanticsNodes().size)
    }

    @Test
    fun theAdviceLeadsToTheTargets() {
        show()
        waitFor("Change goal and targets")
        compose.onNodeWithText("Change goal and targets").performScrollTo().performClick()
        assertEquals(1, openedTargets)
    }
}
