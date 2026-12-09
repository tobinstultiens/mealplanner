package dev.tobins.mealplanner.app.recipes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.app.LoadState
import dev.tobins.mealplanner.app.Msg
import dev.tobins.mealplanner.app.ScreenMemory
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.ChangeQueue
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.changeFailure
import dev.tobins.mealplanner.app.ui.load
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** How the recipe page tells the person something; the screen shows it as a snackbar. */
internal interface RecipeVoice {
    /** Says [sentence]; returns when it is gone. */
    suspend fun say(sentence: String)

    /** How long "Undo" is offered: as long as a long snackbar shows, or longer when the person's accessibility settings ask so. */
    val undoMillis: Long

    /**
     * Says that the recipe was added ([message]), with how many of its ingredients are [unlinked] and "Undo"; true when the
     * person tapped it. It shows until then, or until the caller stops waiting.
     */
    suspend fun announceAdded(message: String, unlinked: Int): Boolean

    /** Says [message] with "Undo"; true when the person tapped it. It shows until then, or until the caller stops waiting. */
    suspend fun offerUndo(message: String): Boolean
}

/**
 * "Undo" as the recipe page offers it after a change that can be taken back, with the time it is still offered
 * ([millisLeft]). It is kept as the activity is made again ([RecipeState.saver]), so that turning the phone does not
 * take it away (issue 401).
 */
@Serializable
internal sealed interface UndoOffer {
    val title: String
    val millisLeft: Long

    /** This offer with [millis] left. */
    fun left(millis: Long): UndoOffer

    /** The recipe was taken into my recipes; "Undo" puts it back in the bank. */
    @Serializable
    data class Added(override val title: String, val unlinked: Int, override val millisLeft: Long) : UndoOffer {
        override fun left(millis: Long) = copy(millisLeft = millis)
    }

    /** The recipe went back to the bank; "Undo" takes it into my recipes again, in the rotation when it [wasInRotation]. */
    @Serializable
    data class PutBack(override val title: String, val wasInRotation: Boolean, override val millisLeft: Long) : UndoOffer {
        override fun left(millis: Long) = copy(millisLeft = millis)
    }
}

/**
 * What the recipe page loads, sends and shows while that runs or fails; the composable draws what is here and tells it
 * what the person did. A plain class made by the screen (`rememberSaveable`, with the "Undo" on offer saved for a
 * re-created activity, see [saver]) that runs in the screen's own [scope], so leaving the page ends what it was doing,
 * as it always did (see `docs/architecture.md`, "A screen's state class").
 *
 * It holds the recipe as [LoadState] (kept in the [ScreenMemory], and a failed refresh keeps what was shown), whether a
 * change is on its way ([busy]) and the "Undo" on offer ([offered]). Cook mode and which dialog is open stay with the
 * composable.
 *
 * Changes go to the server one at a time, in the order the person made them ([ChangeQueue]): one made while another runs
 * is sent once that one has ended, so the controls stay usable (issue 401). A rating or a switch sends the value the person
 * tapped. A failed change is told with
 * [RecipeVoice.say] beside the line of changes and the recipe stays as it was. Nothing is sent once the recipe was
 * deleted; a change made after the recipe went back to the bank is sent for it there, and the server says what it refuses.
 *
 * The [changes] outlive the page (issue 433): a change still waiting its turn when the person leaves (Back right after a
 * tap) is sent all the same, its answer kept in the [ScreenMemory]; what it would do on the page (leave it, offer "Undo")
 * is not done once the page is gone, and the recipe opened again asks for itself after it.
 */
