package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.ShoppingCheck
import dev.tobins.mealplanner.api.ShoppingExtraInput
import dev.tobins.mealplanner.api.ShoppingMeasure
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.api.ShopsSetting
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.server.recipes.PICK_WEEK
import dev.tobins.mealplanner.server.recipes.answer
import dev.tobins.mealplanner.server.recipes.newRecipe
import dev.tobins.mealplanner.server.recipes.pick
import dev.tobins.mealplanner.server.recipes.pickClient
import dev.tobins.mealplanner.server.recipes.pickKitchen
import dev.tobins.mealplanner.server.recipes.pickServer
import dev.tobins.mealplanner.server.recipes.rounded
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The shopping list of the week's picks (issue 474): what the picks need for their servings, the same ingredient of
 * several picks added up, under the store of the offer each row goes by or "Any store", with what the week's offers save.
 * On [pickServer]'s week, where beef is half price at Jumbo and chicken 30% off at AH; beef and chicken cost €10 a kg.
 */
class WeekShoppingViewTest {
    @Test
    fun twoPicksThatShareAnIngredientGiveOneRowWithTheSum() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val kitchen = http.pickKitchen()
        val stew = http.newRecipe("Stew", 2, "400 | g | Beef\n200 | g | Lentils")
        val chili = http.newRecipe("Chili", 2, "300 | g | Beef\n100 | g | Lettuce")
        http.pick(stew.id, 2)
        // Twice the recipe: 600 g of beef and 200 g of lettuce.
        http.pick(chili.id, 4)

