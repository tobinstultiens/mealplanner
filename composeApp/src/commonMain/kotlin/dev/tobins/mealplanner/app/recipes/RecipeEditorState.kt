package dev.tobins.mealplanner.app.recipes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.RecipeKeeps
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.changeFailureSentence
import dev.tobins.mealplanner.app.ui.failureSentence
import dev.tobins.mealplanner.app.ui.load
import dev.tobins.mealplanner.recipes.PlainLines
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/**
 * What the recipe editor loads, sends and shows while that runs or fails (a plain class in the screen's own [scope], as
 * [dev.tobins.mealplanner.app.plan.PlanState] is), around the rows being edited ([draft], which [RecipeDraft] changes). It
 * loads the account's ingredients and the recipe of [recipeId], looks pasted lines up, makes an ingredient of a NEVO food
 * and saves; [say] shows a failure's sentence (a snackbar). Adding and looking up take one turn at a time ([busy]), and a
 * save once ([saving]); what each answers goes into the draft as it is when the answer comes. A failed load is [failure],
 * with a retry ([reload]). What is typed, which dialog is open and where the focus is stay with the composable.
 */
internal class RecipeEditorState(
    private val server: RecipeEditorServer,
    private val scope: CoroutineScope,
    private val recipeId: Long?,
    place: Place,
    private val strings: () -> Strings,
    private val say: suspend (String) -> Unit,
    /** Called with the recipe's id once it is saved. */
    private val onSaved: (Long?) -> Unit,
) {
    /**
     * What a re-created activity keeps: the rows as they are, the recipe as it was loaded or last saved (to tell what is
     * unsaved; null before it is loaded) and the id a new recipe got once saved, so that saved again it is changed, not made twice.
     */
    @Serializable
    data class Place(val draft: RecipeDraft, val baseline: RecipeDraft?, val savedId: Long?)

    /** The rows being edited; the screen changes it as the person types. */
    var draft: RecipeDraft by mutableStateOf(place.draft)

    /** The recipe as it was loaded (or last saved); null until it is loaded. A draft that differs is unsaved. */
    var baseline: RecipeDraft? by mutableStateOf(place.baseline)
        private set

    private var savedId: Long? = place.savedId

    /** What the screen keeps over a re-created activity. */
    val place: Place get() = Place(draft, baseline, savedId)

    /** The account's ingredients: the spinner, the list, or why there is none. */
    var catalogue: Load<List<Ingredient>> by mutableStateOf(Load.Loading)
        private set

    /** Why the recipe to edit could not be loaded. */
    var recipeFailed: Load.Failed? by mutableStateOf(null)
        private set

    /** True while a save is on its way. */
    var saving: Boolean by mutableStateOf(false)
        private set

    /** True while an ingredient is made for a food or pasted lines are looked up: one at a time. */
    var busy: Boolean by mutableStateOf(false)
        private set

    /** How often the person asked to load again; a key of the screen's load. */
    var reloads: Int by mutableIntStateOf(0)
        private set

    /** The account's ingredients once loaded. */
    val ingredients: List<Ingredient>? get() = (catalogue as? Load.Ready)?.value

    /** What failed to load, the recipe's or the catalogue's; null when nothing did. */
    val failure: Load.Failed? get() = recipeFailed ?: catalogue as? Load.Failed

    /** Whether the editor can be shown: the ingredients and the recipe are loaded. */
    val ready: Boolean get() = ingredients != null && baseline != null

    /** Loads everything again: the retry of an error. */
    fun reload() {
        reloads++
    }

    /** Loads the ingredients and, for an existing recipe, the recipe, which becomes the draft unless one was restored. */
    suspend fun load() {
        recipeFailed = null
        catalogue = load { server.ingredients() }
        // A restored draft is what was typed: the load must not replace it.
        if (recipeId == null || baseline != null) return
        when (val result = load { server.recipe(recipeId) }) {
            is Load.Ready -> {
                draft = result.value.toDraft()
                baseline = draft
            }
            is Load.Failed -> recipeFailed = result
            Load.Loading -> Unit
        }
    }

    /**
     * The ingredient [found] is: one of the account's, or one made now for a NEVO food it did not have. Null when that
     * failed, which is said.
     */
    suspend fun ingredientOf(found: Found): Ingredient? = when (found) {
        is Found.Mine -> found.ingredient
        is Found.NewFood -> {
            val all = ingredients.orEmpty()
            when (val made = load { server.createIngredient(IngredientInput(nameFor(found.food, all), nevoCode = found.food.nevoCode)) }) {
                is Load.Ready -> made.value.also { catalogue = Load.Ready(all + it) }
                is Load.Failed -> null.also { say(changeFailureSentence(made, CommonMsg.EDITOR_ADD_FAILED)) }
                Load.Loading -> null
            }
        }
    }

    /** Adds a row for [found]; [onAdded] gets its key (to put the focus there). Ignored while another add or lookup runs. */
    fun add(found: Found, onAdded: (Long) -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            ingredientOf(found)?.let { ingredient -> onAdded(adding(ingredient)) }
            busy = false
        }
    }

    /** Takes a product made in the product's form into the catalogue and the draft as a row; its key. */
    fun adopt(made: Ingredient): Long {
        catalogue = Load.Ready(ingredients.orEmpty() + made)
        return adding(made)
    }

    private fun adding(ingredient: Ingredient): Long {
        val key = draft.nextKey
        draft = draft.adding(ingredient)
        return key
    }

    /** Makes rows of the pasted [text], each with the ingredient the server read in its line, or none when it could not. */
    fun paste(text: String) {
        val lines = PlainLines.read(text)
        if (lines.isEmpty() || busy) return
        busy = true
        scope.launch {
            // Without an answer every row is one to choose the ingredient of, which each says.
            val meanings = when (val read = load { server.readLines(lines) }) {
                is Load.Ready -> read.value.map { it.ingredientId }
                is Load.Failed -> emptyList<Long?>().also { say(failureSentence(read, RecipesMsg.EDITOR_LOOKUP_FAILED)) }
                Load.Loading -> emptyList()
            }
            draft = draft.pasting(lines, meanings)
            busy = false
        }
    }

    /** Saves the draft as it is now: a new recipe is made once, a saved one changed. Calls [onSaved] when it went through. */
    fun save() {
        if (!draft.canSave || saving) return
        saving = true
        val sent = draft
        scope.launch {
            val id = savedId
            val input = sent.input()
            when (val result = load { if (id == null) server.createRecipe(input) else server.updateRecipe(id, input) }) {
                is Load.Ready -> {
                    val saved = result.value.summary
                    savedId = saved.id
                    // How long it keeps has a route of its own, which released apps saving the recipe leave alone.
                    val keptBefore = RecipeKeeps(saved.keepsDays, saved.keepsVacuumDays)
                    if (sent.meal && sent.keeps != keptBefore && load { server.setRecipeKeeps(saved.id, sent.keeps) } is Load.Failed) {
                        // The recipe is saved; only how long it keeps is not, which the screen still shows.
                        baseline = sent.copy(keeps = keptBefore)
                        saving = false
                        say(strings()(RecipesMsg.KEEPS_FAILED))
                        return@launch
                    }
                    onSaved(saved.id)
                }
                is Load.Failed -> {
                    saving = false
                    say(changeFailureSentence(result, CommonMsg.SAVE_FAILED))
                }
                Load.Loading -> Unit
            }
        }
    }
}
