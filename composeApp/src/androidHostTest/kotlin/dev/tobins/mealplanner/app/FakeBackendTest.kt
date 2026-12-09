package dev.tobins.mealplanner.app

import java.net.HttpURLConnection
import java.net.URI
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The fake backend records each call on its server thread while a screen's test reads the record on its own, polling
 * it in `compose.waitUntil` or asserting on it (issue 405). Reading must never fail because a call comes in meanwhile.
 */
class FakeBackendTest {
    /** Enough calls that, with a list that fails on a change during a read, one lands in the middle of a read. */
    private val calls = 2_000

    @Test
    fun aTestReadsTheRecordedCallsWhileTheServerRecordsMore() {
        FakeBackend().use { backend ->
            val weighing = "/api/weights/${FakeBackend.TODAY}"
            var failure: Throwable? = null
            val sender = thread {
                try {
                    repeat(calls) { backend.delete(weighing) }
                } catch (e: Throwable) {
                    failure = e
                }
            }
            while (sender.isAlive) {
                // As the screens' tests read them: a filter, a search, a count.
                backend.changes.filter { it.startsWith("DELETE /api/weights") }
                backend.requests.any { it.endsWith("/never-asked") }
                backend.answered.count { it.startsWith("DELETE") }
            }
            sender.join()
            failure?.let { throw it }
            assertEquals(calls, backend.changes.count { it.startsWith("DELETE $weighing") })
            assertEquals(calls, backend.requests.size)
        }
    }

    /**
     * Sends one call and waits for its answer, as the app's client does. Each on a connection of its own: kept alive, a
     * connection to this server takes about 40 ms a call (the network waiting for an acknowledgement), and the calls
     * would take over a minute.
     */
    private fun FakeBackend.delete(path: String) {
        val connection = URI(settings.url + path).toURL().openConnection() as HttpURLConnection
        connection.requestMethod = "DELETE"
        connection.setRequestProperty("Connection", "close")
        check(connection.responseCode == 200) { "DELETE $path answered ${connection.responseCode}" }
        connection.inputStream.use { it.readBytes() }
    }
}
