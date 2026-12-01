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
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A screen's changes on their way to the server, one at a time in the order the person made them (issues 399 and
 * 401): one made while another runs waits its turn and is sent once that one has ended, so the screen's controls stay
 * usable and [busy] only shows that a change is on its way. A screen's state class holds one and runs every change
 * through [inTurn], or through [alongside] where its changes are sent at once (Today); see `docs/architecture.md`, "A
 * screen's state class".
 *
 * The [scope] it runs in outlives the screen ([ChangeQueues]): a change made when the person leaves is sent all the same
 * (issue 433). When Android makes the activity again ([release]), the change in flight ends on the client that is going,
 * which finishes a request in flight though it is closed, and the queue made again in the activity made again waits for
 * it, the [earlier] changes, before it runs any of its own or loads ([afterThoseMade]): it then shows what the server has
 * once they are answered. A change that starts its request after that fails on the closed client (issue 457), unless the
 * screen hands it to the one made again (the Plan's taps, [inTurn] `handedOn`): those are dropped here, and sent there.
 */
internal class ChangeQueue(
    private val scope: CoroutineScope,
    /** What the queue of the activity before still had on its way when this one was made ([release]). */
    private val earlier: List<Job> = emptyList(),
) {
    /** How many changes were made and have not ended: the one running (or the wait for the [earlier] ones) and those waiting their turn. */
    private var unfinished by mutableIntStateOf(0)

    /** True while a change runs or waits its turn; the screen shows that one is on its way. */
    val busy: Boolean get() = unfinished > 0

    /** Held by the change that runs; the others wait for it in the order they were made. */
    private val saving = Mutex()

    /** The changes made that have not ended, and of those the ones that wait their turn and the ones run [alongside]. */
    private val made = mutableListOf<Job>()
    private val waiting = mutableListOf<Job>()
    private val beside = mutableListOf<Job>()

    /** Of those waiting their turn, the ones the screen hands to the screen made again as Android makes the activity again. */
    private val handedOn = mutableListOf<Job>()

    init {
        // The first turn waits for what the queue before had on its way: every change made here waits its turn behind it,
        // so one waiting is never taken for one that runs.
        if (earlier.any { it.isActive }) inTurn { earlier.joinAll() }
    }

    /**
     * Runs [block] once the changes made before it have ended, in the queue's own [scope]: a dialog that closes when its
     * change went through ends its own coroutine, and what follows the change must still run. It starts at once, not
     * dispatched, so its place in the line is the moment it was made. [block] catches what the server throws, as a
     * failure here would end the scope. One [handedOn] is dropped by [release] while it waits its turn, as the screen
     * made again sends it; any other runs its turn on the client that is going, where a request it starts then fails.
     */
    fun <T> inTurn(handedOn: Boolean = false, block: suspend () -> T): Deferred<T> = track { change ->
        waiting += change
        if (handedOn) this.handedOn += change
        saving.withLock {
            waiting -= change
            this.handedOn -= change
            block()
        }
    }

    /**
     * Runs [block] at once, beside the changes in turn, in the queue's own [scope], so that leaving the screen or a turn of
     * the phone does not end it: for a screen whose changes were always sent the moment they were made (Today). Its request
     * is in flight from the tap on, so a turn lets it finish. [block] catches what the server throws.
     */
    fun alongside(block: suspend () -> Unit): Job = track { change ->
        beside += change
        block()
    }

    /** Runs [change] in the [scope] at once, counted in [busy] and kept among what was [made] until it ends. */
    private fun <T> track(change: suspend (Job) -> T): Deferred<T> {
        unfinished++
        return scope.async(start = CoroutineStart.UNDISPATCHED) {
            val job = coroutineContext.job
            made += job
            try {
                change(job)
            } finally {
                made -= job
                waiting -= job
                handedOn -= job
                beside -= job
                unfinished--
            }
        }
    }

    /**
     * As Android makes the activity again: what was made here and has not ended is given to the queue made again, which
     * waits for it ([earlier]). A request already in flight is finished by the client that is going though it is closed; a
     * change still waiting its turn starts its request on that closed client and fails (issue 457), unless the screen hands
     * it on ([inTurn] `handedOn`), which drops it here: the screen made again sends it.
     */
    fun release(): List<Job> {
        handedOn.toList().forEach { it.cancel() }
        return made.toList()
    }

    /**
     * Runs [block] in the caller's coroutine once the changes made before it have ended, the [earlier] ones and those run
     * [alongside] too, holding back those made after it until it has ended; it is no change, so [busy] does not show it. A
     * screen made again while the changes of the one before are on their way asks for what it shows this way, so that it
     * shows them and its own changes build on them.
     */
    suspend fun <T> afterThoseMade(block: suspend () -> T): T {
        val before = beside.toList()
        return saving.withLock {
            before.joinAll()
            block()
        }
    }
}

/**
 * Every screen's [ChangeQueue], by the screen's key (`plan`, `recipe:4`, `today`), in a scope that outlives the screens:
 * a change made when the person leaves a screen is sent all the same, and the screen opened again takes its turn behind
 * it (issue 433). The app makes one with every client and [close]s it with that client, so nothing one login made is sent
 * after it; as Android makes the activity again it [release]s it instead, and the queues made again wait for what was on
 * its way.
 */
internal class ChangeQueues(parent: CoroutineScope) {
    /** Not ended with the app's scope: as Android makes the activity again, what is on its way ends first ([release]). */
    private val scope = CoroutineScope(parent.coroutineContext.minusKey(Job) + SupervisorJob())
    private val queues = mutableMapOf<String, ChangeQueue>()

    /**
     * The queue of the screen [key], the same one each time the screen is opened; the first one after the activity was made
     * again waits for what the one before had on its way.
     */
    fun of(key: String): ChangeQueue = queues.getOrPut(key) { ChangeQueue(scope, carried.remove(key).orEmpty()) }

    /** As Android makes the activity again: what every queue has on its way ends, and is kept for the queues made again. */
    fun release() {
        for ((key, queue) in queues) carried[key] = queue.release()
    }

    /** Ends what is still on its way, as the client changes (another login, another server). */
    fun close() = scope.cancel()

    companion object {
        /**
         * What the queues had on its way as Android made the activity again, by screen, for the queues made again to wait
         * for. Only waited for, never sent: a login after it gains nothing from it.
         */
        private val carried = mutableMapOf<String, List<Job>>()
    }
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
