package dev.tobins.mealplanner.app.tracking

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.appClock
import kotlinx.serialization.json.Json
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
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * The diary (issue 466) on the fake server, which keeps the entries it is sent changes to: the day's groups on their
 * timeline with the ring and the bars, a tap on an entry that changes its time or amount or removes it, another day of the
 * week shown, and "Log food" opening the log-food screen.
 *
 * What is tapped is scrolled to first. The dialog has text fields, which is fine on Robolectric's own window but not on a
 * much taller one (see [RecipeEditorScreenTest]).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class DiaryScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val backend = FakeBackend(writing = true, diary = true)
    private val api = ApiClient(backend.settings)

    @Before
    fun fixToday() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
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

    private fun waitFor(text: String, substring: Boolean = false) =
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText(text, substring, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    private fun waitGone(text: String) =
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }

    private fun showDiary() {
        compose.setContent { CompositionLocalProvider(LocalStrings provides Strings.English) { DiaryScreen(api) } }
        waitFor("Skyr, plain")
    }

    /** The id the fixture gives its [n]th entry on today. */
    private fun entryId(n: Int) = java.time.LocalDate.parse(FakeBackend.TODAY).toEpochDay() * 100 + n

    /** Taps the entry named [name], and waits for the dialog that changes it. */
    private fun open(name: String) {
        // By its action, not a touch: scrolled into view an entry may lie under the floating "Log food", which a touch would hit.
        compose.onNodeWithText(name).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        waitFor("Change entry")
    }

    @Test
    fun theDayShowsItsGroupsOnATimelineAndWhatIsLeftOfTheTarget() {
        showDiary()

        // Three groups, each at its time with what its foods add up to; the unnamed ones say how many foods they hold.
        for (time in listOf("07:30", "12:30", "15:30")) waitFor(time)
        waitFor("3 foods")
        waitFor("2 foods")
        waitFor("394 kcal · 39 g protein")
        // 953 of 2100 kcal eaten leaves 1147; the bars say the grams against their targets.
        waitFor("1147")
        waitFor("kcal left")
        waitFor("953 of 2100 kcal eaten")
        waitFor("73 / 130 g")
        waitFor("117 / 230 g")
        compose.onNode(hasText("Log food") and hasClickAction()).assertExists()
    }

    @Test
    fun aGroupLoggedFromAComboIsHeadedWithItsNameAndTheOthersWithHowManyFoodsTheyHold() {
        backend.groupNames["${FakeBackend.TODAY} 15:30"] = "Afternoon snack"
        showDiary()

        waitFor("Afternoon snack")
        waitFor("3 foods")
        assertEquals(0, compose.onAllNodesWithText("2 foods", useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    fun aChangedTimeMovesTheEntryUnderTheNewTime() {
        showDiary()
        open("Hummus")

        compose.onNode(hasText("Time (hh:mm)") and hasSetTextAction()).performTextReplacement("13:15")
        compose.onNode(hasText("Save") and hasAnyAncestor(isDialog())).performClick()

        compose.waitUntil(timeoutMillis = 10_000) { backend.changes.any { it.startsWith("PUT /api/diary/entries/") } }
        assertEquals("""PUT /api/diary/entries/${entryId(6)}/time {"time":"13:15"}""", backend.changes.single { it.startsWith("PUT /api/diary/entries/") })
        waitFor("13:15")
        waitFor("1 food")
        // The entry is a group of its own now, and the day kept its kcal.
        waitFor("953 of 2100 kcal eaten")
    }

    @Test
    fun aRemovedEntryLeavesTheDayAndItsKcalAreGivenBack() {
        showDiary()
        open("Hummus")

        compose.onNode(hasText("Remove") and hasAnyAncestor(isDialog())).performClick()

        waitGone("Hummus")
        assertEquals("DELETE /api/diary/entries/${entryId(6)}", backend.changes.single { it.startsWith("DELETE ") })
        waitFor("873 of 2100 kcal eaten")
        waitFor("1227")
    }

    @Test
    fun aFoodInAnotherAmountIsRecountedAndShown() {
        showDiary()
        open("Protein bar chocolate")

        compose.onNode(hasText("Amount (bar)") and hasSetTextAction()).performTextReplacement("2")
        compose.onNode(hasText("Save") and hasAnyAncestor(isDialog())).performClick()

        compose.waitUntil(timeoutMillis = 10_000) { backend.changes.any { it.startsWith("PUT /api/diary/entries/") } }
        val put = backend.changes.single { it.startsWith("PUT /api/diary/entries/") }
        assertEquals("PUT /api/diary/entries/${entryId(8)}/food", put.substringBefore(" {"))
        assertEquals(MealFoodInput(40, 2.0, "bar"), Json.decodeFromString(put.substringAfter("/food ")))
        waitFor("2 bar")
        waitFor("1124 of 2100 kcal eaten")
    }

    @Test
    fun aTimeThatIsNoTimeOfDayCannotBeSaved() {
        showDiary()
        open("Hummus")

        compose.onNode(hasText("Time (hh:mm)") and hasSetTextAction()).performTextReplacement("25:00")

        compose.onNode(hasText("Save") and hasAnyAncestor(isDialog())).assertIsNotEnabled()
    }

    @Test
    fun anotherDayOfTheWeekShowsWhenItIsTapped() {
        showDiary()
        // Today and the week's other days were asked for: the strip's bars need them.
        compose.waitUntil(timeoutMillis = 10_000) { backend.requests.count { it.startsWith("GET /api/diary/") } >= 7 }

        compose.onNodeWithText("16").performClick()

        waitFor("Mon 16 Nov")
        waitFor("953 of 2100 kcal eaten")
        // Thursday has nothing logged: the day says so.
        compose.onNodeWithText("19").performClick()
        waitFor("Nothing logged on this day yet.")
        waitFor("2100")
    }

    @Test
    fun logFoodOpensTheLogFoodScreenAndGoingBackAsksForTheDayAgain() {
        showDiary()
        val asked = backend.requests.count { it == "GET /api/diary/${FakeBackend.TODAY}" }

        compose.onNodeWithText("Log food").performClick()
        waitFor("Search foods, products and recipes")

        // A food saved there without an answer in time may be logged all the same (issue 437): the diary shows what the server has.
        compose.onNodeWithContentDescription("Close").performClick()

        compose.waitUntil(timeoutMillis = 10_000) { backend.requests.count { it == "GET /api/diary/${FakeBackend.TODAY}" } > asked }
        waitFor("Skyr, plain")
    }
}
