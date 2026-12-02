package dev.tobins.mealplanner.app.plan

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.AddOn
import dev.tobins.mealplanner.api.MealLine
import dev.tobins.mealplanner.api.MealLineChange
import dev.tobins.mealplanner.api.MealLines
import dev.tobins.mealplanner.app.LoadState
import dev.tobins.mealplanner.app.ScreenMemory
import dev.tobins.mealplanner.app.recipes.MealPlace
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.changeFailure
import dev.tobins.mealplanner.app.ui.load
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * What the Adjust screen for the meal at [place] loads, sends and shows while that runs or fails (a plain class in the
 * screen's own [scope], as [PlanState] is; what it loaded stays in the [memory]). Every edit sends the meal's whole list of
 * changes, one at a time: each is made from the answer to the one before, so none overwrites another ([saving]). While one
 * is sent [busy] is up and the screen's buttons are off; an Undo asked for afterwards waits for the saves in progress, as
 * it is made from the meal they leave. A failed save is said with [say] and leaves the meal as it was; one that got no
 * answer in time may have been made all the same, so the meal is asked for again before the next save is made from it
 * (issue 437). A failed refresh keeps what was shown (see [LoadState.refresh]).
 */
internal class AdjustMealState(
    private val server: AdjustMealServer,
    private val scope: CoroutineScope,
    memory: ScreenMemory,
    private val place: MealPlace,
    /** Shows a sentence to the person (a snackbar) and returns when it is gone. */
    private val say: suspend (String) -> Unit,
    /** Shows a sentence with an Undo beside it; true when the person tapped Undo, false when it went away. */
    private val offerUndo: suspend (String) -> Boolean,
) {
    /** The meal's lines as they are loaded, for [RefreshNotice][dev.tobins.mealplanner.app.RefreshNotice]. */
    val loaded = LoadState<MealLines>(memory, "lines:${place.weekStart}:${place.day}:${place.slot}")

    /** What the screen shows of the meal: the spinner, the lines, or why there are none. */
    val lines: Load<MealLines> get() = loaded.value

    /** True while a save is on its way: the edits wait, as a second one would be made from the meal before the first. */
    var busy: Boolean by mutableStateOf(false)
        private set

    /** How often the person asked to load again; a key of the screen's loads. */
    var reloads: Int by mutableIntStateOf(0)
        private set

    /** The recipe's quick add-ons; none when they could not be loaded (Add still works). */
    var addOns: List<AddOn> by mutableStateOf(emptyList())
        private set

    /** The recipe [addOns] were asked for, answered either way. */
    private var addOnsFor: Long? by mutableStateOf(null)

    private val saving = Mutex()

    /** The meal's recipe once the lines are loaded. */
    val recipeId: Long? get() = (lines as? Load.Ready)?.value?.recipeId

    /**
     * Whether the meal can be shown: its add-ons are answered too. Their chips sit above the lines, so showing the lines
     * first moved every line and button down under a finger when the chips came in (issue 368). A recipe without any
     * shows no gap. A reload keeps what is on the screen.
     */
    val addOnsAnswered: Boolean get() = recipeId.let { it == null || it == addOnsFor }

    /** Loads everything again: the retry of an error or of a failed refresh. */
    fun reload() {
        reloads++
    }

    /** Asks for the meal's lines again behind what is shown, answering whether they were answered; a failure keeps them (see [LoadState.refresh]). */
    suspend fun refresh(): Boolean = loaded.refresh { server.mealLines(place.weekStart, place.day, place.slot) }

    /** Loads the add-ons of [recipeId]; without them the screen works, so a failure says nothing. */
    suspend fun loadAddOns(recipeId: Long) {
        (load { server.addOns(recipeId) } as? Load.Ready)?.let { addOns = it.value }
        addOnsFor = recipeId
    }

    /** "Reset to recipe": takes every change away. */
    fun reset(done: String) = save(done) { emptyList() }

    /** Adds the quick add-on [chosen] on top of what the meal has of it. */
    fun add(chosen: QuickAddOn, done: String) = save(done) { it.adding(chosen) }

    /** Leaves [line] out of the meal, or takes an ingredient added to it out again. */
    fun leaveOut(line: MealLine, done: String) = save(done) { it.leavingOut(line) }

    /** Puts a line left out back as the recipe has it. */
    fun putBack(line: MealLine) = save { it.asInRecipe(line) }

    /** Sets the amount of the ingredient [ingredientId], a line's or one added, to [grams]. */
    fun setAmount(ingredientId: Long, grams: Double) = save { it.withAmount(ingredientId, grams) }

    /**
     * Saves the changes [edit] makes of the meal as it is when its turn comes, and shows the meal as it is then.
     * [done] is said with an Undo that takes back this edit only: what it touched goes back as it was, and an edit made
     * since stays. A failure is said once the turn has ended; one without an answer in time asks for the meal again in
     * the turn, so the next save is made from what the server has ([changeFailure]).
     */
    private fun save(done: String? = null, edit: (MealLines) -> List<MealLineChange>) {
        scope.launch {
            var previous = emptyMap<Long, MealLineChange?>()
            var failure: String? = null
            val result = saving.withLock {
                val meal = (lines as? Load.Ready)?.value ?: return@launch
                val changes = edit(meal)
                previous = meal.before(touched(meal.changes(), changes))
                busy = true
                load { server.adjustMeal(place.weekStart, place.day, place.slot, changes) }.also {
                    if (it is Load.Ready) loaded.value = it
                    if (it is Load.Failed) failure = changeFailure(it) { refresh() }
                    busy = false
                }
            }
            if (result is Load.Ready && done != null && offerUndo(done)) save { it.undoing(previous) }
            failure?.let { say(it) }
        }
    }
}
