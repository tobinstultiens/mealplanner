package dev.tobins.mealplanner.app.plan

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.DinnerSuggestions
import dev.tobins.mealplanner.api.PlannedMeal
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.api.WeekPlan
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.changeFailureSentence
import dev.tobins.mealplanner.app.ui.load
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * What "Another recipe" for [meal] of the week starting [weekStart] loads, sends and shows while that runs or fails (a
 * plain class in the screen's own [scope], as [PlanningState] is). Choosing a recipe or "Let the planner choose" changes
 * the meal on the server, one change at a time ([busy]), and gives the week's plan to [onChanged]; a refusal is said with
 * [say]. Hiding a recipe for the week does not wait for a change that runs, as it never did.
 */
internal class AnotherDinnerState(
    private val server: PlanningServer,
    private val scope: CoroutineScope,
    private val weekStart: String,
    private val meal: PlannedMeal,
    private val strings: () -> Strings,
    /** Shows a sentence to the person (a snackbar) and returns when it is gone. */
    private val say: suspend (String) -> Unit,
    private val onChanged: (WeekPlan) -> Unit,
) {
    /** The suggestions on show. */
    var page: Load<DinnerSuggestions> by mutableStateOf(Load.Loading)
        private set

    /** True when the server has no suggestions: a server from before them. */
    var oldServer: Boolean by mutableStateOf(false)
        private set

    /** My recipes, null until they are known: the screen works without them, only its photos wait. */
    var myRecipes: List<RecipeSummary>? by mutableStateOf(null)
        private set

    /** True while a change of the meal is on its way. */
    var busy: Boolean by mutableStateOf(false)
        private set

    /** How often the suggestions are to be asked for again: after a recipe was hidden, or the person asked to retry. */
    var rescored: Int by mutableIntStateOf(0)
        private set

    /** Asks for the suggestions again: the retry of their error. */
    fun rescore() {
        rescored++
    }

    /** Loads the suggestions after [seen] or for the search [query]; a search waits for the typing to pause. */
    suspend fun loadSuggestions(seen: List<Long>, query: String?) {
        if (query != null) delay(SEARCH_PAUSE_MS)
        // The meal's own recipe is no other dinner; a search finds every meal, that one too.
        val shown = if (query == null) seen + meal.recipeId else seen
        val loaded = load { server.dinnerSuggestions(weekStart, shown, SUGGESTIONS_SHOWN, query) }
        oldServer = loaded is Load.Ready && loaded.value == null
        page = when (loaded) {
            is Load.Ready -> Load.Ready(loaded.value ?: DinnerSuggestions(emptyList(), more = false))
            is Load.Failed -> loaded
            Load.Loading -> Load.Loading
        }
    }

    /** Loads my recipes for their photos; a failure leaves the screen as it is. */
    suspend fun loadMyRecipes() {
        runCatching { server.myRecipes() }.onSuccess { myRecipes = it }
    }

    /** Puts the recipe in the meal, locked, as one chosen by hand. */
    fun choose(recipeId: Long) = change { server.chooseRecipe(weekStart, meal.day, meal.slot, recipeId) }

    /** "Let the planner choose": the planner's own next choice for the meal. */
    fun letPlannerChoose() = change { server.rerollMeal(weekStart, meal.day, meal.slot) }

    /** "Not this week": hides the recipe, and the suggestions are asked for again without it. */
    fun hide(recipeId: Long) {
        scope.launch {
            when (val hidden = load { server.hideForWeek(weekStart, recipeId, hidden = true) }) {
                is Load.Ready -> rescored++
                is Load.Failed -> say(changeFailureSentence(hidden))
                Load.Loading -> Unit
            }
        }
    }

    /** Changes the meal on the server and leaves with the plan; a refusal (an eaten meal, an old server) is said. */
    private fun change(action: suspend () -> WeekPlan?) {
        if (busy) return
        busy = true
        scope.launch {
            when (val result = load(action)) {
                is Load.Ready -> result.value?.let(onChanged) ?: say(strings()(PlanMsg.PLAN_CHOOSE_UNSUPPORTED))
                is Load.Failed -> say(changeFailureSentence(result))
                Load.Loading -> Unit
            }
            busy = false
        }
    }
}
