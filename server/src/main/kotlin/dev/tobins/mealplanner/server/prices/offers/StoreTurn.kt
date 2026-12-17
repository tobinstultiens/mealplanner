package dev.tobins.mealplanner.server.prices.offers

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlin.time.toKotlinDuration

/**
 * One store's turn (issue 687): every call the server makes to the store for its products waits here, whoever asks, so
 * that the store never gets two of them at once and gets [pause] after the end of each before the next one starts.
 *
 * Who goes next is chosen when the pause is over, from the calls waiting then: a person's (a label lookup, a comparison
 * someone looks at) before a background run's ([Background]: the weekly price lookup), each kind in the order it came.
 * Choosing then, not when the call before ends, lets a person's next call (the next product of a comparison) come
 * before the run takes the turn. So a person waits for the call in flight and its pause, not for the run. A background
 * call lets at most [MAX_AHEAD] people's calls go ahead of it while it waits: people who keep asking slow a run down but
 * never stop it. A waiting call that is cancelled (the person left, a time limit) leaves the line at once; a call that
 * fails or is cancelled while it runs ends its turn as one that answered does, and the pause follows it all the same.
 */
class StoreTurn(private val pause: Duration, private val clock: TimeSource = TimeSource.Monotonic) {
    /** A call waiting for its turn. */
    private class Waiter(val background: Boolean)

    private val lock = Any()

    /** The calls waiting, in the order they came; under [lock], as is everything below. */
    private val waiting = mutableListOf<Waiter>()
    private var calling = false
    private var lastEnd: TimeMark? = null

    /** The people's calls that went while a background call waited, since the last background call. */
    private var ahead = 0

    /** Counts every change of the above, so that a waiting call looks again whether it is its turn. */
    private val changes = MutableStateFlow(0L)

    /** Makes one call to the store in its turn: a person's, or a background run's within [Background]. */
    suspend fun <T> call(ask: suspend () -> T): T {
        take(Waiter(background = currentCoroutineContext()[Background] != null))
        try {
            return ask()
        } finally {
            synchronized(lock) {
                calling = false
                lastEnd = clock.markNow()
                changed()
            }
        }
    }

    /** Waits until [me] is the call to go: nobody else calls, the pause is over and [me] is [next]; then takes the turn. */
    private suspend fun take(me: Waiter) {
        synchronized(lock) {
            waiting += me
            changed()
        }
        try {
            while (true) {
                // What was seen, and how much of the pause is left when [me] goes next (null when it does not).
                val (seen, rest) = synchronized(lock) {
                    val seen = changes.value
                    if (calling || next() !== me) return@synchronized seen to null
                    val rest = lastEnd?.let { pause.toKotlinDuration() - it.elapsedNow() }
                    if (rest == null || !rest.isPositive()) {
                        start(me)
                        return
                    }
                    seen to rest
                }
                // Until something changes, and the one to go next also until the pause is over.
                if (rest == null) changes.first { it != seen } else withTimeoutOrNull(rest) { changes.first { it != seen } }
            }
        } catch (e: CancellationException) {
            synchronized(lock) { if (waiting.remove(me)) changed() }
            throw e
        }
    }

    /** The call to go next: the first person's, unless a background call has let [MAX_AHEAD] of them go already. */
    private fun next(): Waiter? {
        val person = waiting.firstOrNull { !it.background }
        val background = waiting.firstOrNull { it.background }
        return if (person != null && (background == null || ahead < MAX_AHEAD)) person else background
    }

    private fun start(me: Waiter) {
        waiting.remove(me)
        calling = true
        if (me.background) ahead = 0 else if (waiting.any { it.background }) ahead++
    }

    private fun changed() {
        changes.value++
    }

    /**
     * Marks the calls of a run nobody waits for (`withContext(StoreTurn.Background) { … }`), such as the weekly price
     * lookup: they let a person's calls go first.
     */
    object Background : CoroutineContext.Element, CoroutineContext.Key<Background> {
        override val key: CoroutineContext.Key<*> get() = this
    }

    companion object {
        /**
         * The people's calls a waiting background call lets go ahead of it: a comparison of one word at AH is at most 16
         * calls (its search and the values of its 15 products), which the run does not break up; while people keep
         * asking, the run still gets one call in every 17.
         */
        const val MAX_AHEAD = 16
    }
}
