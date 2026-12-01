package dev.tobins.mealplanner.app.prices

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.OffersState
import dev.tobins.mealplanner.app.LoadState
import dev.tobins.mealplanner.app.ScreenMemory
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.failureSentence
import dev.tobins.mealplanner.app.ui.load
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * What the offers screen loads, sends and shows while that runs or fails; the composable draws what is here and tells it
 * what the person did. A plain class in the screen's own [scope], as [dev.tobins.mealplanner.app.tracking.ProgressState] is;
 * the offers stay in the [memory] for the next visit. The filters and the open rows stay with the composable.
 *
 * Asking the stores again is sent at once and says how it went with [say] (a snackbar); a failed load keeps what was
 * shown (see [LoadState.refresh]).
 */
internal class OffersScreenState(
    private val server: OffersServer,
    private val scope: CoroutineScope,
    memory: ScreenMemory,
    /** Shows a sentence to the person (a snackbar) and returns when it is gone. */
    private val say: suspend (String) -> Unit,
) {
    /** The offers as they are loaded, for [RefreshNotice][dev.tobins.mealplanner.app.RefreshNotice]. */
    val loaded = LoadState<OffersState>(memory, "offers")

    /** What the screen shows of the offers: the spinner, the offers, or why there are none. */
    val offers: Load<OffersState> get() = loaded.value

    /** Whether the stores are being asked for new offers (the bar's button waits meanwhile). */
    var refreshing: Boolean by mutableStateOf(false)
        private set

    /** How often the offers are to be loaded again: when the person asked to retry or the stores answered. */
    var reloads: Int by mutableIntStateOf(0)
        private set

    /** Loads again: the retry of an error or of a failed refresh. */
    fun reload() {
        reloads++
    }

    /** Asks for the offers valid on [today] behind what is shown; a failure keeps it. */
    suspend fun refresh(today: String) {
        loaded.refresh { server.offers(today) }
    }

    /** Has the server fetch this week's offers from the stores, says if that failed, and then loads again. */
    fun fetchFromStores() {
        refreshing = true
        scope.launch {
            (load { server.refreshOffers() } as? Load.Failed)?.let { say(failureSentence(it, PricesMsg.REFRESH_FAILED)) }
            refreshing = false
            reload()
        }
    }
}
