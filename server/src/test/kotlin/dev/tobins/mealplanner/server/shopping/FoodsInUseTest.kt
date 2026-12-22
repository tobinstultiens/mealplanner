package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.MappingRequest
import dev.tobins.mealplanner.api.ShoppingExtraInput
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.server.ServerConfig
import dev.tobins.mealplanner.server.TestTokens
import dev.tobins.mealplanner.server.ingredients.products.OneNight
import dev.tobins.mealplanner.server.ingredients.products.WordStore
import dev.tobins.mealplanner.server.module
import dev.tobins.mealplanner.server.openDatabase
import dev.tobins.mealplanner.server.recipes.PICK_WEEK
import dev.tobins.mealplanner.server.recipes.answer
import dev.tobins.mealplanner.server.recipes.newRecipe
import dev.tobins.mealplanner.server.recipes.pick
import dev.tobins.mealplanner.server.recipes.pickClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The foods an account uses (issue 690), as the night's fetch ahead asks the stores for them: the ingredients of my
 * recipes by one name each, and the rows of this week's and next week's lists. Today is Monday [PICK_WEEK].
 */
class FoodsInUseTest {
    @Test
    fun myRecipesIngredientsAndTheRowsOfThisAndNextWeeksListsAreAskedForAndWhatOnlySeasonsIsNot() = testApplication {
        val store = WordStore(Store.AH)
        val night = OneNight()
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null, fetchAhead = true)
        application {
            module(
                config, openDatabase(config.databaseUrl).second, offerSources = emptyList(), priceSource = null, verifier = TestTokens,
                today = { LocalDate.parse(PICK_WEEK) }, productSources = listOf(store), night = night.night,
            )
        }
        val http = pickClient("alice")
        suspend fun ingredient(input: IngredientInput) = answer(http.post("/api/ingredients") { setBody(input) }, HttpStatusCode.Created).body<Ingredient>()
        // Chicken by its name and the alias she gave it; thyme only seasons; water and salt cost nothing; the lettuce no recipe uses.
        val chicken = ingredient(IngredientInput("Chicken fillet"))
        answer(http.put("/api/mappings") { setBody(MappingRequest("Kipfilet", chicken.id)) }, HttpStatusCode.OK)
        ingredient(IngredientInput("Thyme", negligible = true))
        ingredient(IngredientInput("Water"))
        ingredient(IngredientInput("Salt"))
        ingredient(IngredientInput("Lettuce"))
        http.newRecipe("Stew", 2, "400 | g | chicken fillet\n1 | tsp | thyme\n500 | ml | water\n1 | tsp | salt")
        // Avocado and pumpkin are linked to no ingredient: only what a list has counts, here the tacos picked next week.
        val tacos = http.newRecipe("Tacos", 2, "2 | | avocado")
        http.newRecipe("Soup", 2, "1 | | pompoen")
        http.pick(tacos.id, 2, week = "2026-11-23")
        // Her own items: one on this week's list, one only on a list three weeks on.
        answer(http.post("/api/shopping/$PICK_WEEK/extras") { setBody(ShoppingExtraInput("Tortilla chips")) }, HttpStatusCode.Created)
        answer(http.post("/api/shopping/2026-12-07/extras") { setBody(ShoppingExtraInput("Sinaasappels")) }, HttpStatusCode.Created)

        night.pass()

        assertEquals(listOf("avocado", "kipfilet", "tortilla chips"), store.asked)
    }

    /**
     * "Compare" on a row of the list (issue 683) searches the word the night asks the stores for the row's food, so that it
     * is answered from what is stored: the row says it ([dev.tobins.mealplanner.api.ShoppingRow.compareWord]). An own item
     * has none; Water, which the night does not ask for, has no row.
     */
    @Test
    fun aRowOfAFoodSaysTheWordTheNightAsksForItAndAnOwnItemNone() = testApplication {
        val store = WordStore(Store.AH)
        val night = OneNight()
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null, fetchAhead = true)
        application {
            module(
                config, openDatabase(config.databaseUrl).second, offerSources = emptyList(), priceSource = null, verifier = TestTokens,
                today = { LocalDate.parse(PICK_WEEK) }, productSources = listOf(store), night = night.night,
            )
        }
        val http = pickClient("alice")
        suspend fun ingredient(input: IngredientInput) = answer(http.post("/api/ingredients") { setBody(input) }, HttpStatusCode.Created).body<Ingredient>()
        val chicken = ingredient(IngredientInput("Chicken fillet"))
        answer(http.put("/api/mappings") { setBody(MappingRequest("Kipfilet", chicken.id)) }, HttpStatusCode.OK)
        ingredient(IngredientInput("Rice"))
        ingredient(IngredientInput("Water"))
        val stew = http.newRecipe("Stew", 2, "400 | g | chicken fillet\n200 | g | rice\n500 | ml | water")
        http.pick(stew.id, 2)
        answer(http.post("/api/shopping/$PICK_WEEK/extras") { setBody(ShoppingExtraInput("Tortilla chips")) }, HttpStatusCode.Created)

        night.pass()
        val rows = answer(http.get("/api/shopping/$PICK_WEEK"), HttpStatusCode.OK).body<WeekShopping>().groups.flatMap { it.rows }.associateBy { it.name }

        assertEquals("kipfilet", rows.getValue("Chicken fillet").compareWord)
        assertEquals("rice", rows.getValue("Rice").compareWord)
        assertNull(rows["Water"], "water has no row, and the night does not ask for it")
        assertNull(rows.getValue("Tortilla chips").compareWord, "an own item can have no product")
        val words = rows.values.mapNotNull { it.compareWord }
        assertEquals(words.sorted(), store.asked.filter { it in words }.sorted(), "each row's word is one the night asked")
        assertEquals(listOf("kipfilet", "rice"), words.sorted())
    }
}
