package dev.tobins.mealplanner.app.prices

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.PricesState
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.changeFailure
import dev.tobins.mealplanner.app.ui.load
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * What the regular prices screen loads, sends and shows while that runs or fails; the composable draws what is here and
 * tells it what the person did. A plain class in the screen's own [scope], as [OffersScreenState] is. The prices are not
 * kept for the next visit: the screen starts with the spinner each time.
 *
 * A lookup the server runs for a few minutes is started with [startLookup] and followed by [follow] until the server says it
 * is done; a failure to start it is said with [say] (a snackbar).
 */
internal class PricesScreenState(
    private val server: PricesServer,
    private val scope: CoroutineScope,
    /** Shows a sentence to the person (a snackbar) and returns when it is gone. */
    private val say: suspend (String) -> Unit,
) {
    /** What the screen shows: the spinner, the prices, or why there are none. */
    var prices: Load<PricesState> by mutableStateOf(Load.Loading)
        private set

    /** How often the prices are to be loaded from the start: when the person asked to retry or a lookup was started. */
    var reloads: Int by mutableIntStateOf(0)
        private set

    /** Whether the server is looking prices up now (the bar's button waits meanwhile). */
    val refreshing: Boolean get() = (prices as? Load.Ready)?.value?.refreshing == true

    /** Loads from the start again: the retry of an error. */
    fun reload() {
        reloads++
    }

    /**
     * Loads the prices, showing the spinner unless there are some already, and while the server says a lookup runs asks
     * again every 5 seconds; an answer that fails on the way changes nothing, the next asking tries again.
     */
    suspend fun follow() {
        if (prices !is Load.Ready) prices = Load.Loading
        prices = load { server.prices() }
        while (refreshing) {
            delay(POLL_MS)
            (load { server.prices() } as? Load.Ready)?.let { prices = it }
        }
    }

    /**
     * Starts a lookup on the server and shows its answer, which says it runs; then loads from the start to follow it. When
     * no answer came in time the server may have started it all the same (issue 437): the prices are asked for and shown,
     * which say whether one runs, and followed from the start.
     */
    fun startLookup() {
        scope.launch {
            when (val started = load { server.refreshPrices() }) {
                is Load.Ready -> {
                    prices = started
                    reload()
                }
                is Load.Failed -> {
                    val sentence = changeFailure(started, PricesMsg.PRICES_START_FAILED) {
                        val again = load { server.prices() } as? Load.Ready
                        again?.let { prices = it }
                        again != null
                    }
                    if (started.timedOut) reload()
                    say(sentence)
                }
                Load.Loading -> {}
            }
        }
    }

    private companion object {
        const val POLL_MS = 5_000L
    }
}
