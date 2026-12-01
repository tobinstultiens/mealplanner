package dev.tobins.mealplanner.app.plan

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.DinnerSuggestions
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.api.WeekPlan
import dev.tobins.mealplanner.api.WeekPlanning
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.failureSentence
import dev.tobins.mealplanner.app.ui.load
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Suggestions on one screen, as the owner asked for about six (issue 255). */
internal const val SUGGESTIONS_SHOWN = 6

/** How long the search waits after a key before it asks the server, so that typing a word is one request. */
internal const val SEARCH_PAUSE_MS = 300L

/**
 * What the planning screen of the week starting [weekStart] loads, sends and shows while that runs or fails; the
 * composable draws what is here and tells it what the person did (a plain class in the screen's own [scope], as
 * [PlanState] is). The suggestions already seen and the search typed stay with the composable, saved across rotation:
 * they are what the person is doing, and they are what the loads are keyed on.
 *
 * One change goes at a time: a tap made while another runs is ignored, as the buttons are disabled meanwhile ([busy]).
 * [busy] stays up while the sentence of a failure is on the screen, because [say] returns only when it is gone.
 * [onPlanned] gets the week's plan once it is planned.
 *
 * A change's answer is shown with the suggestions asked for after it, not before them (issue 433): the hidden recipes'
 * rows are under the suggestions, and a new page arriving after them moved those rows down a card while their "Show
 * again" could be tapped. Shown together, the screen moves once, while its buttons still wait.
 */
internal class PlanningState(
    private val server: PlanningServer,
    private val scope: CoroutineScope,
    private val weekStart: String,
    /** Shows a sentence to the person (a snackbar) and returns when it is gone. */
    private val say: suspend (String) -> Unit,
    private val onPlanned: (WeekPlan) -> Unit,
) {
    /** The week's choices; null inside once loaded means a server from before the screen. */
    var planning: Load<WeekPlanning?> by mutableStateOf(Load.Loading)
        private set

    /** The suggestions on show. */
    var page: Load<DinnerSuggestions> by mutableStateOf(Load.Loading)
        private set

    /** My recipes, null until they are known: the screen works without them, only its photos wait. */
    var myRecipes: List<RecipeSummary>? by mutableStateOf(null)
        private set

    /** True while a change or the planning of the week is on its way. */
    var busy: Boolean by mutableStateOf(false)
        private set

    /** How often the person asked to load again; a key of the screen's loads. */
    var reloads: Int by mutableIntStateOf(0)
        private set

    /** How often the suggestions are to be asked for again: after every change, a chosen or hidden recipe goes and the rest are scored again. */
    var rescored: Int by mutableIntStateOf(0)
        private set

    /** A change's answer, held until the suggestions asked for after it (the [rescored] it made) are in. */
    private var answered: Pair<WeekPlanning, Int>? = null

    /** Asks for everything again: the retry of an error. */
    fun reload() {
        reloads++
    }

    /** Asks for the suggestions again: the retry of their error. */
    fun rescore() {
        rescored++
    }

    suspend fun loadPlanning() {
        planning = load { server.planning(weekStart) }
    }

    /**
     * Loads the suggestions after [seen] ("Show others") or for the search [query]; a search waits for the typing to pause.
     * The answer of a change made before they were asked for is shown with them, and the buttons are free again.
     */
    suspend fun loadSuggestions(seen: List<Long>, query: String?) {
        val asked = rescored
        if (query != null) delay(SEARCH_PAUSE_MS)
        // The screen is only shown by a server that has the suggestions: none from one that has not is nothing to suggest.
        page = load { server.dinnerSuggestions(weekStart, seen, SUGGESTIONS_SHOWN, query) ?: DinnerSuggestions(emptyList(), more = false) }
        answered?.takeIf { (_, after) -> asked >= after }?.let { (week, _) ->
            planning = Load.Ready(week)
            answered = null
            busy = false
        }
    }

    /** Loads my recipes for their photos; a failure leaves the screen as it is. */
    suspend fun loadMyRecipes() {
        runCatching { server.myRecipes() }.onSuccess { myRecipes = it }
    }

    fun choose(recipeId: Long) = change { server.chooseDinner(weekStart, recipeId, chosen = true) }

    fun takeOut(recipeId: Long) = change { server.chooseDinner(weekStart, recipeId, chosen = false) }

    fun hide(recipeId: Long) = change { server.hideForWeek(weekStart, recipeId, hidden = true) }

    fun showAgain(recipeId: Long) = change { server.hideForWeek(weekStart, recipeId, hidden = false) }

    /** "Done" or "Fill the rest": plans the week and leaves with its plan. */
    fun done() = finish { server.planningDone(weekStart) }

    /** Plans the week in one go, for a server from before the screen. */
    fun generate() = finish { server.generatePlan(weekStart) }

    /**
     * Runs a change of the week's choices and asks for the suggestions again; the planning it returns is shown with them
     * ([loadSuggestions]), and the buttons wait until then. A refusal is said.
     */
    private fun change(action: suspend () -> WeekPlanning) {
        if (busy) return
        busy = true
        scope.launch {
            when (val result = load(action)) {
                is Load.Ready -> {
                    rescored++
                    answered = result.value to rescored
                }
                is Load.Failed -> {
                    say(failureSentence(result))
                    busy = false
                }
                Load.Loading -> busy = false
            }
        }
    }

    private fun finish(plan: suspend () -> WeekPlan) {
        if (busy) return
        busy = true
        scope.launch {
            when (val result = load(plan)) {
                is Load.Ready -> onPlanned(result.value)
                is Load.Failed -> say(failureSentence(result))
                Load.Loading -> Unit
            }
            busy = false
        }
    }
}
