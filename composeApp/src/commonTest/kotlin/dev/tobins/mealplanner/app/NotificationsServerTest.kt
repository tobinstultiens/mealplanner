package dev.tobins.mealplanner.app

import dev.tobins.mealplanner.api.NotificationFacts
import dev.tobins.mealplanner.api.WeighInDue
import dev.tobins.mealplanner.app.accounts.Login
import dev.tobins.mealplanner.app.accounts.LoginExchange
import dev.tobins.mealplanner.app.accounts.Session
import dev.tobins.mealplanner.app.accounts.saveSession
import dev.tobins.mealplanner.app.accounts.session
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the background check of the notifications asks of the server and does with the answer, with a server that answers what a test says. */
class NotificationsServerTest {
    private val facts = NotificationFacts(date = "2026-11-21", weighIn = WeighInDue("2026-11-12", 9))
    private val url = "https://meals.example.org"

    /** A server that answers [answer] or throws it, remembers that it was asked and whether it was closed. */
    private class FakeServer(val answer: () -> NotificationFacts) : DueServer {
        var asked = 0
        var closed = false

        override suspend fun due(): NotificationFacts {
            asked++
            return answer()
        }

        override fun close() {
            closed = true
        }
    }

    /** An exchange that renews nothing: the made-up provider is never reached, and a test that asks it fails. */
    private fun TestScope.logins(storage: SettingsStorage) =
        LoginExchange(storage, backgroundScope, Login(storage, HttpClient(MockEngine { error("the provider must not be asked") })))

    private fun storageWith(session: Session?) = MemorySettingsStorage().apply { session?.let { saveSession(it) } }

    @Test
    fun aLoggedOutAppOpensNoServer() = runTest {
        var opened = 0

        val answer = askWhatIsDue(storageWith(null), logins(storageWith(null)), url) { _, _ -> opened++; FakeServer { facts } }

        assertNull(answer)
        assertEquals(0, opened)
    }

    @Test
    fun theAnswerIsWhatTheServerSaysAndTheServerIsClosedAfterwards() = runTest {
        val storage = storageWith(Session("access", "refresh", Long.MAX_VALUE))
        val server = FakeServer { facts }
        var openedWith: Session? = null

        val answer = askWhatIsDue(storage, logins(storage), url) { session, _ -> openedWith = session; server }

        assertEquals(facts, answer)
        assertEquals(Session("access", "refresh", Long.MAX_VALUE), openedWith, "the stored login is the one asked with")
        assertEquals(1, server.asked)
        assertTrue(server.closed)
    }

    @Test
    fun noAnswerTellsNothingAndTheServerIsClosedAllTheSame() = runTest {
        val storage = storageWith(Session("access", "refresh", Long.MAX_VALUE))
        val server = FakeServer { throw IOException("Unable to resolve host") }

        assertNull(askWhatIsDue(storage, logins(storage), url) { _, _ -> server })

        assertTrue(server.closed)
        assertEquals(Session("access", "refresh", Long.MAX_VALUE), storage.session(), "a failure ends no session")
    }

    @Test
    fun aCancelledCheckIsNotSwallowedAndTheServerIsClosed() = runTest {
        val storage = storageWith(Session("access", "refresh", Long.MAX_VALUE))
        val server = FakeServer { throw CancellationException("cancelled") }

        assertFailsWith<CancellationException> { askWhatIsDue(storage, logins(storage), url) { _, _ -> server } }

        assertTrue(server.closed)
    }

    @Test
    fun anAnswerForASessionThatChangedWhileAskingIsDropped() = runTest {
        val storage = storageWith(Session("access", "refresh", Long.MAX_VALUE))
        val server = FakeServer { facts.also { storage.saveSession(Session("someone-else", "theirs", Long.MAX_VALUE)) } }

        assertNull(askWhatIsDue(storage, logins(storage), url) { _, _ -> server })

        assertTrue(server.closed)
    }
}
