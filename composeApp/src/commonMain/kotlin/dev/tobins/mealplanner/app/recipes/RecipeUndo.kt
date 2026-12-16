package dev.tobins.mealplanner.app.recipes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What the bar with "Undo" offers to take back after a change on a recipe's page (issue 535). */
@Serializable
sealed interface RecipeUndoOffer {
    /** "Duplicate" made recipe [copyId] of [originalId] and opened it; "Undo" deletes the copy and opens the original again. */
    @Serializable
    data class Copied(val copyId: Long, val originalId: Long) : RecipeUndoOffer

    /** Recipe [recipeId] of the bank, named [title], was added from its page with [unlinked] ingredients to link; "Undo" puts it back. */
    @Serializable
    data class Added(val recipeId: Long, val title: String, val unlinked: Int) : RecipeUndoOffer

    /** Recipe [recipeId], named [title], was deleted and "My recipes" opened; "Undo" brings it back and opens it again. */
    @Serializable
    data class Deleted(val recipeId: Long, val title: String) : RecipeUndoOffer
}

/**
 * The bar with "Undo" of a recipe's page, which outlives the page (issue 535): "Duplicate" opens the copy's page and
 * "Delete" opens "My recipes", and the bar is offered there, by the screen it belongs to, for [UNDO_MILLIS] as the diary's
 * is; "Add to my recipes" offers it on the page itself. The app keeps one, made with [rememberRecipeUndo], which keeps the
 * offer and the time it has left through a phone turned (issue 401). It holds no server: the screen that shows the bar
 * takes back what it offers ([take]) and sends that.
 */
class RecipeUndo internal constructor(private val scope: CoroutineScope, kept: Kept? = null) {
    /** What the bar offers now; null when no bar shows. */
    var offered: RecipeUndoOffer? by mutableStateOf(null)
        private set

    /** The time the bar has left, as [offered] last counted it. */
    private var millisLeft = 0L

    private var counting: Job? = null

    init {
        kept?.let { show(it.offer, it.millisLeft) }
    }

    /** Offers [offer] on the bar for [UNDO_MILLIS], in place of one that shows. */
    internal fun offer(offer: RecipeUndoOffer) = show(offer, UNDO_MILLIS)

    /**
     * Takes the bar's offer away when "Undo" is pressed on it, so that it is taken back once; true when [offer] was still
     * offered, false when its time was up or another took its place.
     */
    internal fun take(offer: RecipeUndoOffer): Boolean {
        if (offered != offer) return false
        end()
        return true
    }

    private fun show(offer: RecipeUndoOffer, millis: Long) {
        counting?.cancel()
        offered = offer
        millisLeft = millis
        counting = scope.launch {
            while (millisLeft > 0) {
                delay(TICK)
                millisLeft -= TICK
            }
            offered = null
        }
    }

    private fun end() {
        counting?.cancel()
        offered = null
    }

    /** What a re-created activity keeps of the bar: its offer and the time it had left. */
    @Serializable
    internal data class Kept(val offer: RecipeUndoOffer, val millisLeft: Long)

    companion object {
        /** How long the bar offers "Undo", as the diary's does. */
        const val UNDO_MILLIS = 5_000L

        private const val TICK = 100L

        /** Keeps the offer that shows with the time it has left, and makes a holder with it again in [scope]. */
        internal fun saver(scope: CoroutineScope): Saver<RecipeUndo, String> = Saver(
            save = { undo -> undo.offered?.let { Json.encodeToString(Kept.serializer(), Kept(it, undo.millisLeft)) } },
            restore = { RecipeUndo(scope, Json.decodeFromString(Kept.serializer(), it)) },
        )
    }
}

/** The app's [RecipeUndo], kept through a re-created activity. */
@Composable
fun rememberRecipeUndo(): RecipeUndo {
    val scope = rememberCoroutineScope()
    return rememberSaveable(saver = RecipeUndo.saver(scope)) { RecipeUndo(scope) }
}
