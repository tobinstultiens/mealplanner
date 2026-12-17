package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.api.UsedFood
import dev.tobins.mealplanner.server.recipes.MyRecipes

/**
 * The foods the account used lately (issue 639), which the recipe editor's search lists before a word is typed: those put
 * lately into its recipes first, then those logged lately in its diary, each once, at most [USED_LATELY]. It reads the
 * account's recipes and diary alone, through their rules.
 */
class UsedLately(private val diary: Diary, private val recipes: MyRecipes) {
    fun list(): List<UsedFood> {
        val inRecipes = recipes.recentFoods(USED_LATELY)
        val logged = diary.recentFoods().map { UsedFood(it.ingredientId, it.name) }
        return (inRecipes + logged).distinctBy { it.ingredientId }.take(USED_LATELY)
    }

    companion object {
        /** As many as a phone's sheet shows under the search field, with room to scroll a little. */
        const val USED_LATELY = 10
    }
}
