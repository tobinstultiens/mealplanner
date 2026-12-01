package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.MappedLine
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.api.RecipeKeeps
import dev.tobins.mealplanner.api.RecipeLineInput
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.createIngredient
import dev.tobins.mealplanner.app.ingredients

/**
 * What the recipe editor asks of the server, so that [RecipeEditorState] is tested with a server that answers what a test
 * says. Like the [ApiClient] calls they stand for, they throw when the call fails; the state turns that into what the
 * screen shows. The ingredient search has its own, [FoodSearchServer], because other screens search too.
 */
internal interface RecipeEditorServer {
    /** The account's ingredients, which the rows and the search use. */
    suspend fun ingredients(): List<Ingredient>

    /** The recipe to edit. */
    suspend fun recipe(id: Long): RecipeDetail

    /** Makes the account an ingredient of a NEVO food (or of whatever [input] says). */
    suspend fun createIngredient(input: IngredientInput): Ingredient

    /** What each of the pasted [lines] means, in order. */
    suspend fun readLines(lines: List<RecipeLineInput>): List<MappedLine>

    suspend fun createRecipe(input: RecipeInput): RecipeDetail

    suspend fun updateRecipe(id: Long, input: RecipeInput): RecipeDetail

    /** How long the recipe keeps, which has a route of its own. */
    suspend fun setRecipeKeeps(id: Long, keeps: RecipeKeeps): RecipeDetail
}

/** The editor's server: these calls on this client. */
internal fun ApiClient.recipeEditorServer(): RecipeEditorServer {
    val api = this
    return object : RecipeEditorServer {
        override suspend fun ingredients() = api.ingredients()
        override suspend fun recipe(id: Long) = api.recipe(id)
        override suspend fun createIngredient(input: IngredientInput) = api.createIngredient(input)
        override suspend fun readLines(lines: List<RecipeLineInput>) = api.readLines(lines)
        override suspend fun createRecipe(input: RecipeInput) = api.createRecipe(input)
        override suspend fun updateRecipe(id: Long, input: RecipeInput) = api.updateRecipe(id, input)
        override suspend fun setRecipeKeeps(id: Long, keeps: RecipeKeeps) = api.setRecipeKeeps(id, keeps)
    }
}
