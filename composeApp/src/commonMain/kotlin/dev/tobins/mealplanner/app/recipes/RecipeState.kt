package dev.tobins.mealplanner.app.recipes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.MealStatus
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeKeeps
import dev.tobins.mealplanner.api.RecipeKind
import dev.tobins.mealplanner.api.RecipeSettings
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.api.Routines
import dev.tobins.mealplanner.api.StandardSwitch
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
 * It holds the recipe as [LoadState] (kept in the [ScreenMemory], and a failed refresh keeps what was shown), the daily
 * routines ([routines]), whether a change is on its way ([busy]), what marking the recipe a standard meal made staples
 * ([standardMarked]) and the "Undo" on offer ([offered]). Cook mode, the choice to let the planner pick an added recipe
 * and which dialog is open stay with the composable.
 *
 * Changes go to the server one at a time, in the order the person made them ([ChangeQueue], as on the Plan): one made
 * while another runs is sent once that one has ended, so the controls stay usable (issue 401). A rating or a switch
 * sends the value the person tapped. A setting the server takes as a whole (the meals it is planned as, both keeping
 * times, the toppings, the routines) is worked out from what the server last answered when its turn comes, so a second
 * choice made quickly builds on the first instead of undoing it, and one after a failed change does not carry that
 * change along. A failed change is told with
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

    /** The recipes pinned as the breakfast or snack of every day; null until known, and the page works without them. */
    var routines: Routines? by mutableStateOf(null)
        private set

    /** True while a change runs or waits its turn; the page shows that one is on its way. */
    val busy: Boolean get() = changes.busy

    /** What marking the recipe a standard meal here made staples (issue 265), until the person leaves the recipe. */
    var standardMarked: StandardSwitch? by mutableStateOf(null)
        private set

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

    /** How many times a change's answer set [routines]; routines asked for before the last of them are older and not shown. */
    private var routinesChanged = 0

    /** Whether changes made on the page before it was opened again were on their way when it was: its first load waits for them. */
    private var behindEarlier = changes.busy

    /**
     * Asks for the recipe again behind what is shown (a failure keeps it, see [LoadState.refresh]) and then for the routines.
     * Neither answer is shown when a change's answer was shown while it was on its way, as the server may have read it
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
     * Asks for the recipe and then the routines: for [refresh], and from inside a change, which holds the queue's turn
     * already and must not wait for it again (the queue's lock is not reentrant).
     */
    private suspend fun loadRecipe() {
        loaded.refresh { server.recipe(recipeId) }
        val changedBefore = routinesChanged
        (load { server.routines() } as? Load.Ready)?.value?.let { if (routinesChanged == changedBefore) routines = it }
    }

    /**
     * Asks for everything a change of the page can alter, after one that got no answer in time ([changeFailure]): the
     * recipe (its rating, rotation, standard meal, the meals it is planned as, keeping times, toppings and whether it is
     * mine or gone) and then the routines. Whether both were answered; a recipe that cannot be had stops it, so the page
     * says it could not be refreshed without waiting for the routines too.
     */
    private suspend fun showSaved(): Boolean {
        if (!loaded.refresh { server.recipe(recipeId) }) return false
        val changedBefore = routinesChanged
        val again = load { server.routines() } as? Load.Ready ?: return false
        if (routinesChanged == changedBefore) routines = again.value
        return true
    }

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
     * may have been made all the same, by a server that was only slow or stopped for a while. So the recipe and the
     * routines are asked for again in the same turn: a change waiting behind it is then worked out from what the server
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
                    val sentence = changeFailure(result, failed) { showSaved() }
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
     * A [changeRecipe] worked out from the recipe as it is shown when the turn comes ([send] gets it), so that it builds
     * on the answer to the change before it. The page offers these controls on a shown recipe only.
     */
    private fun changeShown(failed: Msg, send: suspend (RecipeDetail) -> RecipeDetail) = changeRecipe(failed) { shown?.let { send(it) } }

    /**
     * Takes a recipe of the bank into my recipes, for the planner to pick when [inRotation], and offers "Undo". A recipe of
     * the bank is read-only until it is added; a second tap before the answer sends nothing, as the recipe is mine by then.
     */
    fun add(inRotation: Boolean) = change(
        RecipesMsg.ADDED_FAILED,
        send = { if (shown?.summary?.added == true) null else server.setRecipeAdded(recipeId, added = true, inRotation = inRotation) },
    ) { added ->
        loaded.value = Load.Ready(added)
        offer(UndoOffer.Added(added.summary.title, unlinkedIngredients(listOf(added.summary)), voice.undoMillis))
    }

    /**
     * Puts a recipe from the cooking site back in the bank, and offers "Undo"; a recipe that is planned says so (409) and
     * stays. Whether it was in the rotation, as it was when its turn came, goes to [onPutBack] so that the page's switch
     * shows it, and so that adding the recipe again, with "Undo" or after, keeps it. The page offers it on a shown recipe
     * of mine only; a second tap before the answer sends nothing, as the recipe is in the bank by then.
     */
    fun putBack(onPutBack: (Boolean) -> Unit) = change(
        RecipesMsg.REMOVE_FAILED,
        send = { shown?.summary?.takeIf { it.added }?.let { mine -> mine to server.setRecipeAdded(recipeId, added = false, inRotation = true) } },
    ) { (mine, inBank) ->
        loaded.value = Load.Ready(inBank)
        onPage { onPutBack(mine.inRotation) }
        offer(UndoOffer.PutBack(mine.title, mine.inRotation, voice.undoMillis))
    }

    /**
     * Sets the planned meal the recipe was opened from to eaten, by the route Today and the Plan use (they load it again
     * when they come back); [onEaten] runs when it went through.
     */
    fun markEaten(place: MealPlace, onEaten: () -> Unit) = change(
        RecipesMsg.COOK_MARK_EATEN_FAILED,
        send = { server.setMealStatus(place.weekStart, place.day, place.slot, MealStatus.EATEN) },
    ) { onPage(onEaten) }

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

    /** Marks the recipe a standard meal or not, and keeps what that made staples ([standardMarked]) when it was marked. */
    fun setStandard(standard: Boolean) = change(RecipesMsg.STANDARD_FAILED, send = { server.setStandardMeal(recipeId, standard) }) {
        standardMarked = it.takeIf { standard }
        loaded.value = Load.Ready(it.recipe)
    }

    /** Lets the planner use the recipe for [slot], or no longer ([on] false); the other meals stay as the recipe has them then. */
    fun planAs(slot: MealSlot, on: Boolean) =
        changeShown(RecipesMsg.PLAN_AS_FAILED) { server.updateRecipeSettings(recipeId, it.summary.settingsWith(slot, on)) }

    /** Sets how long the recipe keeps once made: [change] gets what it keeps when the turn comes, so two choices made quickly both count. */
    fun setKeeps(change: (RecipeKeeps) -> RecipeKeeps) = changeShown(RecipesMsg.KEEPS_FAILED) {
        server.setRecipeKeeps(recipeId, change(RecipeKeeps(it.summary.keepsDays, it.summary.keepsVacuumDays)))
    }

    /** Gives the recipe the topping [ingredientId] at [grams]: changed where it is, or added at the end. */
    fun setTopping(ingredientId: Long, grams: Double) =
        changeShown(RecipesMsg.TOPPINGS_FAILED) { server.setRecipeToppings(recipeId, it.toppings.withTopping(ingredientId, grams)) }

    fun removeTopping(ingredientId: Long) =
        changeShown(RecipesMsg.TOPPINGS_FAILED) { server.setRecipeToppings(recipeId, it.toppings.withoutTopping(ingredientId)) }

    /** Pins the recipe as the breakfast or snack ([slot]) of every day, or unpins it; the other routine stays as it is then. */
    fun setRoutine(slot: MealSlot, pinned: Boolean) = change(
        RecipesMsg.ROUTINES_FAILED,
        send = { routines?.let { server.saveRoutines(it.pinning(recipeId, slot, pinned)) } },
    ) {
        routines = it
        routinesChanged++
    }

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

/** The settings with [slot] among the meals the planner may use the recipe for, or not ([on] false); none left makes it a building block. */
internal fun RecipeSummary.settingsWith(slot: MealSlot, on: Boolean): RecipeSettings {
    val current = if (kind == RecipeKind.MEAL) mealSlots else emptyList()
    val slots = when {
        !on -> current - slot
        slot in current -> current
        else -> current + slot
    }
    return RecipeSettings(if (slots.isEmpty()) RecipeKind.COMPONENT else RecipeKind.MEAL, slots)
}

/** The routines with recipe [recipeId] pinned as the breakfast or snack ([slot]) of every day, or not ([pinned] false). */
internal fun Routines.pinning(recipeId: Long, slot: MealSlot, pinned: Boolean): Routines {
    fun pin(current: Long?) = if (pinned) recipeId else current.takeIf { it != recipeId }
    return when (slot) {
        MealSlot.BREAKFAST -> copy(breakfast = pin(breakfast))
        MealSlot.SNACK -> copy(snack = pin(snack))
        else -> throw IllegalArgumentException("Only breakfast and snack have a routine, not $slot")
    }
}
