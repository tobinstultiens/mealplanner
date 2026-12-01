package dev.tobins.mealplanner.app.recipes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.Food
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.load
import kotlinx.coroutines.delay

/**
 * What the NEVO foods search of the ingredient search finds and whether it failed: the foods come from the server after a
 * pause in typing, while the account's own ingredients are found at once ([found]). What is typed stays with the composable.
 */
internal class FoodSearchState(private val server: FoodSearchServer) {
    /** The foods the last finished search found; empty for a query too short to search. */
    var foods: List<Food> by mutableStateOf(emptyList())
        private set

    /** Why the last search failed, which the field says under it; the foods found before stay. */
    var failed: Load.Failed? by mutableStateOf(null)
        private set

    /**
     * Searches for [query] after a pause: the screen runs it in an effect keyed by the query, so typing on cancels the one
     * waiting or running. A query under two letters asks nothing and clears what was found.
     */
    suspend fun search(query: String) {
        val text = query.trim()
        if (text.length < 2) {
            foods = emptyList()
            failed = null
            return
        }
        delay(PAUSE_MILLIS)
        when (val result = load { server.searchFoods(text) }) {
            is Load.Ready -> {
                foods = result.value
                failed = null
            }
            is Load.Failed -> failed = result
            Load.Loading -> Unit
        }
    }

    private companion object {
        /** A pause in typing, not every key. */
        const val PAUSE_MILLIS = 300L
    }
}
