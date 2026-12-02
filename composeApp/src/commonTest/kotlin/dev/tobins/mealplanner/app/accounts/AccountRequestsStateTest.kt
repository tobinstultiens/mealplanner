package dev.tobins.mealplanner.app.accounts

import dev.tobins.mealplanner.api.AccountRequest
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.ServerSettings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.ui.Load
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.ResponseException
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the owner's Requests card loads, sends and shows while that runs or fails, without drawing it. */
@OptIn(ExperimentalCoroutinesApi::class)
class AccountRequestsStateTest {
    private fun request(username: String, displayName: String) =
        AccountRequest(username, displayName, "$username@example.org", "2026-11-20T10:00:00Z", "2026-12-04T10:00:00Z")

    private val zoe = request("zoe", "Zoe")
    private val max = request("max", "Max")

    /** Decisions as the server makes them after 100 ms: a request decided on is no longer waiting. Each call is remembered by its name. */
    private class FakeDecisions(var waiting: List<AccountRequest>) {
        val asked = mutableListOf<String>()
        val failing = mutableMapOf<String, Exception>()

        /** The calls, by name, that are made but answered after the client's limit, which fails them as it does on every platform. */
        val tooLate = mutableSetOf<String>()

        private suspend fun call(name: String, answer: () -> Unit = {}): List<AccountRequest> {
            asked += name
            delay(100)
            failing[name]?.let { throw it }
            answer()
            if (name in tooLate) throw HttpRequestTimeoutException("http://server/$name", 30_000)
            return waiting
        }

        fun decisions() = AccountDecisions(
            waiting = { call("waiting") },
            approve = { user -> call("approve $user") { waiting = waiting.filter { it.username != user } } },
            reject = { user -> call("reject $user") { waiting = waiting.filter { it.username != user } } },
        )
    }

    /** What a failed call throws when the server answers [status]: a made-up answer of a made-up server. */
    private suspend fun refusal(status: HttpStatusCode): Exception {
        val engine = MockEngine { respond("""{"error":"Not found"}""", status, headersOf(HttpHeaders.ContentType, "application/json")) }
        val api = ApiClient(ServerSettings("http://localhost"), engine = engine)
        return try {
            api.approveRequest("zoe")
            error("the made-up server answered")
        } catch (e: ResponseException) {
            e
        } finally {
            api.close()
        }
    }

    private class Card(val state: AccountRequestsState, val said: MutableList<String>)

    /** A card whose [say] shows each sentence for 4 seconds, as a snackbar does. */
    private fun TestScope.card(server: FakeDecisions): Card {
        val said = mutableListOf<String>()
        return Card(AccountRequestsState(server.decisions(), this, { Strings.English }) { said += it; delay(4000) }, said)
    }

    private val Card.waiting get() = (state.requests as Load.Ready).value

    @Test
    fun theRequestsThatWaitLoadBehindTheSpinner() = runTest {
        val server = FakeDecisions(listOf(zoe, max))
        val card = card(server)
        assertEquals(Load.Loading, card.state.requests)

        card.state.refresh()

        assertEquals(listOf(zoe, max), card.waiting)
        assertEquals(listOf("waiting"), server.asked)
    }

    @Test
    fun requestsThatCannotBeAskedForAreShownAsFailedAndAskedForAgainOnRetry() = runTest {
        val server = FakeDecisions(listOf(zoe)).apply { failing["waiting"] = IOException("Unable to resolve host") }
        val card = card(server)
        card.state.refresh()
        assertTrue(card.state.requests is Load.Failed)

        server.failing.clear()
        card.state.retry()
        runCurrent()
        assertEquals(Load.Loading, card.state.requests)
        advanceUntilIdle()

        assertEquals(listOf(zoe), card.waiting)
    }

