package dev.tobins.mealplanner.app.recipes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.GenerateRequest
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.app.LoadState
import dev.tobins.mealplanner.app.Msg
import dev.tobins.mealplanner.app.ScreenMemory
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.changeFailure
import dev.tobins.mealplanner.app.ui.failedFrom
import dev.tobins.mealplanner.app.ui.failureSentence
import dev.tobins.mealplanner.app.ui.load
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** How the Recipes tab tells the person something; the screen shows it as a snackbar. */
internal interface RecipeListVoice {
    /** Says [sentence]; returns when it is gone. */
    suspend fun say(sentence: String)

    /** Says [message], with an action [actionLabel] when that is not null; true when the person tapped it. Returns when the snackbar is gone. */
    suspend fun offer(message: String, actionLabel: String?): Boolean
}

/**
 * What the Recipes tab loads, sends and shows while that runs or fails; the composable draws what is here and tells it what
 * the person did. A plain class in the screen's own [scope], as [PlanState][dev.tobins.mealplanner.app.plan.PlanState] is;
 * what it loaded stays in the [memory]. What is typed, the choice above the list, the selection and the open dialog stay
 * with the composable; [onChanged] tells it that a change of the selected recipes went through, which ends selecting.
 *
 * My recipes are [loaded] (kept under `recipes`) and asked for again after a sync or a generated recipe; a failed refresh
 * keeps what was shown. A row's switch changes at once ([pending]) and goes back when the change fails; changes of the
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

    /** What a row's switch was just set to, until the server has answered: the row shows it at once and goes back if the change fails. */
    var pending: Map<Long, Boolean> by mutableStateOf(emptyMap())
        private set

    /** True while a change of the selected recipes is on its way. */
    var acting: Boolean by mutableStateOf(false)
        private set

    /** True while the cooking site is being synced. */
    var syncing: Boolean by mutableStateOf(false)
        private set

    /** How often the lists are to be asked for again: after a sync, a generated recipe, or a retry; a key of the screen's loads. */
    var reloads: Int by mutableIntStateOf(0)
        private set

    /** Asks for my recipes (and the bank on offer) again. */
    fun reload() {
        reloads++
    }

    /** Loads my recipes; whether they were answered. */
    suspend fun refresh(): Boolean = loaded.refresh { server.recipes() }

    /** Puts [recipe] in the rotation or takes it out, as its row's switch was set. */
    fun setRotation(recipe: RecipeSummary, inRotation: Boolean) {
        pending = pending + (recipe.id to inRotation)
        scope.launch {
            val result = load { server.setRecipeRotation(recipe.id, inRotation) }
            if (result is Load.Ready) (loaded.value as? Load.Ready)?.let { show(it.value.replacing(result.value.summary)) }
            val failure = (result as? Load.Failed)?.let { changeFailure(it, RecipesMsg.ROTATION_FAILED) { refresh() } }
            // The row is the server's again, which on a failure is as it was, before the sentence is shown: that waits until it is gone.
            pending = pending - recipe.id
            failure?.let { voice.say(it) }
        }
    }

    /** Puts the recipes [ids] in the rotation or takes them out, in one call. */
    fun setRotation(ids: Set<Long>, inRotation: Boolean) {
        val plural = if (inRotation) RecipesPlural.IN_ROTATION_NOW else RecipesPlural.OUT_OF_ROTATION_NOW
        change(RecipesMsg.ROTATION_FAILED, { server.setRecipesRotation(ids.toList(), inRotation) }) { strings().plural(plural, ids.size) }
    }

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

    /**
     * Syncs the cooking site and says what came of it; with new recipes in the bank (when the server has one, [bank]) the
     * snackbar offers to show them, and [onShow] opens the bank when the person takes it up.
     */
    fun sync(bank: Boolean, onShow: () -> Unit) {
        syncing = true
        scope.launch {
            val t = strings()
            val outcome = syncCookingSite(server, t, bank) { refresh() }
            syncing = false
            reload()
            if (voice.offer(outcome.message, if (outcome.newInBank > 0) t(RecipesMsg.SHOW) else null)) onShow()
        }
    }

    /**
     * Has the server write a recipe, asks for the lists again and answers the new recipe's id; throws when that fails, which
     * the dialog says. When no answer came in its four minutes the server may still be writing it (issue 437): my recipes
     * are asked for again and what they show is said, and null is answered, so that the dialog closes, as a Plan's dialog
     * does then, and the person sees the list as the server has it before writing another.
     */
    suspend fun generate(request: GenerateRequest): Long? {
        val written = try {
            server.generateRecipe(request)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val failed = failedFrom(e)
            if (!failed.timedOut) throw e
            val sentence = changeFailure(failed) { refresh() }
            scope.launch { voice.say(sentence) }
            return null
        }
        reload()
        return written.summary.id
    }
}
