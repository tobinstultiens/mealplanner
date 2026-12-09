package dev.tobins.mealplanner.server.recipes

import dev.tobins.mealplanner.api.RankedRecipes
import dev.tobins.mealplanner.api.RecipeKind
import dev.tobins.mealplanner.api.RecipeOffer
import dev.tobins.mealplanner.api.RecipeOrder
import dev.tobins.mealplanner.api.RecipeServing
import dev.tobins.mealplanner.api.RecipeSettings
import dev.tobins.mealplanner.api.Store
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * My recipes ranked for a week (issue 471): by what the week's offers at the account's stores save on a serving, by protein
 * or by fibre, with the offers each uses; for some of the account's stores only.
 *
 * A serving of each: the chicken salad 200 g of chicken (30% off at AH, €0.60 saved) and 50 g of lettuce, 46.5 g protein and
 * 1 g fibre; the steak 200 g of beef (half price at Jumbo, €1 saved), 40 g protein and 2 g fibre; the lentil soup 400 g of
 * lentils, on offer nowhere, 36 g protein and 28 g fibre.
 */
class RankedRecipesTest {
    private suspend fun HttpClient.ranked(query: String = ""): RankedRecipes =
        answer(get("/api/recipes/ranked$query"), HttpStatusCode.OK).body()

    private fun titles(ranked: RankedRecipes) = ranked.recipes.map { it.title }

    private fun RecipeServing.offersRounded() = offers.map { it.copy(savingPerServing = rounded(it.savingPerServing)) }

    private suspend fun HttpClient.kitchen() {
        pickKitchen()
        put("/api/shops") { setBody("""{"stores":["AH","JUMBO"]}""") }
        newRecipe("Chicken salad", 4, "800 | g | Chicken\n200 | g | Lettuce")
        newRecipe("Steak", 1, "200 | g | Beef")
        newRecipe("Lentil soup", 1, "400 | g | Lentils")
    }

    @Test
    fun aRecipeWithAnOfferRanksAboveOneWithoutByWhatItSaves() = testApplication {
        pickServer()
        val http = pickClient("alice")
        http.kitchen()

        val ranked = http.ranked()
        assertEquals(PICK_WEEK to RecipeOrder.SAVING, ranked.weekStart to ranked.order, "this week, by saving, unless asked")
        assertEquals(listOf("Steak", "Chicken salad", "Lentil soup"), titles(ranked))
        assertEquals(listOf(1.0, 0.6, 0.0), ranked.recipes.map { rounded(it.savingPerServing) })
        assertEquals(listOf(1.0, 1.65, 1.6), ranked.recipes.map { rounded(it.costPerServing) })
        val (steak, salad, soup) = ranked.recipes
        assertEquals(listOf(RecipeOffer("Beef", Store.JUMBO, "Jumbo Beef 1 kg", "50% korting", 1.0)), steak.offersRounded())
        assertEquals(listOf(RecipeOffer("Chicken", Store.AH, "AH Chicken 1 kg", "30% korting", 0.6)), salad.offersRounded())
        assertEquals(emptyList(), soup.offers)
        assertEquals(listOf(300.0, 40.0, 0.0, 8.0, 2.0), listOf(steak.kcal, steak.proteinG, steak.carbsG, steak.fatG, steak.fibreG).map(::rounded))
        assertEquals(ranked, http.ranked("?week=$PICK_WEEK&order=saving"))
    }

    @Test
    fun theRecipesAreOrderedByProteinOrByFibre() = testApplication {
        pickServer()
        val http = pickClient("alice")
        http.kitchen()

        val byProtein = http.ranked("?order=PROTEIN")
        assertEquals(listOf("Chicken salad", "Steak", "Lentil soup"), titles(byProtein))
        assertEquals(listOf(46.5, 40.0, 36.0), byProtein.recipes.map { rounded(it.proteinG) })
        val byFibre = http.ranked("?order=fibre")
        assertEquals(RecipeOrder.FIBRE, byFibre.order)
        assertEquals(listOf("Lentil soup", "Steak", "Chicken salad"), titles(byFibre))
        assertEquals(listOf(28.0, 2.0, 1.0), byFibre.recipes.map { rounded(it.fibreG) })
    }

    @Test
    fun aStoreLeftOutSavesNothing() = testApplication {
        pickServer()
        val http = pickClient("alice")
        http.kitchen()

        val atAh = http.ranked("?stores=AH")
        assertEquals(listOf("Chicken salad", "Lentil soup", "Steak"), titles(atAh), "the steak saves nothing, and goes by its title")
        assertEquals(listOf(0.6, 0.0, 0.0), atAh.recipes.map { rounded(it.savingPerServing) })
        assertEquals(emptyList(), atAh.recipes.single { it.title == "Steak" }.offers)
        assertEquals(listOf("Steak", "Chicken salad", "Lentil soup"), titles(http.ranked("?stores=jumbo")))

        // A store the account does not shop at counts for nothing; the account's stores are those it chose.
        assertEquals(atAh, http.ranked("?stores=AH,LIDL"))
        answer(http.get("/api/recipes/ranked?stores=LIDL"), HttpStatusCode.BadRequest)
        http.put("/api/shops") { setBody("""{"stores":["AH"]}""") }
        assertEquals(atAh, http.ranked())
    }

    @Test
    fun onlyMyMealsWithANumberOfServingsAreRanked() = testApplication {
        val driver = pickServer()
        val http = pickClient("alice")
        http.kitchen()
        val sauce = http.newRecipe("Sauce", 4, "100 | g | Lentils")
        answer(http.put("/api/recipes/${sauce.id}/settings") { setBody(RecipeSettings(RecipeKind.COMPONENT, emptyList())) }, HttpStatusCode.OK)
        val bread = http.newRecipe("Bread", 1, "500 | g | Lentils")
        driver.execute(null, "UPDATE recipe SET servings = NULL WHERE id = ${bread.id}", 0)

        assertEquals(listOf("Steak", "Chicken salad", "Lentil soup"), titles(http.ranked()))
    }

    @Test
    fun aRankingThatCannotBeIsABadRequest() = testApplication {
        pickServer()
        val http = pickClient("alice")
        http.kitchen()

        for (query in listOf("?week=2026-11-17", "?week=soon", "?order=price", "?stores=ALDI", "?stores=,")) {
            answer(http.get("/api/recipes/ranked$query"), HttpStatusCode.BadRequest)
        }
    }
}
