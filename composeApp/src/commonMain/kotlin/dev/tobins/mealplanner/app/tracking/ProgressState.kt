package dev.tobins.mealplanner.app.tracking

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.TargetSuggestion
import dev.tobins.mealplanner.api.WeightEntry
import dev.tobins.mealplanner.api.WeightLog
import dev.tobins.mealplanner.app.LoadState
import dev.tobins.mealplanner.app.ScreenMemory
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.changeFailure
import dev.tobins.mealplanner.app.ui.dayLabel
import dev.tobins.mealplanner.app.ui.load
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * What the progress screen loads, sends and shows while that runs or fails; the composable draws what is here and tells it
 * what the person did. A plain class in the screen's own [scope], as [dev.tobins.mealplanner.app.plan.TodayState] is; the
 * weight log stays in the [memory] for the next visit. What is typed and the suggestion put aside stay with the composable.
 *
 * A change is sent at once, as the person made it, and its answer is shown as the log; a failure is said with [say] and
 * keeps what was shown, but one that got no answer in time is said once the log was asked for again, as the server may
 * have made it (issue 437). Several may run together. A failed refresh keeps what was shown (see [LoadState.refresh]).
 */
internal class ProgressState(
    private val server: ProgressServer,
    private val scope: CoroutineScope,
    memory: ScreenMemory,
    private val strings: () -> Strings,
    /** Shows a sentence to the person (a snackbar) and returns when it is gone. */
    private val say: suspend (String) -> Unit,
    /** Shows a sentence with an Undo beside it; true when the person tapped Undo, false when it went away. */
    private val offerUndo: suspend (String) -> Boolean,
) {
    /** The weight log as it is loaded, for [RefreshNotice][dev.tobins.mealplanner.app.RefreshNotice]. */
    val loaded = LoadState<WeightLog>(memory, "weights")

    /** What the screen shows of the log: the spinner, the log, or why there is none. */
    val log: Load<WeightLog> get() = loaded.value

    /** Set once the last weigh-in is removed: the profile keeps its weight, which the log can no longer say. */
    var keptProfileWeight: Boolean by mutableStateOf(false)
        private set

    /** How often the log is to be loaded again: after a change of the target, or when the person asked to retry. */
    var reloads: Int by mutableIntStateOf(0)
        private set

    /** Loads again: the retry of an error or of a failed refresh. */
    fun reload() {
        reloads++
    }

    /** Asks for the log again behind what is shown, answering whether it was answered; a failure keeps it (see [LoadState.refresh]). */
    suspend fun refresh(): Boolean = loaded.refresh { server.weights() }

    /** Saves [kg] as the weigh-in of [date], a new one or over the one of that day. */
    fun saveWeight(date: String, kg: Double) {
        scope.launch { change { server.setWeight(date, kg) } }
    }

    /**
     * Removes a weigh-in and offers to put it back for a few seconds: removing the newest one changes the
     * profile's weight and with it the targets, so a mis-tap must be cheap. Putting it back is a new weigh-in
     * for its day, and the server's rule for the newest weigh-in makes the profile follow again.
     */
    fun remove(entry: WeightEntry) {
        scope.launch {
            if (!change { server.deleteWeight(entry.date) }) return@launch
            keptProfileWeight = (log as? Load.Ready)?.value?.entries?.isEmpty() == true
            val t = strings()
            if (offerUndo(t(TrackingMsg.WEIGHING_REMOVED, dayLabel(entry.date, t.locale)))) change { server.setWeight(entry.date, entry.kg) }
        }
    }

    /** Sets the calorie target to what [suggestion] proposes, says how it went and then loads the log again. */
    fun accept(suggestion: TargetSuggestion) {
        scope.launch {
            val result = load {
                val profile = server.profile().profile ?: error("No profile")
                server.saveProfile(profile.copy(kcalOverride = suggestion.suggestedKcal))
            }
            val t = strings()
            say(
                when {
                    result is Load.Ready -> t(TrackingMsg.TARGET_NOW, suggestion.suggestedKcal)
                    result is Load.Failed && result.timedOut -> changeFailure(result) { refresh() }
                    else -> t(TrackingMsg.TARGET_CHANGE_FAILED)
                },
            )
            reload()
        }
    }

    /** Runs a change of the log and shows its result; true when it went through. */
    private suspend fun change(action: suspend () -> WeightLog): Boolean =
        when (val result = load(action)) {
            is Load.Ready -> {
                loaded.value = result
                if (result.value.entries.isNotEmpty()) keptProfileWeight = false
                true
            }
            is Load.Failed -> {
                say(changeFailure(result) { refresh() })
                false
            }
            Load.Loading -> false
        }
}
