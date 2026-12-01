package dev.tobins.mealplanner.app.recipes

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import dev.tobins.mealplanner.api.RecipeTopping
import dev.tobins.mealplanner.api.Routines
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.RefreshNoticeTag
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.plan.isSavingAChange
import dev.tobins.mealplanner.app.ui.ChangeQueues
import dev.tobins.mealplanner.app.ui.LocalChangeQueues
import io.ktor.client.engine.okhttp.OkHttp
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.Interceptor
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private val isSwitch = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)

/**
 * The recipe page's changes against a server that stops answering for a while (issue 401), as the emulator checks stop
 * it: every change tapped meanwhile is sent once the one before it has ended, in the order tapped, including those made
 * from a dialog or a menu that closes at once, and one whose answer never came is followed by asking for the recipe again.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class RecipeScreensTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val backend = FakeBackend(false, false, false, false)
    private val apis = mutableListOf<ApiClient>()

    @After
    fun tearDown() {
        backend.changesHeld?.countDown()
        apis.forEach { it.close() }
        backend.close()
    }

    private fun show(id: Long, api: ApiClient = ApiClient(backend.settings)) {
        apis += api
        compose.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.English) { RecipeDetailScreen(api, id, null, onBack = {}, onEdit = {}) }
        }
    }

    private fun waitFor(text: String) =
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    /** Stops the server: the changes from now on wait until [release]. */
    private fun stopServer() = CountDownLatch(1).also { backend.changesHeld = it }

    private fun release(stopped: CountDownLatch) {
        stopped.countDown()
        backend.changesHeld = null
    }

    private fun keepsSent() = backend.changes.filter { it.startsWith("PUT /api/recipes/4/keeps") }

    private fun chooseKeeps(button: String, choice: String) {
        compose.onNodeWithText(button).performScrollTo().performClick()
        compose.onNodeWithText(choice).performClick()
    }

    @Test
    fun theKeepingTimesTappedAfterThreeOtherChangesWhileTheServerIsStoppedAreAllSentInTheOrderTapped() {
        show(4)
        waitFor("In a box: 3 days")
        val stopped = stopServer()

        compose.onNodeWithContentDescription("Rate 4 stars").performScrollTo().performClick()
        compose.onNodeWithText("Breakfast").performScrollTo().performClick()
        compose.onAllNodes(isSwitch).onFirst().performScrollTo().performClick()
        chooseKeeps("In a box: 3 days", "2 days")
        chooseKeeps("Vacuum sealed: 6 days", "4 days")
        assertTrue(compose.isSavingAChange())
        release(stopped)

        compose.waitUntil(timeoutMillis = 10_000) { keepsSent().size == 2 }
        assertEquals(
            listOf("rating", "settings", "rotation", "keeps", "keeps"),
            backend.changes.filter { it.startsWith("PUT /api/recipes/4/") }.map { it.substringAfter("/api/recipes/4/").substringBefore(' ') },
        )
        assertEquals(listOf("""PUT /api/recipes/4/keeps {"days":2,"vacuumDays":6}""", """PUT /api/recipes/4/keeps {"days":2,"vacuumDays":4}"""), keepsSent())
        waitFor("In a box: 2 days")
        waitFor("Vacuum sealed: 4 days")
    }

    @Test
    fun aToppingSavedFromItsDialogAndThenARoutineWhileTheServerIsStoppedAreBothSent() {
        show(1)
        waitFor("Every day for breakfast")
        compose.onNodeWithText("Add a topping").performScrollTo().performClick()
        waitFor("Greek yoghurt")
        compose.onNodeWithText("Greek yoghurt").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("50")
        val stopped = stopServer()

        // The dialog closes with its Save; the routine is tapped while the topping is still on its way.
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithText("Every day for breakfast").performScrollTo().performClick()
        release(stopped)

        compose.waitUntil(timeoutMillis = 10_000) { backend.routines == Routines() && backend.toppings[1] == listOf(RecipeTopping(3, "Greek yoghurt", 50.0)) }
        val topping = backend.changes.indexOfFirst { it.startsWith("PUT /api/recipes/1/toppings") }
        assertTrue(topping >= 0 && topping < backend.changes.indexOfFirst { it.startsWith("PUT /api/routines") }, "the topping first: ${backend.changes}")
        waitFor("Greek yoghurt")
    }

    @Test
    fun aKeepingTimeWhoseAnswerWasLostIsAskedForAgainSoTheOneTappedAfterItKeepsIt() {
        // The server keeps the first change, but its answer is lost on the way, as when the app gives up waiting first.
        val lost = AtomicBoolean(false)
        val losing = OkHttp.create {
            addInterceptor(
                Interceptor { chain ->
                    val response = chain.proceed(chain.request())
                    if (chain.request().url.encodedPath.endsWith("/keeps") && !lost.getAndSet(true)) {
                        response.close()
                        throw SocketTimeoutException("timeout")
                    }
                    response
                },
            )
        }
        show(4, ApiClient(backend.settings, engine = losing))
        waitFor("In a box: 3 days")
        val stopped = stopServer()

        chooseKeeps("In a box: 3 days", "2 days")
        chooseKeeps("Vacuum sealed: 6 days", "4 days")
        release(stopped)

        waitFor("No answer from the server. This page shows what is saved now.")
        compose.waitUntil(timeoutMillis = 10_000) { keepsSent().size == 2 }
        assertEquals("""PUT /api/recipes/4/keeps {"days":2,"vacuumDays":4}""", keepsSent().last(), "the box's 2 days, which the server has, are kept")
        waitFor("In a box: 2 days")
        waitFor("Vacuum sealed: 4 days")
    }

    @Test
    fun aRatingTappedJustBeforeGoingBackWhileTheServerIsStoppedIsSentOnce() {
        val api = ApiClient(backend.settings).also { apis += it }
        var open by mutableStateOf(true)
        lateinit var queues: ChangeQueues
        // As the app has it: the page's changes in the app's queues, which outlive the page (issue 433).
        compose.setContent {
            val scope = rememberCoroutineScope()
            queues = remember { ChangeQueues(scope) }
            CompositionLocalProvider(LocalStrings provides Strings.English, LocalChangeQueues provides queues) {
                if (open) RecipeDetailScreen(api, 4, null, onBack = { open = false }, onEdit = {}) else Text("The list")
            }
        }
        waitFor("In a box: 3 days")
        val stopped = stopServer()

        compose.onNodeWithContentDescription("Rate 4 stars").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        waitFor("The list")
        release(stopped)

        compose.waitUntil(timeoutMillis = 10_000) { !queues.of("recipe:4").busy }
        assertEquals(listOf("PUT /api/recipes/4/rating"), backend.requests.filter { it.endsWith("/rating") })
    }

    @Test
    fun theLineThatTheRecipeCouldNotBeRefreshedGoesOnceALaterRefreshSucceeded() {
        // While offline, asking for the recipe fails; the first change of how long it keeps is made but its answer is lost.
        val offline = AtomicBoolean(false)
        val loseKeeps = AtomicBoolean(false)
        val flaky = OkHttp.create {
            addInterceptor(
                Interceptor { chain ->
                    val path = chain.request().url.encodedPath
                    if (offline.get() && chain.request().method == "GET" && path == "/api/recipes/4") throw IOException("Unable to resolve host")
                    val response = chain.proceed(chain.request())
                    if (path.endsWith("/keeps") && loseKeeps.getAndSet(false)) {
                        response.close()
                        throw SocketTimeoutException("timeout")
                    }
                    response
                },
            )
        }
        show(4, ApiClient(backend.settings, engine = flaky))
        waitFor("In a box: 3 days")
        offline.set(true)
        loseKeeps.set(true)
        chooseKeeps("In a box: 3 days", "2 days")
        waitFor("Could not refresh. Showing what was loaded before.")
        offline.set(false)

        // Retry asks again, and its answer is held up on the way back while a change made after it is answered first.
        val held = CountDownLatch(1).also { backend.recipeAnswer = it }
        val asked = backend.requests.count { it == "GET /api/recipes/4" }
        compose.onNodeWithText("Retry").performClick()
        compose.waitUntil(timeoutMillis = 10_000) { backend.requests.count { it == "GET /api/recipes/4" } > asked }
        val before = rotationSwitch()
        compose.onAllNodes(isSwitch).onFirst().performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 10_000) { rotationSwitch() != before }
        held.countDown()

        // The refresh succeeded: what is shown is the server's, though its answer, older than the change's, is not shown.
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithTag(RefreshNoticeTag).fetchSemanticsNodes().isEmpty() }
        assertTrue(rotationSwitch() != before, "the change's answer stays")
    }

    /** Whether the switch "In my rotation" is on, as the page shows it. */
    private fun rotationSwitch() = compose.onAllNodes(isSwitch).onFirst().fetchSemanticsNode().config[SemanticsProperties.ToggleableState]
}