internal class RecipeState(
    private val server: RecipeServer,
    private val scope: CoroutineScope,
    /** The recipe's changes on their way, which outlive this page ([ChangeQueues][dev.tobins.mealplanner.app.ui.ChangeQueues]). */
    private val changes: ChangeQueue,
    memory: ScreenMemory,
    private val recipeId: Long,
    private val strings: () -> Strings,
    private val voice: RecipeVoice,
    /** The "Undo" that was on offer when the activity was made again; [offerKept] offers it for the time it has left. */
    kept: UndoOffer? = null,
) {
    /** The recipe as it is loaded, for [RefreshNotice][dev.tobins.mealplanner.app.RefreshNotice]. */
    val loaded: LoadState<RecipeDetail> = LoadState(memory, "recipe:$recipeId")

    /** What the page shows: the spinner, the recipe, or why there is none. */
    val recipe: Load<RecipeDetail> get() = loaded.value

    /** True while a change runs or waits its turn; the page shows that one is on its way. */
    val busy: Boolean get() = changes.busy

    /** How often the person asked to load again; a key of the page's load. */
    var reloads: Int by mutableIntStateOf(0)
        private set

    /** The "Undo" on offer now, with the time it has left: what a re-created activity keeps ([saver]). */
    var offered: UndoOffer? = kept
        private set

    /** The offer of "Undo" that shows; a newer one takes its place. */
    private var offering: Job? = null

    /** Whether the recipe was deleted: a change made before that was known has nothing left to change. */
    private var gone = false

    /** Loads the recipe again: the retry of an error or of a failed refresh. */
    fun reload() {
        reloads++
    }

    /** Whether changes made on the page before it was opened again were on their way when it was: its first load waits for them. */
    private var behindEarlier = changes.busy

    /**
     * Asks for the recipe again behind what is shown (a failure keeps it, see [LoadState.refresh]). The answer is not shown when a change's answer was shown while it was on its way, as the server may have read it
     * before that change (issue 439). The page opened again while the changes made before are on their way asks after them,
     * as their answers went to the page that was left, and a change made meanwhile is worked out from what it gets.
     */
    suspend fun refresh() {
        if (behindEarlier) {
            changes.afterThoseMade { loadRecipe() }
            behindEarlier = false
        } else {
            loadRecipe()
        }
    }

    /**
     * Asks for the recipe: for [refresh], and from inside a change, which holds the queue's turn already and must not wait
     * for it again (the queue's lock is not reentrant). The recipe is everything a change of the page can alter (its
     * rating, rotation and whether it is mine or gone), so it is what is asked after a change that got no answer in time
     * ([changeFailure]). Whether it was answered.
     */
    private suspend fun loadRecipe(): Boolean = loaded.refresh { server.recipe(recipeId) }

    /** The recipe as it is shown now; null while it loads (after a re-created activity, say). */
    private val shown: RecipeDetail? get() = (loaded.value as? Load.Ready)?.value

    /**
     * Makes a change on the server in its turn ([ChangeQueue]). [send] runs when the turn comes and answers null when
     * there is nothing to send, as what it asks is so already; [done] gets the answer. A failure is said with [failed]
     * beside the line of changes, so the next one does not wait for the sentence to go, and the recipe stays as it was.
     * Nothing is sent once the recipe was deleted here.
     *
     * A change whose answer never came (the connection was lost, or the app gave up waiting:
     * [ApiClient.ANSWER_LIMIT][dev.tobins.mealplanner.app.ApiClient.ANSWER_LIMIT])
     * may have been made all the same, by a server that was only slow or stopped for a while. So the recipe is asked for
     * again in the same turn: a change waiting behind it is then worked out from what the server
     * has, not from what the page showed before, which would undo it (issue 401). When no answer came in time the page
     * does not say the change failed, but that no answer came and that it shows what is saved now (issue 437,
     * [changeFailure]). When asking again fails too, the page keeps what it showed and says it may be out of date
     * ([LoadState.refresh]).
     */
    private fun <T : Any> change(failed: Msg, send: suspend () -> T?, done: suspend (T) -> Unit) {
        changes.inTurn<Unit> {
            // The changes made before this page was opened again have ended by now: a later load need not wait for them.
            behindEarlier = false
            if (gone) return@inTurn
            when (val result = load { send() }) {
                is Load.Ready -> result.value?.let { done(it) }
                is Load.Failed -> {
                    // In this change's turn: straight to the server, not through [refresh], which would wait for this turn.
                    val sentence = changeFailure(result, failed) { loadRecipe() }
                    scope.launch { voice.say(sentence) }
                    if (result.lostConnection && !result.timedOut) loadRecipe()
                }
                Load.Loading -> Unit
            }
        }
    }

    /** A [change] that answers the recipe, which is then shown. */
    private fun changeRecipe(failed: Msg, send: suspend () -> RecipeDetail?) = change(failed, send) { loaded.value = Load.Ready(it) }

    /**
     * Takes a recipe of the bank into my recipes, in the rotation as the server takes a recipe by default, and offers "Undo".
     * A recipe of the bank is read-only until it is added; a second tap before the answer sends nothing, as the recipe is mine
     * by then.
     */
    fun add() = change(
        RecipesMsg.ADDED_FAILED,
        send = { if (shown?.summary?.added == true) null else server.setRecipeAdded(recipeId, added = true, inRotation = true) },
    ) { added ->
        loaded.value = Load.Ready(added)
        offer(UndoOffer.Added(added.summary.title, unlinkedIngredients(listOf(added.summary)), voice.undoMillis))
    }

    /**
     * Puts a recipe from the cooking site back in the bank, and offers "Undo", which takes it back in the rotation as it was
     * when its turn came; a recipe the server refuses to put back says why (409) and stays. The page offers it on a shown
     * recipe of mine only; a second tap before the answer sends nothing, as the recipe is in the bank by then.
     */
    fun putBack() = change(
        RecipesMsg.REMOVE_FAILED,
        send = { shown?.summary?.takeIf { it.added }?.let { mine -> mine to server.setRecipeAdded(recipeId, added = false, inRotation = true) } },
    ) { (mine, inBank) ->
        loaded.value = Load.Ready(inBank)
        offer(UndoOffer.PutBack(mine.title, mine.inRotation, voice.undoMillis))
    }

    /** Deletes the recipe; [onDeleted] runs when it is gone, to leave the page, and what was made after it is not sent. */
    fun delete(onDeleted: () -> Unit) = change(RecipesMsg.DELETE_FAILED, send = { server.deleteRecipe(recipeId) }) {
        gone = true
        onPage(onDeleted)
    }

    /**
     * Runs [block], which acts on the page (leaves it, sets what it keeps), while the person is on it: a change sent after
     * they left must not close the screen they went to.
     */
    private fun onPage(block: () -> Unit) {
        if (scope.isActive) block()
    }

    /** Rates the recipe, or clears the rating for null. */
    fun rate(rating: Int?) = changeRecipe(RecipesMsg.RATING_FAILED) { server.rateRecipe(recipeId, rating) }

    fun setInRotation(inRotation: Boolean) = changeRecipe(RecipesMsg.ROTATION_FAILED) { server.setRecipeRotation(recipeId, inRotation) }

    /** Offers again the "Undo" the re-created page kept ([offered]), for the time it has left; the screen runs it once. */
    fun offerKept() {
        offered?.let(::offer)
    }

    /** Offers [undo] beside the line of changes, for the time it has left; it takes the place of an offer that shows. */
    private fun offer(undo: UndoOffer) {
        offering?.cancel()
        offered = undo
        offering = scope.launch { if (ask(undo)) takeBack(undo) }
    }

    /**
     * Shows [undo] until "Undo" is tapped or the time it has left is up, counting that time down in [offered] so that a
     * re-created page offers it for what is left; true when "Undo" was tapped.
     */
    private suspend fun ask(undo: UndoOffer): Boolean = coroutineScope {
        val clock = launch {
            while (true) {
                delay(TICK)
                offered = offered?.let { it.left(it.millisLeft - TICK) }
            }
        }
        val tapped = withTimeoutOrNull(undo.millisLeft) {
            when (undo) {
                is UndoOffer.Added -> voice.announceAdded(strings()(RecipesMsg.ADDED_ONE, undo.title), undo.unlinked)
                is UndoOffer.PutBack -> voice.offerUndo(strings()(RecipesMsg.REMOVED_ONE, undo.title))
            }
        } ?: false
        clock.cancel()
        offered = null
        tapped
    }

    /** Takes back what [undo] was offered for, in its turn. */
    private fun takeBack(undo: UndoOffer) = when (undo) {
        is UndoOffer.Added -> changeRecipe(RecipesMsg.REMOVE_FAILED) { server.setRecipeAdded(recipeId, added = false, inRotation = true) }
        is UndoOffer.PutBack -> changeRecipe(RecipesMsg.ADDED_FAILED) { server.setRecipeAdded(recipeId, added = true, inRotation = undo.wasInRotation) }
    }

    companion object {
        /** How often the time an "Undo" has left is counted down. */
        private const val TICK = 100L

        /**
         * Saves the "Undo" on offer ([offered]) for a re-created activity, and makes a new state with it with [create]. Only
         * when [recreating] says the activity is being made again: the page is saved too when the editor covers it or the
         * app goes behind another, and the "Undo" of then is over when the person comes back (issue 433).
         */
        fun saver(recreating: () -> Boolean, create: (UndoOffer?) -> RecipeState): Saver<RecipeState, String> = Saver(
            save = { state -> state.offered?.takeIf { recreating() }?.let { Json.encodeToString(UndoOffer.serializer(), it) } },
            restore = { create(Json.decodeFromString(UndoOffer.serializer(), it)) },
        )
    }
}
