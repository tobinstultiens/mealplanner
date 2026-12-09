package dev.tobins.mealplanner.server.recipes

import dev.tobins.mealplanner.api.PickInput
import dev.tobins.mealplanner.api.RecipeOffer
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.WeekPicks
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The week's picks (issue 471): my recipes picked for a week with a number of servings and no day, their servings changed
 * and unpicked, each with a serving's numbers, cost and what the week's offers at the account's stores save on it.
 */
class PicksTest {
    @Test
    fun aRecipeIsPickedForAWeekItsServingsChangedAndUnpicked() = testApplication {
        pickServer()
        val http = pickClient("alice")
        http.pickKitchen()
        // 200 g of beef and 100 g of lentils a serving: 420 kcal, 49 g protein, 17 g carbs, 8 g fat and 9 g fibre.
        val stew = http.newRecipe("Stew", 2, "400 | g | Beef\n200 | g | Lentils")
        val salad = http.newRecipe("Salad", 1, "200 | g | Chicken\n100 | g | Lettuce")

        val first = http.pick(stew.id, 2)
        val pick = first.picks.single()
        assertEquals(listOf(2, 0, 2), listOf(pick.servings, pick.servingsEaten, pick.servingsLeft))
        val serving = pick.recipe
        assertEquals("Stew" to true, serving.title to serving.nutritionComplete)
        assertEquals(listOf(420.0, 49.0, 17.0, 8.0, 9.0), listOf(serving.kcal, serving.proteinG, serving.carbsG, serving.fatG, serving.fibreG).map(::rounded))

        // A second pick comes after the first; picking the first again changes its servings, and it keeps its place.
        assertEquals(listOf("Stew", "Salad"), http.pick(salad.id, 1).picks.map { it.recipe.title })
        val changed = http.pick(stew.id, 4)
        assertEquals(listOf(pick.id to 4, changed.picks[1].id to 1), changed.picks.map { it.id to it.servings })
        assertEquals(changed, http.get("/api/picks/$PICK_WEEK").body<WeekPicks>())
        assertEquals(emptyList(), http.get("/api/picks/2026-11-23").body<WeekPicks>().picks, "another week has picks of its own")

        // Unpicked; once unpicked, there is no pick to take out.
        val unpicked = answer(http.delete("/api/picks/$PICK_WEEK/${stew.id}"), HttpStatusCode.OK).body<WeekPicks>()
        assertEquals(listOf("Salad"), unpicked.picks.map { it.recipe.title })
        answer(http.delete("/api/picks/$PICK_WEEK/${stew.id}"), HttpStatusCode.NotFound)
        assertEquals(unpicked, http.get("/api/picks/$PICK_WEEK").body<WeekPicks>())
    }

    @Test
    fun aPickCostsWhatItsServingCostsThisWeekWithTheOffersOfTheAccountsStores() = testApplication {
        pickServer()
        val http = pickClient("alice")
        http.pickKitchen()
        http.put("/api/shops") { setBody("""{"stores":["AH"]}""") }
        // 200 g of chicken and 50 g of lettuce a serving: €2.25, of which the chicken's 30% at AH takes €0.60.
        val salad = http.newRecipe("Salad", 4, "800 | g | Chicken\n200 | g | Lettuce")
        // 200 g of beef: half price at Jumbo, where the account does not shop.
        val steak = http.newRecipe("Steak", 1, "200 | g | Beef")

        val picks = http.pick(salad.id, 2).let { http.pick(steak.id, 1) }.picks.map { it.recipe }
        assertEquals(listOf(1.65 to 0.6, 2.0 to 0.0), picks.map { rounded(it.costPerServing) to rounded(it.savingPerServing) })
        assertEquals(listOf(RecipeOffer("Chicken", Store.AH, "AH Chicken 1 kg", "30% korting", 0.6)), picks[0].offers.map { it.copy(savingPerServing = rounded(it.savingPerServing)) })
        assertEquals(emptyList(), picks[1].offers)
    }

    @Test
    fun whatCannotBePickedChangesNothing() = testApplication {
        val driver = pickServer()
        val http = pickClient("alice")
        http.pickKitchen()
        val stew = http.newRecipe("Stew", 2, "400 | g | Beef")
        val noServings = http.newRecipe("Bread", 1, "500 | g | Lentils")
        driver.execute(null, "UPDATE recipe SET servings = NULL WHERE id = ${noServings.id}", 0)
        val before = http.pick(stew.id, 2)

        // A week is named by its Monday; a pick has 1 to 50 servings, of one of my recipes that has a number of servings.
        answer(http.get("/api/picks/2026-11-17"), HttpStatusCode.BadRequest)
        answer(http.get("/api/picks/next-week"), HttpStatusCode.BadRequest)
        answer(http.put("/api/picks/2026-11-17/${stew.id}") { setBody(PickInput(1)) }, HttpStatusCode.BadRequest)
        answer(http.put("/api/picks/$PICK_WEEK/${stew.id}") { setBody(PickInput(0)) }, HttpStatusCode.BadRequest)
        answer(http.put("/api/picks/$PICK_WEEK/${stew.id}") { setBody(PickInput(PickInput.MAX_SERVINGS + 1)) }, HttpStatusCode.BadRequest)
        answer(http.put("/api/picks/$PICK_WEEK/999999") { setBody(PickInput(1)) }, HttpStatusCode.NotFound)
        answer(http.put("/api/picks/$PICK_WEEK/stew") { setBody(PickInput(1)) }, HttpStatusCode.BadRequest)
        answer(http.put("/api/picks/$PICK_WEEK/${noServings.id}") { setBody(PickInput(1)) }, HttpStatusCode.Conflict)
        assertEquals(before, http.get("/api/picks/$PICK_WEEK").body<WeekPicks>())
    }

    @Test
    fun aPickGoesWithItsRecipe() = testApplication {
        pickServer()
        val http = pickClient("alice")
        http.pickKitchen()
        val stew = http.newRecipe("Stew", 2, "400 | g | Beef")
        http.pick(stew.id, 2)
        http.pick(stew.id, 1, week = "2026-11-23")

        answer(http.delete("/api/recipes/${stew.id}"), HttpStatusCode.NoContent)

        assertEquals(emptyList(), http.get("/api/picks/$PICK_WEEK").body<WeekPicks>().picks)
        assertEquals(emptyList(), http.get("/api/picks/2026-11-23").body<WeekPicks>().picks)
    }
}
