package dev.tobins.mealplanner.app.ingredients

import dev.tobins.mealplanner.api.Food
import dev.tobins.mealplanner.api.FoodDataset
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientSection
import dev.tobins.mealplanner.api.MappingRequest
import dev.tobins.mealplanner.api.UnmappedText
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.ingredients
import dev.tobins.mealplanner.app.recipes.FoodSearchServer
import dev.tobins.mealplanner.app.searchFoods

/**
 * What the screen that links ingredients asks of the server, so that [MappingState] is tested with a server that answers
 * what a test says. Like the [ApiClient] calls they stand for, they throw when the call fails. It is also the food search
 * of the link dialog ([FoodSearchServer]).
 */
internal interface MappingServer : FoodSearchServer {
    /** The recipe ingredient texts that are not linked to an ingredient yet. */
    suspend fun unmapped(): List<UnmappedText>

    suspend fun ingredientSections(): List<IngredientSection>

    /** The account's ingredients, of which the products are listed. */
    suspend fun ingredients(): List<Ingredient>

    /** The nutrition data's reference, which the screen credits. */
    suspend fun foodDataset(): FoodDataset

    /** Links a text to a food or an ingredient; answers the ingredient. */
    suspend fun map(request: MappingRequest): Ingredient

    suspend fun setSection(ingredientId: Long, section: String?): IngredientSection

    suspend fun setKeeps(ingredientId: Long, keeps: Boolean?): IngredientSection
}

/** The linking screen's server: these calls on this client. */
internal fun ApiClient.mappingServer(): MappingServer {
    val api = this
    return object : MappingServer {
        override suspend fun unmapped() = api.unmapped()
        override suspend fun ingredientSections() = api.ingredientSections()
        override suspend fun ingredients() = api.ingredients()
        override suspend fun foodDataset() = api.foodDataset()
        override suspend fun map(request: MappingRequest) = api.map(request)
        override suspend fun setSection(ingredientId: Long, section: String?) = api.setSection(ingredientId, section)
        override suspend fun setKeeps(ingredientId: Long, keeps: Boolean?) = api.setKeeps(ingredientId, keeps)
        override suspend fun searchFoods(query: String): List<Food> = api.searchFoods(query)
    }
}
