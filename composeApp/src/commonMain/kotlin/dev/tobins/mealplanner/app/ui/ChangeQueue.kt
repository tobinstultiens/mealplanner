package dev.tobins.mealplanner.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A screen's changes on their way to the server, one at a time in the order the person made them (issues 399 and
 * 401): one made while another runs waits its turn and is sent once that one has ended, so the screen's controls stay
 * usable and [busy] only shows that a change is on its way. A screen's state class holds one and runs every change
 * through [inTurn]; see `docs/architecture.md`, "A screen's state class".
 */
internal class ChangeQueue(private val scope: CoroutineScope) {
    /** How many changes were made and have not ended: the one running and those waiting their turn. */
    private var unfinished by mutableIntStateOf(0)

    /** True while a change runs or waits its turn; the screen shows that one is on its way. */
    val busy: Boolean get() = unfinished > 0

    /** Held by the change that runs; the others wait for it in the order they were made. */
    private val saving = Mutex()

    /**
     * Runs [block] once the changes made before it have ended, in the state's own [scope]: a dialog that closes when its
     * change went through ends its own coroutine, and what follows the change must still run. It starts at once, not
     * dispatched, so its place in the line is the moment it was made. [block] catches what the server throws, as a
     * failure here would end the scope.
     */
    fun <T> inTurn(block: suspend () -> T): Deferred<T> {
        unfinished++
        return scope.async(start = CoroutineStart.UNDISPATCHED) {
            try {
                saving.withLock { block() }
            } finally {
                unfinished--
            }
        }
    }
}
