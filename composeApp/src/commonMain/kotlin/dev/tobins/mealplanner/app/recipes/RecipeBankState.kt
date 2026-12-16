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
 * What the Recipes tab's part "Bank" (issue 533) loads, sends and shows while that runs or fails; the composable draws what is
 * here and tells it what the person did. A plain class in the screen's own [scope], as [RecipesTabState] is; what it loaded
 * stays in the [memory]. The section looked at and the selection stay with the composable; [onChanged] tells it that the
 * account's recipes changed (an adding went through or was undone, a sync or an import ran), which ends selecting and
 * loads the tab's other parts again.
 *
 * The bank is [loaded] (kept under [BANK_KEY]); a failed refresh keeps what was shown. A recipe added stays in the list as
 * "Added" ([isAdded]) until the bank is loaded again, which leaves it out; it no longer counts. The cooking-site line
 * ([syncStatus]) keeps the line it had when its fetch fails. Adding takes one change at a time ([acting]): a second tap
 * meanwhile does nothing.
 */
internal class RecipeBankState(
    private val server: RecipeBankServer,
    private val scope: CoroutineScope,
    memory: ScreenMemory,
    private val strings: () -> Strings,
    private val voice: BankVoice,
    private val onChanged: () -> Unit,
) {
    /** The bank as it is loaded, for [RefreshNotice][dev.tobins.mealplanner.app.RefreshNotice]. */
    val loaded = LoadState<List<RecipeSummary>>(memory, BANK_KEY)

    /** What the screen shows of the bank: the spinner, the recipes, or why there are none. */
    val bank: Load<List<RecipeSummary>> get() = loaded.value

    /** The cooking-site line: the last sync and where the bank comes from; null until known. */
    var syncStatus: CookingSyncStatus? by mutableStateOf(null)
        private set

    /** The recipes added here since the bank was loaded, which it still shows as "Added". */
    var added: Set<Long> by mutableStateOf(emptySet())
        private set

    /** The recipes in the bank that are not added yet; null while they are not known, so that the tab shows no number yet. */
    val count: Int? get() = (bank as? Load.Ready)?.value?.count { it.id !in added }

    fun isAdded(recipe: RecipeSummary): Boolean = recipe.id in added

    /**
     * The bank's recipes in [section] (all when null) that match what is typed in the tab's search ([query], issue 581), as the
     * list shows them, "Added" ones among them.
     */
    fun shown(section: String?, query: String = ""): List<RecipeSummary> = bankShown((bank as? Load.Ready)?.value.orEmpty(), section, query)

    /** The recipes of [shown] that can still be added: what "Select all" ticks. */
    fun toAdd(section: String?, query: String = ""): List<RecipeSummary> = shown(section, query).filterNot(::isAdded)

    /**
     * The small print under the bank's rows: how to read a recipe while some are shown; with none, that nothing matches what
     * is typed, and when a [section] is chosen, how many match in the other sections, which "All sections" shows.
     */
    fun footer(section: String?, query: String): String {
        val t = strings()
        val needle = query.trim()
        return when {
            shown(section, needle).isNotEmpty() -> t(RecipesMsg.PRESS_TO_READ)
            needle.isEmpty() -> t(RecipesMsg.NO_RECIPES_MATCH)
            section != null && shown(null, needle).isNotEmpty() -> t.plural(RecipesPlural.BANK_NO_MATCH_IN_SECTION, shown(null, needle).size, needle, section)
            else -> t(RecipesMsg.BANK_NO_MATCH, needle)
        }
    }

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
    private suspend fun refreshBank(): Boolean {
        // A server from before the bank has none: an empty one, which only a typed address can open.
        val answered = loaded.refresh { server.recipeBank() ?: emptyList() }
        // A recipe the bank lists is not added, also one added here and since taken out of my recipes elsewhere.
        if (answered) (loaded.value as? Load.Ready)?.value?.let { fresh -> added = added - fresh.map { it.id }.toSet() }
        return answered
    }

    /**
     * Adds [recipes] (one or several) to my recipes and tells so, with "Undo". When no answer came in time the server may
     * have added them all the same, so the bank is asked for again before that is said (issue 437).
     */
    fun add(recipes: List<RecipeSummary>) {
        val ids = recipes.map { it.id }.filterNot { it in added }
        if (acting || ids.isEmpty()) return
        acting = true
        scope.launch {
            val result = load { setAdded(ids, added = true) }
            val failure = (result as? Load.Failed)?.let { changeFailure(it, RecipesMsg.ADDED_FAILED) { refreshBank() } }
            acting = false
            when (result) {
                is Load.Ready -> {
                    added = added + ids
                    onChanged()
                    val t = strings()
                    val message = if (ids.size == 1) t(RecipesMsg.ADDED_ONE, recipes.first { it.id == ids.single() }.title) else t.plural(RecipesPlural.ADDED_MANY, ids.size)
                    if (voice.announceAdded(message, unlinkedIngredients(result.value.filter { it.id in ids }))) {
                        when (val undone = load { setAdded(ids, added = false) }) {
                            is Load.Failed -> voice.say(changeFailure(undone, RecipesMsg.REMOVE_FAILED) { refreshBank() })
                            else -> added = added - ids
                        }
                        onChanged()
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
            onChanged()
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
        onChanged()
        outcome?.let { scope.launch { voice.say(it.message) } }
    }
}

/** The key under which the bank is kept in [ScreenMemory]. */
internal const val BANK_KEY = "bank"
