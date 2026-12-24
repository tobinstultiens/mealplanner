package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.MappedLine
import dev.tobins.mealplanner.api.MappingRequest
import dev.tobins.mealplanner.api.ProductLookup
import dev.tobins.mealplanner.api.ProfileState
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.api.RecipeLineInput
import dev.tobins.mealplanner.api.ScannedFood
import dev.tobins.mealplanner.api.UsedFood
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.createIngredient
import dev.tobins.mealplanner.app.ingredients.productByBarcode
import dev.tobins.mealplanner.app.ingredients.scannedFood
import dev.tobins.mealplanner.app.ingredients
import dev.tobins.mealplanner.app.linkText
import dev.tobins.mealplanner.app.profile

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

    /** Links a word of a line to an ingredient, so later lines with it mean that one; the ingredient (made for a NEVO food when asked). */
    suspend fun linkText(request: MappingRequest): Ingredient

    /** The account's profile, for its daily calorie target, which the numbers card sets one serving against (issue 638). */
    suspend fun profile(): ProfileState

    /** The foods the account used lately, in its recipes first and then in its diary, which the search lists first (issue 639). */
    suspend fun usedLately(): List<UsedFood>

    /**
     * The account's own food of a scanned [barcode] (digits only, issue 640), as the diary's scanner asks it: one saved with
     * it, or one whose label came from the product of it; its food is null when the account has none.
     */
    suspend fun scannedFood(barcode: String): ScannedFood

    /** The product of [barcode] at AH or else at Open Food Facts, which the account has no food of (issue 640). */
    suspend fun productByBarcode(barcode: String): ProductLookup

    suspend fun createRecipe(input: RecipeInput): RecipeDetail

    suspend fun updateRecipe(id: Long, input: RecipeInput): RecipeDetail

    /** Makes [jpeg] the photo of the saved recipe [id], the call of the recipe's page (issue 538), once the editor saved it (issue 645). */
    suspend fun setPhoto(id: Long, jpeg: ByteArray): RecipeDetail

    /** Takes the picture off the saved recipe [id], as the recipe's page does. */
    suspend fun removePhoto(id: Long): RecipeDetail
}

/** The editor's server: these calls on this client. */
internal fun ApiClient.recipeEditorServer(): RecipeEditorServer {
    val api = this
    return object : RecipeEditorServer {
        override suspend fun ingredients() = api.ingredients()
        override suspend fun recipe(id: Long) = api.recipe(id)
        override suspend fun createIngredient(input: IngredientInput) = api.createIngredient(input)
        override suspend fun readLines(lines: List<RecipeLineInput>) = api.readLines(lines)
        override suspend fun linkText(request: MappingRequest) = api.linkText(request)
        override suspend fun profile() = api.profile()
        override suspend fun usedLately() = api.usedLately()
        override suspend fun scannedFood(barcode: String) = api.scannedFood(barcode)
        override suspend fun productByBarcode(barcode: String) = api.productByBarcode(barcode)
        override suspend fun createRecipe(input: RecipeInput) = api.createRecipe(input)
        override suspend fun updateRecipe(id: Long, input: RecipeInput) = api.updateRecipe(id, input)
        override suspend fun setPhoto(id: Long, jpeg: ByteArray) = api.setRecipePhoto(id, jpeg)
        override suspend fun removePhoto(id: Long) = api.removeRecipePhoto(id)
    }
}
