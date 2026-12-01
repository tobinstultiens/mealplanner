package dev.tobins.mealplanner.app.recipes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.failureOf
import dev.tobins.mealplanner.app.ui.load

/**
 * What the recipe picker loads and shows while that runs or fails: my recipes, loaded afresh each time the picker opens
 * (nothing is kept), and the sentence a failed pick leaves in the dialog. What is typed stays with the composable.
 */
internal class RecipePickerState(private val server: RecipePickerServer) {
    /** What the dialog shows of my recipes: the spinner, the recipes, or why there are none. */
    var recipes: Load<List<RecipeSummary>> by mutableStateOf(Load.Loading)
        private set

    /** Why the last pick failed, which the dialog says under the list; null after a pick that went through. */
    var error: String? by mutableStateOf(null)
        private set

    /** Loads my recipes, showing the spinner meanwhile; the retry of an error runs it again. */
    suspend fun fetch() {
        recipes = Load.Loading
        recipes = load { server.recipes() }
    }

    /** Puts [recipe] where the picker was opened for, through [onPick], which throws on failure; the failure is said in [error]. */
    suspend fun pick(recipe: RecipeSummary, onPick: suspend (RecipeSummary) -> Unit) {
        error = failureOf { onPick(recipe) }
    }
}
