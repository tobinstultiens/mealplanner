package dev.tobins.mealplanner.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A screen's changes on their way to the server, one at a time in the order the person made them (issues 399 and
 * 401): one made while another runs waits its turn and is sent once that one has ended, so the screen's controls stay
 * usable and [busy] only shows that a change is on its way. A screen's state class holds one and runs every change
 * through [inTurn]; see `docs/architecture.md`, "A screen's state class".
 *
 * The [scope] it runs in outlives the screen ([ChangeQueues]): a change still waiting its turn when the person leaves is
 * sent all the same (issue 433). When Android makes the activity again, [release] drops the changes waiting their turn,
 * which the screen hands to the one made again, and lets the one that runs end ([running]).
 */
internal class ChangeQueue(private val scope: CoroutineScope) {
    /** How many changes were made and have not ended: the one running and those waiting their turn. */
    private var unfinished by mutableIntStateOf(0)

    /** True while a change runs or waits its turn; the screen shows that one is on its way. */
    val busy: Boolean get() = unfinished > 0

    /** Held by the change that runs; the others wait for it in the order they were made. */
    private val saving = Mutex()

    /** The changes made that wait their turn. */
    private val waiting = mutableListOf<Job>()

    /** The change that runs, until it has ended: a screen made again sends nothing before it has ([release]). */
    var running: Job? = null
        private set

    /**
     * Runs [block] once the changes made before it have ended, in the queue's own [scope]: a dialog that closes when its
     * change went through ends its own coroutine, and what follows the change must still run. It starts at once, not
     * dispatched, so its place in the line is the moment it was made. [block] catches what the server throws, as a
     * failure here would end the scope.
     */
    fun <T> inTurn(block: suspend () -> T): Deferred<T> {
        unfinished++
        return scope.async(start = CoroutineStart.UNDISPATCHED) {
            val change = coroutineContext.job
            waiting += change
            try {
                saving.withLock {
                    waiting -= change
                    running = change
                    block()
                }
            } finally {
                waiting -= change
                if (running === change) running = null
                unfinished--
            }
        }
    }

    /**
     * Drops the changes waiting their turn and lets the one that runs end, as Android makes the activity again: the screen
     * hands the waiting ones to the screen made again, which sends them after [running]. The one that runs has reached the
     * server, or is about to, and its client finishes what it was sending though it is closed.
     */
    fun release() {
        waiting.toList().forEach { it.cancel() }
    }

    /**
     * Runs [block] in the caller's coroutine once the changes made before it have ended, holding back those made after it
     * until it has ended too; it is no change, so [busy] does not show it. A screen made again while the changes of the
     * one before are on their way asks for what it shows this way, so that it shows them and its own changes build on them.
     */
    suspend fun <T> afterThoseMade(block: suspend () -> T): T = saving.withLock { block() }
}

/**
 * Every screen's [ChangeQueue], by the screen's key (`plan`, `recipe:4`), in a scope that outlives the screens: a change
 * still waiting its turn when the person leaves a screen is sent all the same, and the screen opened again takes its turn
 * behind it (issue 433). The app makes one with every client and [close]s it with that client, so nothing one login made
 * is sent after it.
 */
internal class ChangeQueues(parent: CoroutineScope) {
    /** Not ended with the app's scope: as Android makes the activity again, the change that runs ends first ([release]). */
    private val scope = CoroutineScope(parent.coroutineContext.minusKey(Job) + SupervisorJob())
    private val queues = mutableMapOf<String, ChangeQueue>()

    /** The queue of the screen [key]; the same one each time the screen is opened. */
    fun of(key: String): ChangeQueue = queues.getOrPut(key) { ChangeQueue(scope) }

    /** As Android makes the activity again: every queue drops what waits its turn and lets what runs end ([ChangeQueue.release]). */
    fun release() = queues.values.forEach { it.release() }

    /** Ends what is still on its way, as the client changes (another login, another server). */
    fun close() = scope.cancel()
}

/** The queues the app provides; null where a screen is shown on its own (tests), whose changes then end with it. */
internal val LocalChangeQueues = compositionLocalOf<ChangeQueues?> { null }

/** The [ChangeQueue] of the screen [key]: the app's ([LocalChangeQueues]), or one in the screen's own scope when there is none. */
@Composable
internal fun rememberChangeQueue(key: String): ChangeQueue {
    val queues = LocalChangeQueues.current
    val scope = rememberCoroutineScope()
    return remember(queues, key) { queues?.of(key) ?: ChangeQueue(scope) }
}
