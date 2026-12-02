package dev.tobins.mealplanner.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import dev.tobins.mealplanner.app.shopping.ShoppingMsg
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.Spacing
import dev.tobins.mealplanner.app.ui.load

/**
 * The last value each screen loaded, by key (`plan:2026-11-16`, `day:2026-11-16`, `recipes`, `recipe:4`,
 * `offers`, `pantry`, `weights`), so that a screen that comes back starts from what it showed and
 * refreshes behind it instead of showing a spinner. It lives in memory only: a cold start begins empty.
 * [App] makes a new one with every [ApiClient], so what one account loaded is never shown to the next.
 * Only the oldest entries go when more than [capacity] are kept (a plan or a day for every date looked at).
 */
class ScreenMemory(private val capacity: Int = 64) {
    private val values = LinkedHashMap<String, Any>()

    /** What was kept under [key], or null. The caller names the type it kept there. */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> recall(key: String): T? = values[key] as T?

    fun keep(key: String, value: Any) {
        values.remove(key)
        values[key] = value
        while (values.size > capacity) values.remove(values.keys.first())
    }

    /** Drops [key], for a value the server says is gone. */
    fun forget(key: String) {
        values.remove(key)
    }
}

/** The memory [App] provides; null where a screen is shown on its own (tests), which then gets a memory of its own. */
internal val LocalScreenMemory = compositionLocalOf<ScreenMemory?> { null }

/**
 * What a screen has loaded: the state it draws, starting from what [ScreenMemory] kept under [key]
 * (ready at once) or [Load.Loading] when there is nothing yet. Every ready value set here is kept again.
 */
internal class LoadState<T : Any>(private val memory: ScreenMemory, private val key: String) : MutableState<Load<T>> {
    private val state = mutableStateOf<Load<T>>(memory.recall<T>(key)?.let { Load.Ready(it) } ?: Load.Loading)

    /** Whether the last [refresh] failed while content was kept: the screen shows it and offers a retry ([RefreshNotice]). */
    var refreshFailed by mutableStateOf(false)
        private set

    /** Whether a [refresh] is under way; a retry shows it on the notice, which stays until a refresh succeeds. */
    var refreshing by mutableStateOf(false)
        private set

    /**
     * The order in which values were set and [refresh]es asked: the last number handed out, and the one of the server's
     * answer that is shown. A refresh's answer older than what is shown is dropped (issue 439): a change's answer shown
     * while the refresh was on its way (an "Undo" tapped right after the phone turned), or the answer of a refresh asked
     * later. The spinner and a failure to fetch are no answer of the server, so they make no answer older: on a screen
     * that shows nothing yet, a first load's answer is shown though a second one started after it failed or was left
     * (issue 437).
     */
    private var lastTurn = 0L
    private var shownTurn = 0L

    override var value: Load<T>
        get() = state.value
        set(new) = show(new, ++lastTurn)

    private fun show(new: Load<T>, turn: Long) {
        if (new is Load.Ready || new.saysGone()) shownTurn = turn
        state.value = new
        if (new is Load.Ready) memory.keep(key, new.value)
    }

    /** Whether this is the server saying the thing is gone (404): an answer, unlike any other failure. */
    private fun Load<T>.saysGone() = this is Load.Failed && status == 404

    override fun component1(): Load<T> = value
    override fun component2(): (Load<T>) -> Unit = { value = it }

    /**
     * Fetches the value again behind what is shown, and answers whether the server answered. A screen showing nothing
     * yet shows the spinner and then the result or the failure; one showing content keeps it when the fetch fails (a
     * dropped connection must not wipe a screen that was fine a minute ago), unless the server says the thing is gone
     * (404), which it then shows. Otherwise [refreshFailed] says so, until a refresh succeeds.
     *
     * An answer older than what is shown by then is not shown: the server may have read it before a change whose answer
     * is shown, and showing it would undo that change on the screen. It still ends [refreshFailed], as what is shown is
     * newer still; an older failure changes nothing.
     */
    suspend fun refresh(fetch: suspend () -> T): Boolean {
        if (value !is Load.Ready) value = Load.Loading
        val turn = ++lastTurn
        refreshing = true
        try {
            val result = load(fetch)
            if (shownTurn > turn) {
                if (result is Load.Ready) refreshFailed = false
                return result is Load.Ready
            }
            when (result) {
                is Load.Ready -> {
                    show(result, turn)
                    refreshFailed = false
                }
                is Load.Failed -> if (value !is Load.Ready) {
                    show(result, turn)
                    refreshFailed = false
                } else if (result.saysGone()) {
                    memory.forget(key)
                    show(result, turn)
                    refreshFailed = false
                } else {
                    refreshFailed = true
                }
                Load.Loading -> Unit
            }
            return result is Load.Ready || result.saysGone()
        } finally {
            refreshing = false
        }
    }
}

/** The [ScreenMemory] of the app, or one of its own for a screen shown without the app around it (a test). */
@Composable
internal fun rememberScreenMemory(): ScreenMemory = LocalScreenMemory.current ?: remember { ScreenMemory() }

/** The [LoadState] for [key]; a new key (another week, another recipe) starts from what was kept for that one. */
@Composable
internal fun <T : Any> rememberLoad(key: String): LoadState<T> {
    val memory = rememberScreenMemory()
    return remember(memory, key) { LoadState(memory, key) }
}

/**
 * The line a screen shows at its bottom when fetching again failed behind the content it kept: the
 * content stays, the user is told it may be out of date, and [onRetry] asks again. Nothing when all is well.
 * With [aboveSystemBar] (the screens without a navigation bar of their own) the line keeps clear of the
 * system's navigation bar or gesture handle, which would otherwise cover the text and Retry; a tab's
 * NavigationBar already does that, so there it stays off.
 */
@Composable
internal fun RefreshNotice(loaded: LoadState<*>, aboveSystemBar: Boolean = false, onRetry: () -> Unit) {
    if (!loaded.refreshFailed) return
    val t = LocalStrings.current
    Surface(Modifier.fillMaxWidth().testTag(RefreshNoticeTag), color = MaterialTheme.colorScheme.errorContainer) {
        Column(if (aboveSystemBar) Modifier.windowInsetsPadding(WindowInsets.navigationBars) else Modifier) {
            // While a retry is under way the line stays and says so.
            if (loaded.refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
            Row(
                Modifier.padding(start = Spacing.ScreenEdge),
                horizontalArrangement = Arrangement.spacedBy(Spacing.Related),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(t(AppMsg.REFRESH_FAILED_KEPT), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                TextButton(enabled = !loaded.refreshing, onClick = onRetry) { Text(t(ShoppingMsg.RETRY)) }
            }
        }
    }
}

/** Test tag of the [RefreshNotice]. */
internal const val RefreshNoticeTag = "refreshNotice"