    @Test
    fun approvingShowsTheRequestsStillWaitingAndSaysWhoCanLogInWhileTheButtonsWaitOnlyForTheCall() = runTest {
        val server = FakeDecisions(listOf(zoe, max))
        val card = card(server)
        card.state.refresh()

        card.state.approve(zoe)
        assertEquals("zoe", card.state.deciding)
        advanceTimeBy(150)

        assertEquals(listOf(max), card.waiting)
        assertNull(card.state.deciding, "the buttons are usable again while the sentence shows")
        assertEquals(listOf("Zoe can log in now."), card.said)
        advanceUntilIdle()
        assertEquals(listOf("waiting", "approve zoe"), server.asked)
    }

    @Test
    fun rejectingShowsTheRequestsStillWaitingAndSaysSo() = runTest {
        val server = FakeDecisions(listOf(zoe, max))
        val card = card(server)
        card.state.refresh()

        card.state.reject(max)
        advanceUntilIdle()

        assertEquals(listOf(zoe), card.waiting)
        assertEquals(listOf("The request of Max is rejected."), card.said)
        assertEquals(listOf("waiting", "reject max"), server.asked)
    }

    @Test
    fun aRequestThatWentMeanwhileSaysSoAndTheListIsAskedForAgain() = runTest {
        val server = FakeDecisions(listOf(max))
        val card = card(server)
        card.state.refresh()
        server.failing["approve zoe"] = refusal(HttpStatusCode.NotFound)

        card.state.approve(zoe)
        advanceUntilIdle()

        assertEquals("This request no longer waits; the list is up to date again.", card.state.error)
        assertEquals(listOf("waiting", "approve zoe", "waiting"), server.asked)
        assertEquals(listOf(max), card.waiting)
        assertTrue(card.said.isEmpty())
    }

    @Test
    fun aDecisionThatFailedOtherwiseSaysWhyKeepsTheListAndIsForgottenByTheNextOne() = runTest {
        val server = FakeDecisions(listOf(zoe, max)).apply { failing["approve zoe"] = AppError("The login server is busy") }
        val card = card(server)
        card.state.refresh()

        card.state.approve(zoe)
        advanceUntilIdle()

        assertEquals("Could not decide: The login server is busy.", card.state.error)
        assertEquals(listOf(zoe, max), card.waiting)
        assertNull(card.state.deciding)
        assertEquals(listOf("waiting", "approve zoe"), server.asked, "the list is not asked for again")

        server.failing.clear()
        card.state.approve(zoe)
        assertNull(card.state.error)
        advanceUntilIdle()
        assertEquals(listOf(max), card.waiting)
    }

    @Test
    fun aDirectoryThatCannotBeReachedLeavesTheRequestWaitingAndSaysToTryLater() = runTest {
        val server = FakeDecisions(listOf(zoe)).apply { failing["reject zoe"] = refusal(HttpStatusCode.ServiceUnavailable) }
        val card = card(server)
        card.state.refresh()

        card.state.reject(zoe)
        advanceUntilIdle()

        assertEquals("The login server's accounts cannot be reached just now; the request stays. Try again later.", card.state.error)
        assertEquals(listOf(zoe), card.waiting)
        assertEquals(listOf("waiting", "reject zoe"), server.asked)
    }

    @Test
    fun aDecisionTheServerMadeWithoutAnAnswerInTimeShowsTheRequestsThatWaitAndSaysSo() = runTest {
        val server = FakeDecisions(listOf(zoe, max))
        val card = card(server)
        card.state.refresh()
        server.asked.clear()
        // The server approves Zoe, but answers after the app's 30 seconds (issue 437).
        server.tooLate += "approve zoe"

        card.state.approve(zoe)
        advanceUntilIdle()

        assertEquals(listOf("approve zoe", "waiting", "waiting"), server.asked)
        assertEquals(listOf(max), card.waiting, "the requests as the server has them")
        assertEquals(listOf("No answer from the server. This page shows what is saved now."), card.said)
        assertNull(card.state.error, "no line that it could not be decided")
    }
}
