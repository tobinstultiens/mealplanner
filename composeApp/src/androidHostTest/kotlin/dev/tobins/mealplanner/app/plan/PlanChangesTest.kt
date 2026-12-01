package dev.tobins.mealplanner.app.plan

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.LocalRecreation
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.ChangeQueues
import dev.tobins.mealplanner.app.ui.LocalChangeQueues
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

/** The Plan's changes one after another (issue 399), against the fake backend on its Wednesday. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class PlanChangesTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val backend = FakeBackend()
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

    /** The meals marked, as `0/DINNER/status`, in the order the server answered them. */
    private fun marked() = backend.changes.filter { it.startsWith("PUT ") && it.contains("/status ") }
        .map { it.substringAfter("/meals/").substringBefore(" ") }

    @Test
    fun aMealMarkedWhileAnotherIsBeingSentIsSentAfterIt() {
        val answer = CountDownLatch(1)
        backend.statusAnswer = answer
        compose.setContent { CompositionLocalProvider(LocalStrings provides Strings.English) { PlanScreen(api, { _, _ -> }, {}, {}, {}) } }
        compose.waitForPlan()
        compose.openSwapMenu("Mon 16 Nov", "dinner")
        compose.onNodeWithText("Not eating this").performClick()
        assertTrue(backend.statusHeld.await(10, TimeUnit.SECONDS), "the first is on its way")
        assertTrue(compose.isSavingAChange(), "the line under the bar says a change is being saved")

        // The buttons stay usable while it is held: another meal's menu opens, and its tap is taken.
        compose.openSwapMenu("Tue 17 Nov", "lunch")
        compose.onNodeWithText("Not eating this").performClick()
        answer.countDown()

        compose.waitUntil(timeoutMillis = 10_000) { marked().size == 2 }
        assertEquals(listOf("0/DINNER/status", "1/LUNCH/status"), marked())
        compose.waitUntilPlanIsIdle()
    }

    @Test
    fun aMarkingStillWaitingItsTurnWhenThePhoneTurnsIsSentByThePlanMadeAgain() {
        val answer = CountDownLatch(1)
        backend.statusAnswer = answer
        val restoration = StateRestorationTester(compose)
        // Android makes the activity again, as when the phone turns: what the Plan had waiting goes to the one made again.
        restoration.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.English, LocalRecreation provides { true }) { PlanScreen(api, { _, _ -> }, {}, {}, {}) }
        }
        compose.waitForPlan()
        compose.openSwapMenu("Mon 16 Nov", "dinner")
        compose.onNodeWithText("Not eating this").performClick()
        assertTrue(backend.statusHeld.await(10, TimeUnit.SECONDS), "the first is on its way")
        compose.openSwapMenu("Tue 17 Nov", "lunch")
        compose.onNodeWithText("Not eating this").performClick()

        restoration.emulateSavedInstanceStateRestore()
        answer.countDown()

        // The first reached the server before its client went; the second, which waited, is sent by the Plan made again (issue 433).
        compose.waitUntil(timeoutMillis = 10_000) { marked().size == 2 }
        assertEquals(setOf("0/DINNER/status", "1/LUNCH/status"), marked().toSet())
        compose.waitUntilPlanIsIdle()
    }

    @Test
    fun aMarkingTappedJustBeforeLeavingThePlanIsSentOnce() {
        val answer = CountDownLatch(1)
        backend.statusAnswer = answer
        var shown by mutableStateOf(true)
        lateinit var queues: ChangeQueues
        // As the app has it: the Plan's changes in the app's queues, which outlive the Plan (issue 433).
        compose.setContent {
            val scope = rememberCoroutineScope()
            queues = remember { ChangeQueues(scope) }
            CompositionLocalProvider(LocalStrings provides Strings.English, LocalChangeQueues provides queues) {
                if (shown) PlanScreen(api, { _, _ -> }, {}, {}, {}) else Text("Another tab")
            }
        }
        compose.waitForPlan()
        compose.openSwapMenu("Mon 16 Nov", "dinner")
        compose.onNodeWithText("Not eating this").performClick()
        assertTrue(backend.statusHeld.await(10, TimeUnit.SECONDS), "it is on its way")
        shown = false
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText("Another tab").fetchSemanticsNodes().isNotEmpty() }
        answer.countDown()

        compose.waitUntil(timeoutMillis = 10_000) { !queues.of("plan").busy }
        assertEquals(listOf("0/DINNER/status"), marked())
    }
}
