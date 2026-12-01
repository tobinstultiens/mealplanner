package dev.tobins.mealplanner.app.recipes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.CookingRepoSetting
import dev.tobins.mealplanner.api.CookingSyncStatus
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.app.LoadState
import dev.tobins.mealplanner.app.ScreenMemory
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.changeFailure
import dev.tobins.mealplanner.app.ui.load
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** How the bank tells the person something; the screen shows it as a snackbar. */
internal interface BankVoice {
    /** Says [sentence]; returns when it is gone. */
    suspend fun say(sentence: String)

    /**
     * Says that recipes were added ([message]), with how many of their ingredients are [unlinked] and "Undo"; true when the
     * person tapped "Undo". Returns when the snackbar is gone.
     */
    suspend fun announceAdded(message: String, unlinked: Int): Boolean
}

/**
 * What the recipe bank loads, sends and shows while that runs or fails; the composable draws what is here and tells it what
 * the person did. A plain class in the screen's own [scope], as [PlanState][dev.tobins.mealplanner.app.plan.PlanState] is;
 * what it loaded stays in the [memory]. What is typed, the section looked at and the selection stay with the composable;
 * [onAdded] tells it that an adding went through, which ends selecting.
 *
 * The bank is [loaded] (kept under [BANK_KEY]) and asked for again after each change; a failed refresh keeps what was
 * shown. The cooking-site line ([syncStatus]) keeps the line it had when its fetch fails. Adding takes one change at a
 * time ([acting]): a second tap meanwhile does nothing.
 */
internal class RecipeBankState(
    private val server: RecipeBankServer,
    private val scope: CoroutineScope,
    memory: ScreenMemory,
    private val strings: () -> Strings,
    private val voice: BankVoice,
    private val onAdded: () -> Unit,
) {
    /** The bank as it is loaded, for [RefreshNotice][dev.tobins.mealplanner.app.RefreshNotice]. */
    val loaded = LoadState<List<RecipeSummary>>(memory, BANK_KEY)

    /** What the screen shows of the bank: the spinner, the recipes, or why there are none. */
    val bank: Load<List<RecipeSummary>> get() = loaded.value

    /** The cooking-site line: the last sync and where the bank comes from; null until known. */
    var syncStatus: CookingSyncStatus? by mutableStateOf(null)
        private set

    /** True while an adding is on its way. */
    var acting: Boolean by mutableStateOf(false)
        private set

    /** True while the cooking site is being synced. */
    var syncing: Boolean by mutableStateOf(false)
        private set

    /** How often the bank is to be asked for again: after a change, a sync, or a retry; a key of the screen's load. */
    var reloads: Int by mutableIntStateOf(0)
        private set

    /** Asks for the bank again. */
    fun reload() {
        reloads++
    }

    /** Loads the bank and the cooking-site line. */
    suspend fun refresh() {
        refreshBank()
        // A failed fetch keeps the line that was shown.
        (load { server.cookingSyncStatus() } as? Load.Ready)?.value?.let { syncStatus = it }
    }

    /** Loads the bank, which is all an adding changes; whether it was answered. */
    private suspend fun refreshBank(): Boolean =
        // A server from before the bank has none: an empty one, which only a typed address can open.
        loaded.refresh { server.recipeBank() ?: emptyList() }

    /**
     * Adds [recipes] (one or several) to my recipes and tells so, with "Undo". When no answer came in time the server may
     * have added them all the same, so the bank is asked for again before that is said (issue 437).
     */
    fun add(recipes: List<RecipeSummary>) {
        if (acting || recipes.isEmpty()) return
        acting = true
        val ids = recipes.map { it.id }
        scope.launch {
            val result = load { setAdded(ids, added = true) }
            val failure = (result as? Load.Failed)?.let { changeFailure(it, RecipesMsg.ADDED_FAILED) { refreshBank() } }
            acting = false
            when (result) {
                is Load.Ready -> {
                    (loaded.value as? Load.Ready)?.let { loaded.value = Load.Ready(it.value.filter { recipe -> recipe.id !in ids }) }
                    onAdded()
                    val t = strings()
                    val message = if (recipes.size == 1) t(RecipesMsg.ADDED_ONE, recipes.single().title) else t.plural(RecipesPlural.ADDED_MANY, recipes.size)
                    if (voice.announceAdded(message, unlinkedIngredients(result.value.filter { it.id in ids }))) {
                        (load { setAdded(ids, added = false) } as? Load.Failed)?.let { voice.say(changeFailure(it, RecipesMsg.REMOVE_FAILED) { refreshBank() }) }
                        reload()
                    }
                }
                is Load.Failed -> failure?.let { voice.say(it) }
                Load.Loading -> Unit
            }
        }
    }

    /** Adds the recipes [ids] to my recipes, or puts them back, in one call; answers what the recipes are now. */
    private suspend fun setAdded(ids: List<Long>, added: Boolean): List<RecipeSummary> =
        if (ids.size == 1) listOf(server.setRecipeAdded(ids.single(), added).summary) else server.setRecipesAdded(ids, added)

    /** Syncs the cooking site, loads the bank again and says what came of it. */
    fun sync() {
        syncing = true
        scope.launch {
            val outcome = syncCookingSite(server, strings(), bank = true) { refreshBank() }
            syncing = false
            reload()
            voice.say(outcome.message)
        }
    }

    /**
     * Sets where the bank comes from and imports from there at once. The person's dialog stays, saying "Importing…", until
     * this is done ([onSaved] then closes it): closing it first would cancel this, as its scope goes with it. Throws when
     * the call fails, which the dialog says.
     */
    suspend fun saveRepo(setting: CookingRepoSetting, onSaved: () -> Unit) {
        val outcome = saveCookingRepo(server, strings(), setting, { syncStatus = it }) { refreshBank() }
        onSaved()
        // The bank and the line above it show what the import found.
        reload()
        outcome?.let { scope.launch { voice.say(it.message) } }
    }
}
