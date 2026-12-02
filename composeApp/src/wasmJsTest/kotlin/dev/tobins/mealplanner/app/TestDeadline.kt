package dev.tobins.mealplanner.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/**
 * The waits of one browser test that draws real Compose content. The browser tests stop a test after 2 seconds
 * (Mocha's default, which this build does not change), and that stop names nothing, so a test never waits a fixed
 * time: it waits for what the next step needs ([awaitThat]), all steps together under one [budget] well inside the
 * 2 seconds, and the failure says which condition did not come. A step that is done does not wait, so a fast page
 * takes milliseconds and a slow one is bounded.
 *
 * Make one per test, as its first line, and wait with it: `val deadline = TestDeadline()`, then
 * `deadline.awaitThat("the dialog's content") { dialogComposed }`.
 */
internal class TestDeadline(private val budget: Duration = 1500.milliseconds) {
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
        assertTrue(arrived, "$what did not come within $budget of the test's start")
    }
}
