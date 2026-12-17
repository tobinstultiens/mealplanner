package dev.tobins.mealplanner.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * The waits of one browser test that draws real Compose content. These tests wait for a real browser to draw, so the
 * 2 seconds Mocha gives a test are not kept (`karma.config.d/mocha-timeout.js` sets 20): that limit ends a hung test,
 * it does not measure speed. A test never waits a fixed time: it waits for what the next step needs ([awaitThat]),
 * all steps together under one [budget] well inside Mocha's limit, and the failure says which condition did not come.
 * A step that is done does not wait, so a fast page takes milliseconds and a slow one is bounded.
 *
 * Make one per test, as its first line, and wait with it: `val deadline = TestDeadline()`, then
 * `deadline.awaitThat("the dialog's content") { dialogComposed }`.
 */
internal class TestDeadline(private val budget: Duration = 10.seconds) {
    private val started = TimeSource.Monotonic.markNow()

    /**
     * Waits in real time (`runTest` skips the delays of its own scope) until [condition] holds, and fails saying
     * which [what] did not come within the budget.
     */
    suspend fun awaitThat(what: String, condition: () -> Boolean) {
        val arrived = withContext(Dispatchers.Default) {
            while (!condition() && started.elapsedNow() < budget) delay(10)
            condition()
        }
        assertTrue(arrived, "$what did not come within $budget of the test's start (in ${browserName()})")
    }
}

/**
 * The browser's own name. A browser test that is too slow says which browser it was: CI's second test step once ran
 * the runner's Chrome instead of the pinned one, and nothing in the log said so but the version in a test's name
 * (issue 663).
 */
@JsFun("() => navigator.userAgent")
private external fun browserName(): String
