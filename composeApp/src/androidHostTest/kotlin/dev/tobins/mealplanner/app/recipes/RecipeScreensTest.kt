package dev.tobins.mealplanner.app.recipes

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.RefreshNoticeTag
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.ChangeQueues
import dev.tobins.mealplanner.app.ui.LocalChangeQueues
import io.ktor.client.engine.okhttp.OkHttp
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.assertEquals
import okhttp3.Interceptor
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The recipe page's changes against a server that stops answering for a while (issue 401), as the emulator checks stop
 * it: every change tapped meanwhile is sent once the one before it has ended, in the order tapped, including one made
 * from a menu that closes at once, and one whose answer never came is followed by asking for the recipe again. The page
 * of issue 535 took them over from the recipe screen of before.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class RecipeScreensTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val backend = FakeBackend()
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
            CompositionLocalProvider(LocalStrings provides Strings.English) { RecipePageScreen(api, id, null, onBack = {}, onEdit = {}, onOpen = {}, onDeleted = {}) }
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

    private fun ratingsSent() = backend.changes.filter { it.startsWith("PUT /api/recipes/4/rating") }

    private fun rate(stars: Int) = compose.onNodeWithContentDescription("Rate $stars stars").performScrollTo().performClick()

    /** Waits for the page with its stars, which one of my recipes has. */
    private fun waitForStars() =
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithContentDescription("Rate 5 stars").fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun theChangesTappedWhileTheServerIsStoppedAreAllSentInTheOrderTapped() {
        show(4)
        waitForStars()
        val stopped = stopServer()

        rate(4)
        rate(3)
        rate(2)
        release(stopped)

        compose.waitUntil(timeoutMillis = 10_000) { ratingsSent().size == 3 }
        assertEquals(
            listOf("""PUT /api/recipes/4/rating {"rating":4}""", """PUT /api/recipes/4/rating {"rating":3}""", """PUT /api/recipes/4/rating {"rating":2}"""),
            ratingsSent(),
        )
    }

    @Test
    fun aDeletionChosenFromTheMenuWhileTheServerIsStoppedIsSentAfterTheRatingBeforeIt() {
        show(3)
        waitForStars()
        val stopped = stopServer()

        // The menu closes as its choice is made; the rating tapped before it is still on its way.
        rate(4)
        compose.onNodeWithContentDescription("More for this recipe").performClick()
        compose.onNodeWithText("Delete").performClick()
        release(stopped)

        compose.waitUntil(timeoutMillis = 10_000) { backend.changes.any { it.startsWith("POST /api/recipes/3/delete") } }
        assertEquals(
            listOf("PUT rating", "POST delete"),
            backend.changes.filter { "/api/recipes/3/" in it }.map { it.substringBefore(' ') + " " + it.substringAfter("/api/recipes/3/").substringBefore(' ') },
        )
    }

    @Test
    fun aRatingWhoseAnswerWasLostIsFollowedByAskingForTheRecipeAgainBeforeTheNextChange() {
        // The server keeps the first rating, but its answer is lost on the way, as when the app gives up waiting first.
        val lost = AtomicBoolean(false)
        val losing = OkHttp.create {
            addInterceptor(
                Interceptor { chain ->
                    val response = chain.proceed(chain.request())
                    if (chain.request().url.encodedPath.endsWith("/rating") && !lost.getAndSet(true)) {
                        response.close()
                        throw SocketTimeoutException("timeout")
                    }
                    response
                },
            )
        }
        show(4, ApiClient(backend.settings, engine = losing))
        waitForStars()
        val stopped = stopServer()

        rate(4)
        rate(3)
        release(stopped)

        waitFor("No answer from the server. This page shows what is saved now.")
        compose.waitUntil(timeoutMillis = 10_000) { ratingsSent().size == 2 }
        // The recipe is asked for twice (see changeFailure), and only then is the next change sent; the page asks for what
        // lies beside the recipe too, which is left out here.
        val asked = backend.requests.drop(backend.requests.indexOf("PUT /api/recipes/4/rating"))
            .filter { it == "GET /api/recipes/4" || it == "PUT /api/recipes/4/rating" }
        assertEquals(listOf("PUT /api/recipes/4/rating", "GET /api/recipes/4", "GET /api/recipes/4", "PUT /api/recipes/4/rating"), asked.take(4))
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
                if (open) RecipePageScreen(api, 4, null, onBack = { open = false }, onEdit = {}, onOpen = {}, onDeleted = {}) else Text("The list")
            }
        }
        waitForStars()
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
        // While offline, asking for the recipe fails; the first rating is made but its answer is lost.
        val offline = AtomicBoolean(false)
        val loseRating = AtomicBoolean(false)
        val flaky = OkHttp.create {
            addInterceptor(
                Interceptor { chain ->
                    val path = chain.request().url.encodedPath
                    if (offline.get() && chain.request().method == "GET" && path == "/api/recipes/4") throw IOException("Unable to resolve host")
                    val response = chain.proceed(chain.request())
                    if (path.endsWith("/rating") && loseRating.getAndSet(false)) {
                        response.close()
                        throw SocketTimeoutException("timeout")
                    }
                    response
                },
            )
        }
        show(4, ApiClient(backend.settings, engine = flaky))
        waitForStars()
        offline.set(true)
        loseRating.set(true)
        rate(2)
        waitFor("Could not refresh. Showing what was loaded before.")
        offline.set(false)

        // Retry asks again, and its answer is held up on the way back while a change made after it is answered first.
        val held = CountDownLatch(1).also { backend.recipeAnswer = it }
        val asked = backend.requests.count { it == "GET /api/recipes/4" }
        compose.onNodeWithText("Retry").performClick()
        compose.waitUntil(timeoutMillis = 10_000) { backend.requests.count { it == "GET /api/recipes/4" } > asked }
        // The page is scrolled to its end first, so that scrolling back to the star puts it at the top: lower, it sits
        // under the line that the refresh failed, which takes the tap.
        compose.onNodeWithText("Serve with rice or flatbread.").performScrollTo()
        rate(3)
        compose.waitUntil(timeoutMillis = 10_000) { ratingsSent().size == 2 }
        held.countDown()

        // The refresh succeeded: what is shown is the server's, though its answer, older than the change's, is not shown.
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithTag(RefreshNoticeTag).fetchSemanticsNodes().isEmpty() }
        // The page shows the three stars of the change: tapping them again clears the rating instead of setting it.
        rate(3)
        compose.waitUntil(timeoutMillis = 10_000) { ratingsSent().size == 3 }
        assertEquals("""PUT /api/recipes/4/rating {"rating":null}""", ratingsSent().last())
    }
}
