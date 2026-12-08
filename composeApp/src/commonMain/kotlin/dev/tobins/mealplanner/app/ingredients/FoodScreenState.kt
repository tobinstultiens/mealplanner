package dev.tobins.mealplanner.app.ingredients

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.app.Msg
import dev.tobins.mealplanner.app.recipes.Found
import dev.tobins.mealplanner.app.recipes.nameFor
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.changeFailureSentence
import dev.tobins.mealplanner.app.ui.load
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * What the food screen loads, sends and shows while that runs or fails (a plain class in the screen's own [scope], as
 * [dev.tobins.mealplanner.app.plan.PlanState] is): the account's ingredients ([catalogue]), the making of an ingredient
 * of a NEVO food that was picked, and the sending of the food with the caller's `save` and `remove` ([send]). Only one of
 * those runs at a time ([busy]); a failure is said with [say] (a snackbar) and the screen stays as it was. The food being
 * picked, what is typed and the product's form stay with the composable.
 */
internal class FoodScreenState(
    private val server: FoodScreenServer,
    private val scope: CoroutineScope,
    /** Shows a sentence to the person (a snackbar) and returns when it is gone. */
    private val say: suspend (String) -> Unit,
) {
    /** The account's ingredients: the spinner, the list, or why there is none. */
    var catalogue: Load<List<Ingredient>> by mutableStateOf(Load.Loading)
        private set

    /** True while an ingredient is made or the food is sent; once the food went through it stays, as the screen is left. */
    var busy: Boolean by mutableStateOf(false)
        private set

    /** How often the person asked to load again; a key of the screen's load. */
    var reloads: Int by mutableIntStateOf(0)
        private set

    /** The account's ingredients once loaded. */
    val ingredients: List<Ingredient>? get() = (catalogue as? Load.Ready)?.value

    /** Loads again: the retry of an error. */
    fun reload() {
        reloads++
    }

    /** Loads the account's ingredients. */
    suspend fun load() {
        catalogue = load { server.ingredients() }
    }

    /** Takes a product made in the product's form into the catalogue. */
    fun adopt(made: Ingredient) {
        catalogue = Load.Ready(ingredients.orEmpty() + made)
    }

    /**
     * Picks what the search [found]: [onPicked] gets one of the account's, or a NEVO food made an ingredient of it now (a
     * failure is said and nothing is picked). Ignored while another turn runs.
     */
    fun pick(found: Found, onPicked: (Ingredient) -> Unit) {
        if (busy) return
        when (found) {
            is Found.Mine -> onPicked(found.ingredient)
            is Found.NewFood -> {
                busy = true
                scope.launch {
                    val all = ingredients.orEmpty()
                    when (val made = load { server.createIngredient(IngredientInput(nameFor(found.food, all), nevoCode = found.food.nevoCode)) }) {
                        is Load.Ready -> {
                            catalogue = Load.Ready(all + made.value)
                            onPicked(made.value)
                        }
                        is Load.Failed -> say(changeFailureSentence(made, CommonMsg.EDITOR_ADD_FAILED))
                        Load.Loading -> Unit
                    }
                    busy = false
                }
            }
        }
    }

    /** Sends [action], and hands on what it answers to [onDone]; a failure says why, in [failed]'s words, and the screen stays. */
    fun <T> send(failed: Msg, action: suspend () -> T, onDone: (T) -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            when (val result = load(action)) {
                is Load.Ready -> onDone(result.value)
                is Load.Failed -> {
                    busy = false
                    say(changeFailureSentence(result, failed))
                }
                Load.Loading -> busy = false
            }
        }
    }
}
