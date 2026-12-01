package dev.tobins.mealplanner.app.plan

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.load

/**
 * What the ingredient picker loads and shows while that runs or fails: the account's ingredients, which the dialog
 * searches itself ([ingredientsMatching]) as the person types. What is typed stays with the composable.
 */
internal class IngredientPickerState(private val server: IngredientPickerServer) {
    /** The catalogue: the spinner, the ingredients, or why there are none. */
    var catalogue: Load<List<Ingredient>> by mutableStateOf(Load.Loading)
        private set

    /** Loads the catalogue; a failure is shown in place of the list. */
    suspend fun loadCatalogue() {
        catalogue = load { server.ingredients() }
    }
}
