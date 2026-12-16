package dev.tobins.mealplanner.app.recipes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.PickInput
import dev.tobins.mealplanner.api.RankedRecipes
import dev.tobins.mealplanner.api.RecipeOrder
import dev.tobins.mealplanner.api.RecipeServing
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.WeekPicks
import dev.tobins.mealplanner.app.LoadState
import dev.tobins.mealplanner.app.ScreenMemory
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.changeFailure
import dev.tobins.mealplanner.app.ui.load
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** How the Recipes tab and the recipe's page tell the person something; the screen shows it as a snackbar. */
internal interface PicksVoice {
    /** Says [sentence]; returns when it is gone. */
    suspend fun say(sentence: String)
}

/**
 * What the Recipes tab loads, sends and shows while that runs or fails (issue 472); the composable draws what is here and
 * tells it what the person did. A plain class in the screen's own [scope], as [PlanState][dev.tobins.mealplanner.app.plan.PlanState]
 * is; what it loaded stays in the [memory].
 *
 * The tab shows my recipes as a serving of each is in the week starting on Monday [week] with the offers of the
 * [selected] stores: the stores the account shops at ([shops], read when asked, as the account may change them) except
 * those switched [off] here, in the [order] chosen. The order and the stores switched off are what the person is doing and
 * are kept in the [memory] too, so the tab comes back as it was left, and over a re-created activity by [saver] (the memory
 * is gone then); a cold start begins with every store on and the biggest saving. [startOrder] and [startOff] are what [saver] restores. The week's picks are asked for with the ranking.
 * Picking and unpicking take one recipe at a time ([isBusy]); the answer is the week's picks, and a failure is said.
 */
internal class RecipesTabState(
    private val server: RecipesTabServer,
    private val scope: CoroutineScope,
    private val memory: ScreenMemory,
    private val voice: PicksVoice,
    /** The Monday of the week the tab is for. */
    val week: String,
    startOrder: RecipeOrder? = null,
    startOff: Set<Store>? = null,
    private val shops: () -> Set<Store>,
) {
    /** The ranking as it was loaded, for [RefreshNotice][dev.tobins.mealplanner.app.RefreshNotice]. */
    val loaded = LoadState<RankedRecipes>(memory, "ranked:$week")

    /** What the tab shows of the ranking: the spinner, the recipes, or why there are none. */
    val ranking: Load<RankedRecipes> get() = loaded.value

    /** What the ranking is ordered by. */
    var order: RecipeOrder by mutableStateOf(startOrder ?: memory.recall<RecipeOrder>(ORDER_KEY) ?: RecipeOrder.SAVING)
        private set

    /** The stores the person switched off on this tab; the account's own choice is not changed. */
    var off: Set<Store> by mutableStateOf(startOff ?: memory.recall<Set<Store>>(OFF_KEY).orEmpty())
        private set

    /** The week's picks; none known until they are loaded. */
    var picks: WeekPicks? by mutableStateOf(memory.recall<WeekPicks>("picks:$week"))
        private set

    /** The recipes whose pick is being changed. */
    private var busy: Set<Long> by mutableStateOf(emptySet())

    /** How often the ranking is asked for again, as a retry does: a key of the screen's load. */
    var reloads: Int by mutableIntStateOf(0)
        private set

    private var servingsOf: Map<Long, Int>? = null

    /** The stores the account shops at, each with whether it counts here. */
    val chips: List<StoreChoice> get() = shops().sortedBy { it.ordinal }.map { StoreChoice(it, it !in off) }

    /** The stores whose offers the ranking counts. */
    val selected: Set<Store> get() = shops().filterNot { it in off }.toSet()

    /** How many recipes are picked for the week. */
    val pickedCount: Int get() = picks?.picks?.size ?: 0

    fun isPicked(recipe: RecipeServing): Boolean = picks?.picks?.any { it.recipe.recipeId == recipe.recipeId } == true

    fun isBusy(recipe: RecipeServing): Boolean = recipe.recipeId in busy

    /** Orders the ranking by [chosen]; the next [refresh] asks for it. */
    fun orderBy(chosen: RecipeOrder) {
        order = chosen
        memory.keep(ORDER_KEY, chosen)
    }

    /** Switches [store] off for the ranking, or on again. */
    fun toggle(store: Store) {
        off = if (store in off) off - store else off + store
        memory.keep(OFF_KEY, off)
    }

    /** Asks for the ranking and the week's picks again, as a retry does. */
    fun reload() {
        reloads++
    }

    /**
     * Loads the ranking for the [selected] stores in the [order] chosen, and the week's picks; whether both were answered.
     * With no store selected there is nothing to count offers of, so the ranking is not asked for.
     */
    suspend fun refresh(): Boolean {
        val stores = selected
        val rankedAnswered = stores.isEmpty() || loaded.refresh { server.ranked(week, order, stores) }
        val picked = load { server.picks(week) }
        if (picked is Load.Ready) show(picked.value)
        return rankedAnswered && picked is Load.Ready
    }

    /** Picks [recipe] for the week, with the servings the recipe makes, or takes its pick back. */
    fun togglePick(recipe: RecipeServing) {
        if (isBusy(recipe)) return
        busy = busy + recipe.recipeId
        val wasPicked = isPicked(recipe)
        scope.launch {
            val result = load {
                if (wasPicked) server.unpick(week, recipe.recipeId) else server.pick(week, recipe.recipeId, servingsFor(recipe.recipeId))
            }
            busy = busy - recipe.recipeId
            when (result) {
                is Load.Ready -> show(result.value)
                is Load.Failed -> voice.say(changeFailure(result, RecipesMsg.PICK_FAILED) { refresh() })
                Load.Loading -> Unit
            }
        }
    }

    /** What the recipe makes: a pick is for that many servings, so that the shopping list holds what cooking it once takes; 1 when it says none. */
    private suspend fun servingsFor(recipeId: Long): Int {
        val known = servingsOf ?: server.recipes().mapNotNull { r -> r.servings?.let { r.id to it } }.toMap().also { servingsOf = it }
        return known[recipeId]?.coerceIn(1, PickInput.MAX_SERVINGS) ?: 1
    }

    private fun show(week: WeekPicks) {
        picks = week
        memory.keep("picks:${week.weekStart}", week)
    }

    companion object {
        /**
         * Keeps the [order] and the stores [off] when Android re-creates the activity and makes a new state with them by
         * [create]; what the state loaded is not kept, it is asked for again.
         */
        fun saver(create: (RecipeOrder, Set<Store>) -> RecipesTabState) = listSaver<RecipesTabState, String>(
            save = { listOf(it.order.name) + it.off.map { store -> store.name } },
            restore = { saved ->
                create(
                    RecipeOrder.entries.firstOrNull { it.name == saved[0] } ?: RecipeOrder.SAVING,
                    saved.drop(1).mapNotNull { name -> Store.entries.firstOrNull { it.name == name } }.toSet(),
                )
            },
        )

        private const val ORDER_KEY = "ranked-order"
        private const val OFF_KEY = "ranked-stores-off"
    }
}

/** A store's chip on the tab: whether its offers count. */
internal data class StoreChoice(val store: Store, val on: Boolean)
