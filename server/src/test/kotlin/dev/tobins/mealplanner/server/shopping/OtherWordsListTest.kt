package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.MappingRequest
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.server.recipes.answer
import dev.tobins.mealplanner.server.recipes.newRecipe
import dev.tobins.mealplanner.server.recipes.pick
import dev.tobins.mealplanner.server.recipes.pickClient
import dev.tobins.mealplanner.server.recipes.pickKitchen
import dev.tobins.mealplanner.server.recipes.pickServer
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals

/** Lines in other words ("juice of 1 lime") on the shopping list of the picks (issue 785), and nowhere else. */
class OtherWordsListTest {
    private suspend fun HttpClient.food(name: String): Ingredient =
        post("/api/ingredients") { setBody(IngredientInput(name, 9204, gramsPerPiece = 60.0)) }.body()

    private suspend fun HttpClient.detail(recipeId: Long): RecipeDetail =
        answer(get("/api/recipes/$recipeId"), HttpStatusCode.OK).body()

    private suspend fun HttpClient.rows() = list().groups.flatMap { it.rows }

    @Test
    fun theJuiceOfALimeAndALimeAreOneRowOfTwo() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val lime = http.food("Lime")
        val salsa = http.newRecipe("Salsa", 1, " | | juice of 1 lime")
        val curry = http.newRecipe("Curry", 1, "1 | lime | ")
        http.pick(salsa.id, 1)
        http.pick(curry.id, 1)

        val row = http.rows().single()

        assertEquals("i${lime.id}" to "Lime", row.key to row.name)
        assertEquals(2.0 to 120.0, row.pieces to row.grams)
        // "Lime, 2": a bare count, as the limes of the line that says so.
        assertEquals(true to null, row.allPieces to row.measure)
        assertEquals(listOf("Salsa", "Curry"), row.recipes)
    }

    @Test
    fun theJuiceAndTheZestInOneRecipeAreOneLime() = testApplication {
        pickServer()
        val http = pickClient("alice")
        http.food("Lime")
        val salsa = http.newRecipe("Salsa", 2, " | | juice of 1 lime\n | | zest of 1 lime")
        // Twice the recipe: two limes, not four.
        http.pick(salsa.id, 4)

        val row = http.rows().single()

        assertEquals("Lime" to 2.0, row.name to row.pieces)
    }

    @Test
    fun theRecipesNutritionAndCostAreAsWithoutTheLine() = testApplication {
        pickServer()
        val http = pickClient("alice")
        http.pickKitchen()
        http.food("Egg")
        val plain = http.newRecipe("Plain", 1, "400 | g | Beef")
        val white = http.newRecipe("White", 1, "400 | g | Beef\n | | egg white of 1 egg")
        val before = http.detail(white.id)

        http.pick(white.id, 1)

        assertEquals(listOf("Egg", "Beef"), http.rows().map { it.name }.sortedDescending())
        val after = http.detail(white.id)
        assertEquals(before, after)
        assertEquals(http.detail(plain.id).summary.nutrition?.perServing, after.summary.nutrition?.perServing)
        assertEquals(http.detail(plain.id).summary.cost?.perServing, after.summary.cost?.perServing)
        assertEquals(listOf(null), after.ingredients.filter { it.line.item.startsWith("egg white") }.map { it.ingredientId })
    }

    @Test
    fun aLinkForTheTextGoesFirstAndAnUnknownFoodStaysARow() = testApplication {
        pickServer()
        val http = pickClient("alice")
        http.food("Lime")
        val bottled = http.food("Bottled juice")
        answer(http.put("/api/mappings") { setBody(MappingRequest("juice of 1 lime", bottled.id)) }, HttpStatusCode.OK)
        val salsa = http.newRecipe("Salsa", 1, " | | juice of 1 lime\n | | zest of 1 kumquat")
        http.pick(salsa.id, 1)

        assertEquals(listOf("Bottled juice", "Zest of 1 kumquat"), http.rows().map { it.name }.sorted())
    }
}
