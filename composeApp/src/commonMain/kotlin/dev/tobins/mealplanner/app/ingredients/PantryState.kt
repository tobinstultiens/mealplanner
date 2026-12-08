package dev.tobins.mealplanner.app.ingredients

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.Pantry
import dev.tobins.mealplanner.app.LoadState
import dev.tobins.mealplanner.app.ScreenMemory
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.changeFailure
import dev.tobins.mealplanner.app.ui.load
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * What the pantry loads, sends and shows while that runs or fails (a plain class in the screen's own [scope], as
 * [dev.tobins.mealplanner.app.plan.PlanState] is): the account's ingredients with the pantry ([loaded], kept in the
 * [memory] so that the screen comes back showing it), and a tap on "Staple" or "On hand", which is sent at once and whose
 * answer replaces the pantry shown. A failed change is said with [say] (a snackbar) and leaves the pantry as it was; one
 * that got no answer in time is followed by asking for the pantry again, as the server may have made it (issue 437). A
 * failed refresh keeps what was shown (see [LoadState.refresh]). What is typed in the search stays with the composable.
 */
internal class PantryState(
    private val server: PantryServer,
    private val scope: CoroutineScope,
    memory: ScreenMemory,
    /** Shows a sentence to the person (a snackbar) and returns when it is gone. */
    private val say: suspend (String) -> Unit,
) {
    /** The ingredients and the pantry as they are loaded, for [dev.tobins.mealplanner.app.RefreshNotice]. */
    val loaded = LoadState<Pair<List<Ingredient>, Pantry>>(memory, "pantry")

    /** What the screen shows: the spinner, the ingredients with the pantry, or why there are none. */
    val state: Load<Pair<List<Ingredient>, Pantry>> get() = loaded.value

    /** How often the person asked to load again; a key of the screen's load. */
    var reloads: Int by mutableIntStateOf(0)
        private set

    /** Loads again: the retry of an error or of a failed refresh. */
    fun reload() {
        reloads++
    }

    /** Asks for the ingredients and the pantry behind what is shown; whether they were answered. */
    suspend fun refresh(): Boolean = loaded.refresh { server.ingredients() to server.pantry() }

    /** Makes [ingredientId] a staple, or not. */
    fun setStaple(ingredientId: Long, staple: Boolean) = update { server.setStaple(ingredientId, staple) }

    /** Marks [ingredientId] as on hand, or not. */
    fun setOnHand(ingredientId: Long, onHand: Boolean) = update { server.setOnHand(ingredientId, onHand) }

    /** Sends a change; its answer is the pantry shown, next to the ingredients that were shown when it was made. */
    private fun update(action: suspend () -> Pantry) {
        val ingredients = (state as? Load.Ready)?.value?.first ?: return
        scope.launch {
            when (val result = load(action)) {
                is Load.Ready -> loaded.value = Load.Ready(ingredients to result.value)
                is Load.Failed -> say(changeFailure(result) { refresh() })
                Load.Loading -> Unit
            }
        }
    }
}