        val rows = http.list().groups.flatMap { it.rows }
        val beef = rows.single { it.key == "i${kitchen.beef.id}" }
        assertEquals(1000.0 to listOf("Stew", "Chili"), beef.grams to beef.recipes)
        assertEquals(listOf("Beef" to 1000.0, "Lentils" to 200.0, "Lettuce" to 200.0), rows.map { it.name to it.grams }.sortedBy { it.first })
        assertTrue(rows.none { it.checked || it.noLongerNeeded })
    }

    @Test
    fun theListSaysWhatAllAmountsOfARowHaveInCommon() = testApplication {
        pickServer()
        val http = pickClient("alice")
        http.pickKitchen()
        val stew = http.newRecipe("Stew", 2, "2 | clove | Garlic\n100 | ml | Stock\n200 | g | Beef")
        val soup = http.newRecipe("Soup", 1, "1 | teentje | Garlic\n50 | ml | Stock")
        http.pick(stew.id, 2)
        http.pick(soup.id, 1)

        val rows = http.list().groups.flatMap { it.rows }.associateBy { it.name }

        assertEquals(ShoppingMeasure(3.0, "clove"), rows.getValue("Garlic").measure)
        assertEquals(ShoppingMeasure(150.0, "ml"), rows.getValue("Stock").measure)
        assertEquals(null, rows.getValue("Beef").measure)
    }

    @Test
    fun aRowWithAnOfferIsUnderItsStoreWithTheDealAndTheListSavesTheSum() = testApplication {
        pickServer()
        val http = pickClient("alice")
        http.everyOfferCounts()
        http.pickKitchen()
        val stew = http.newRecipe("Stew", 2, "400 | g | Beef\n200 | g | Lentils")
        val salad = http.newRecipe("Salad", 1, "200 | g | Chicken\n100 | g | Lettuce")
        http.pick(stew.id, 2)
        http.pick(salad.id, 1)

        val list = http.list()
        // AH's chicken saves 30% of €2; Jumbo's beef half of €4; lettuce and lentils have no offer, in walking order.
        assertEquals(
            listOf(Store.AH to listOf("Chicken"), Store.JUMBO to listOf("Beef"), null to listOf("Lettuce", "Lentils")),
            list.groups.map { group -> group.store to group.rows.map { it.name } },
        )
        val (ah, jumbo, any) = list.groups
        assertEquals("30% korting" to Store.AH, ah.rows.single().offer?.let { it.deal to it.store })
        assertEquals("50% korting" to Store.JUMBO, jumbo.rows.single().offer?.let { it.deal to it.store })
        assertEquals(listOf(0.6, 2.0), listOf(ah, jumbo).map { rounded(it.rows.single().saving) })
        assertEquals(listOf(0.6, 2.0, 0.0), list.groups.map { rounded(it.saving) })
        assertTrue(any.rows.all { it.offer == null && it.saving == null })
        assertEquals(2.6, rounded(list.saving))

        // Only the offers of the stores the account shops at count: without Jumbo the beef is to buy anywhere.
        http.put("/api/shops") { setBody("""{"stores":["AH"]}""") }
        val atAh = http.list()
        assertEquals(listOf(Store.AH, null), atAh.groups.map { it.store })
        assertEquals(listOf("Lettuce", "Beef", "Lentils"), atAh.groups[1].rows.map { it.name })
        assertEquals(0.6, rounded(atAh.saving))
    }

    @Test
    fun unpickingTakesTheUntickedRowsAwayAndKeepsTheTickedOneAsBought() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val kitchen = http.pickKitchen()
        val stew = http.newRecipe("Stew", 2, "400 | g | Beef\n200 | g | Lentils")
        val salad = http.newRecipe("Salad", 1, "200 | g | Chicken\n100 | g | Lettuce")
        http.pick(stew.id, 2)
        http.pick(salad.id, 1)
        val beef = "i${kitchen.beef.id}"
        http.tick(beef)

        answer(http.delete("/api/picks/$PICK_WEEK/${stew.id}"), HttpStatusCode.OK)

        val list = http.list()
        val rows = list.groups.flatMap { it.rows }
        assertEquals(listOf("Chicken", "Beef", "Lettuce"), rows.map { it.name }, "the lentils went with the stew")
        val bought = rows.single { it.key == beef }
        // Bought at Jumbo, where it saved €2, it stays there: ticked, with what was bought, and nothing to buy.
        assertEquals(Store.JUMBO, list.groups.single { bought in it.rows }.store)
        assertEquals(listOf(true, true), listOf(bought.checked, bought.noLongerNeeded))
        assertEquals(listOf(400.0, null, 2.0), listOf(bought.boughtGrams, bought.grams, rounded(bought.boughtSaving)))
        assertEquals(emptyList(), bought.recipes)
        assertEquals(0.6, rounded(list.saving), "what was bought saves nothing more on this week's list")

        // Un-ticked, it is gone.
        val unticked = answer(http.put("/api/shopping/$PICK_WEEK") { setBody(ShoppingCheck(beef, false)) }, HttpStatusCode.OK).body<WeekShopping>()
        assertEquals(listOf("Chicken", "Lettuce"), unticked.groups.flatMap { it.rows }.map { it.name })
    }

    @Test
    fun anOwnItemAndATickSurviveAPickBeingAdded() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val kitchen = http.pickKitchen()
        val stew = http.newRecipe("Stew", 2, "400 | g | Beef\n200 | g | Lentils")
        val salad = http.newRecipe("Salad", 1, "200 | g | Chicken\n100 | g | Lettuce")
        http.pick(stew.id, 2)
        val added = answer(http.post("/api/shopping/$PICK_WEEK/extras") { setBody(ShoppingExtraInput("Coffee")) }, HttpStatusCode.Created).body<WeekShopping>()
        val coffee = added.groups.flatMap { it.rows }.single { it.name == "Coffee" }
        val lentils = "i${kitchen.lentils.id}"
        http.tick(lentils)
        http.tick(coffee.key)

        http.pick(salad.id, 1)

        val rows = http.list().groups.flatMap { it.rows }
        assertEquals(listOf("Beef", "Chicken", "Coffee", "Lentils", "Lettuce"), rows.map { it.name }.sorted())
        assertEquals(setOf(coffee.key, lentils), rows.filter { it.checked }.mapTo(HashSet()) { it.key })
        assertEquals(200.0 to 200.0, rows.single { it.key == lentils }.let { it.grams to it.boughtGrams })
        // An own item has no amount and no recipe.
        assertEquals(ShoppingRow(coffee.key, "Coffee", coffee.category, checked = true), rows.single { it.key == coffee.key })
    }

    @Test
    fun aWeekWithoutPicksHasOnlyItsOwnItemsAndAWeekIsNamedByItsMonday() = testApplication {
        pickServer()
        val http = pickClient("alice")
        http.pickKitchen()
        assertEquals(WeekShopping(PICK_WEEK, emptyList()), http.list())
        answer(http.get("/api/shopping/2026-11-17"), HttpStatusCode.BadRequest)
        answer(http.get("/api/shopping/this-week"), HttpStatusCode.BadRequest)

        http.post("/api/shopping/$PICK_WEEK/extras") { setBody(ShoppingExtraInput("Coffee")) }
        assertEquals(listOf(null to listOf("Coffee")), http.list().groups.map { group -> group.store to group.rows.map { it.name } })
    }
}

/** Makes every store with an offer a stop, however little it saves (issue 786), for the tests of what a row with its offer says. */
internal suspend fun HttpClient.everyOfferCounts() {
    answer(put("/api/shops") { setBody(ShopsSetting(leastSaving = 0.0)) }, HttpStatusCode.OK)
}

/** The list of the picks of [week]. */
internal suspend fun HttpClient.list(week: String = PICK_WEEK): WeekShopping =
    answer(get("/api/shopping/$week"), HttpStatusCode.OK).body()

/** Ticks [key] off on the list of the picks of [week]; the list as it is then. */
internal suspend fun HttpClient.tick(key: String, week: String = PICK_WEEK): WeekShopping =
    answer(put("/api/shopping/$week") { setBody(ShoppingCheck(key, true)) }, HttpStatusCode.OK).body()
