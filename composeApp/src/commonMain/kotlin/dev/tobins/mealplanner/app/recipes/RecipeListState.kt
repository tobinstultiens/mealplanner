package dev.tobins.mealplanner.app.recipes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.app.LoadState
import dev.tobins.mealplanner.app.Msg
import dev.tobins.mealplanner.app.ScreenMemory
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.changeFailure
import dev.tobins.mealplanner.app.ui.load
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** How "My recipes" tells the person something; the tab shows it as a snackbar. */
internal interface RecipeListVoice {
    /** Says [sentence]; returns when it is gone. */
    suspend fun say(sentence: String)
}

/**
 * What the Recipes tab's part "My recipes" (issue 533) loads, sends and shows while that runs or fails; the composable draws
 * what is here and tells it what the person did. A plain class in the screen's own [scope], as
 * [RecipesTabState] is; what it loaded stays in the [memory]. What is typed, the filter chosen and the selection stay
 * with the composable, which asks [shown] for the rows they leave; [onChanged] tells it that a change of the selected recipes
 * went through, which ends selecting.
 *
 * My recipes are [loaded] (kept under `recipes`); a failed refresh keeps what was shown. Changes of the
 * selected recipes take one at a time ([acting]): a second tap meanwhile does nothing. A change that got no answer in time
 * may have been made all the same, so my recipes are asked for again before that is said (issue 437).
 */
internal class RecipeListState(
    private val server: RecipeListServer,
    private val scope: CoroutineScope,
    memory: ScreenMemory,
    private val strings: () -> Strings,
    private val voice: RecipeListVoice,
    private val onChanged: () -> Unit,
) {
    /** My recipes as they are loaded, for [RefreshNotice][dev.tobins.mealplanner.app.RefreshNotice]. */
    val loaded = LoadState<List<RecipeSummary>>(memory, "recipes")

    /** What the screen shows of my recipes: the spinner, the recipes, or why there are none. */
    val recipes: Load<List<RecipeSummary>> get() = loaded.value

    /** True while a change of the selected recipes is on its way. */
    var acting: Boolean by mutableStateOf(false)
        private set

    /** How often my recipes are to be asked for again: after a retry or an adding in the bank; a key of the screen's load. */
    var reloads: Int by mutableIntStateOf(0)
        private set

    /** Asks for my recipes again. */
    fun reload() {
        reloads++
    }

    /** Loads my recipes; whether they were answered. */
    suspend fun refresh(): Boolean = loaded.refresh { server.recipes() }

    /** My recipes, none while they are not loaded. */
    private val mine: List<RecipeSummary> get() = (recipes as? Load.Ready)?.value.orEmpty()

    /** How many of my recipes there are; null while they are not known, so that the tab shows no number yet. */
    val count: Int? get() = (recipes as? Load.Ready)?.value?.size

    /** How many of my recipes [filter] leaves, whatever is typed in the search. */
    fun count(filter: MineFilter): Int = mine.count { it.passes(filter) }

    /** My recipes that [filter] leaves and that match [query] (the name or a tag), as the list shows them. */
    fun shown(filter: MineFilter, query: String): List<RecipeSummary> = mineShown(mine, filter, query)

    /**
     * Puts the selected recipes back in the bank. Only recipes of the cooking site not changed in the app go back; the rest
     * are left out and counted, and when none can go that is said.
     */
    fun removeFromMine(selected: List<RecipeSummary>) {
        val removal = removalOf(selected)
        if (removal.ids.isEmpty()) {
            scope.launch { voice.say(strings()(RecipesMsg.NOTHING_TO_REMOVE)) }
        } else {
            change(RecipesMsg.REMOVE_FAILED, { server.removeRecipes(removal.ids) }) {
                val t = strings()
                t.plural(RecipesPlural.REMOVED_MANY, removal.ids.size) +
                    if (removal.kept > 0) ". " + t.plural(RecipesPlural.KEPT_MADE_IN_APP, removal.kept) else ""
            }
        }
    }

    /**
     * "Copy one of mine": a copy of [recipe], which [onCopied] opens in the editor. One at a time ([acting]); my recipes are
     * asked for again, as the copy is one of them now.
     */
    fun copy(recipe: RecipeSummary, onCopied: (Long) -> Unit) = act(RecipesMsg.COPY_FAILED, { server.copy(recipe.id) }) { copy ->
        refresh()
        onChanged()
        onCopied(copy.summary.id)
    }

    /**
     * "Undo" on the bar of a recipe deleted from its page ([deleted]): the server brings it back as it was, my recipes are
     * asked for again, and [onRestored] opens it. Too late, the server says it cannot, and that is said.
     */
    fun restore(deleted: RecipeUndoOffer.Deleted, onRestored: (Long) -> Unit) =
        act(RecipesMsg.RESTORE_FAILED, { server.restore(deleted.recipeId) }) {
            refresh()
            onChanged()
            onRestored(deleted.recipeId)
        }

    /** Sends [call] when no other change is on its way, and runs [done] with its answer; a failure says so with [failed]. */
    private fun <T> act(failed: Msg, call: suspend () -> T, done: suspend (T) -> Unit) {
        if (acting) return
        acting = true
        scope.launch {
            val result = load(call)
            acting = false
            when (result) {
                is Load.Ready -> done(result.value)
                is Load.Failed -> voice.say(changeFailure(result, failed) { refresh() })
                Load.Loading -> Unit
            }
        }
    }

    /** Runs a change of the selected recipes, which answers my recipes; leaves selecting and says [message] of it. */
    private fun change(failed: Msg, call: suspend () -> List<RecipeSummary>, message: () -> String) {
        if (acting) return
        acting = true
        scope.launch {
            val result = load(call)
            val failure = (result as? Load.Failed)?.let { changeFailure(it, failed) { refresh() } }
            acting = false
            if (result is Load.Ready) {
                show(result.value)
                onChanged()
                voice.say(message())
            }
            failure?.let { voice.say(it) }
        }
    }

    /** Shows [recipes] as my recipes now, after a change that answered them. */
    private fun show(recipes: List<RecipeSummary>) {
        loaded.value = Load.Ready(recipes)
    }
}
