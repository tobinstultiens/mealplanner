package dev.tobins.mealplanner.app.accounts

import dev.tobins.mealplanner.Health
import dev.tobins.mealplanner.app.ServerSettings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.failureSentence
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the settings' "Test connection" does and shows while that runs or fails, without drawing it. */
@OptIn(ExperimentalCoroutinesApi::class)
class ConnectionCheckTest {
    private val address = ServerSettings("https://meals.example.org")

    /** A server that answers after 100 ms, or fails with [failure], and knows whether it was closed. */
    private class FakeServer(val failure: Exception? = null) : ConnectionServer {
        var closed = false

        override suspend fun health(): Health {
            delay(100)
            failure?.let { throw it }
            return Health("ok", "2.7.1")
        }

        override fun close() {
            closed = true
        }
    }

    @Test
    fun aServerThatAnswersIsSaidToBeConnectedWithItsVersionAndTheConnectionIsClosed() = runTest {
        val server = FakeServer()
        val opened = mutableListOf<ServerSettings>()
        val check = ConnectionCheck({ opened += it; server }, this, { Strings.English })
        assertNull(check.result)

        check.test(address)
        assertTrue(check.testing)
        runCurrent()
        assertTrue(check.testing, "the server has not answered yet")
        advanceUntilIdle()

        assertFalse(check.testing)
        assertTrue(check.result!!.ok)
        assertEquals("Connected to server 2.7.1.", check.result!!.text)
        assertEquals(listOf(address), opened, "the address typed is the one asked")
        assertTrue(server.closed)
    }

    @Test
    fun aServerThatCannotBeReachedIsSaidSoAndTheConnectionIsClosed() = runTest {
        val server = FakeServer(AppError("No route to the server"))
        val check = ConnectionCheck({ server }, this, { Strings.English })

        check.test(address)
        advanceUntilIdle()

        assertFalse(check.result!!.ok)
        assertEquals(failureSentence(Load.Failed("No route to the server")), check.result!!.text)
        assertFalse(check.testing)
        assertTrue(server.closed)
    }

    @Test
    fun anAddressThatIsChangedForgetsWhatTheLastTestFound() = runTest {
        val check = ConnectionCheck({ FakeServer() }, this, { Strings.English })
        check.test(address)
        advanceUntilIdle()

        check.forget()

        assertNull(check.result)
    }

    @Test
    fun leavingTheScreenDuringATestClosesTheConnectionAndStopsWaiting() = runTest {
        val server = FakeServer()
        val screenScope = CoroutineScope(coroutineContext + Job())
        val check = ConnectionCheck({ server }, screenScope, { Strings.English })

        check.test(address)
        runCurrent()
        screenScope.cancel()
        advanceUntilIdle()

        assertTrue(server.closed)
        assertFalse(check.testing)
        assertNull(check.result)
    }
}
