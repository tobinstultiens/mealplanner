package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.Combo
import dev.tobins.mealplanner.api.ComboInput
import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.LogComboInput
import dev.tobins.mealplanner.api.LogFoodsInput
import dev.tobins.mealplanner.api.LogRecipeInput
import dev.tobins.mealplanner.api.RecentFood
import dev.tobins.mealplanner.api.RecipeServing
import dev.tobins.mealplanner.api.UsualAround
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.createIngredient
import dev.tobins.mealplanner.app.ingredients
import dev.tobins.mealplanner.app.recipes.FoodSearchServer
import dev.tobins.mealplanner.app.recipes.foodSearchServer

/**
 * What the log-food screen asks of the server, so that [LogFoodState] is tested with a server that answers what a test
 * says. Like the [ApiClient] calls they stand for, they throw when the call fails. It also searches the NEVO foods, as the
 * ingredient search does.
 */
internal interface LogFoodServer : FoodSearchServer {
    /** The account's ingredients, foods and products, which the rows count their numbers from. */
    suspend fun ingredients(): List<Ingredient>

    /** Every food the account logged, newest first, in the amount of last time: where its sheet starts; the first are Recent. */
    suspend fun loggedFoods(): List<RecentFood>

    suspend fun combos(): List<Combo>

    /** What is usually eaten around the hour of [time] (`HH:mm`) on [date]: the diary's rule, asked for the hour logged at. */
    suspend fun usual(date: String, time: String): UsualAround

    /** My recipes with a serving's numbers. */
    suspend fun recipes(): List<RecipeServing>

    /** Makes the account an ingredient of a NEVO food (or of whatever [input] says). */
    suspend fun createIngredient(input: IngredientInput): Ingredient

    suspend fun createCombo(input: ComboInput): Combo

    suspend fun logFoods(input: LogFoodsInput): DiaryDay

    suspend fun logCombo(input: LogComboInput): DiaryDay

    suspend fun logRecipe(input: LogRecipeInput): DiaryDay
}

/** The log-food screen's server: the calls of `LogFoodCalls.kt` and the shared ones on this client. */
internal fun ApiClient.logFoodServer(): LogFoodServer {
    val api = this
    val search = api.foodSearchServer()
    return object : LogFoodServer, FoodSearchServer by search {
        override suspend fun ingredients() = api.ingredients()
        override suspend fun loggedFoods() = api.loggedFoods()
        override suspend fun combos() = api.combos()
        override suspend fun usual(date: String, time: String) = api.usualAround(date, time)
        override suspend fun recipes() = api.rankedRecipes().recipes
        override suspend fun createIngredient(input: IngredientInput) = api.createIngredient(input)
        override suspend fun createCombo(input: ComboInput) = api.createCombo(input)
        override suspend fun logFoods(input: LogFoodsInput) = api.logFoods(input)
        override suspend fun logCombo(input: LogComboInput) = api.logCombo(input)
        override suspend fun logRecipe(input: LogRecipeInput) = api.logRecipe(input)
    }
}
