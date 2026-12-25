package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.SectionChoice
import dev.tobins.mealplanner.api.ShoppingAlways
import dev.tobins.mealplanner.api.ShoppingAlwaysInput
import dev.tobins.mealplanner.api.ShoppingCheck
import dev.tobins.mealplanner.api.ShoppingExtraInput
import dev.tobins.mealplanner.api.ShoppingMeasure
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.api.ShoppingRowKey
import dev.tobins.mealplanner.api.ShoppingSeasoning
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.recipes.PICK_WEEK
import dev.tobins.mealplanner.server.recipes.answer
import dev.tobins.mealplanner.server.recipes.newRecipe
import dev.tobins.mealplanner.server.recipes.pick
import dev.tobins.mealplanner.server.recipes.pickClient
import dev.tobins.mealplanner.server.recipes.pickServer
import dev.tobins.mealplanner.shopping.ShopSection
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What is probably at home on the list of the week's picks (issue 782): a row of a little of a food that keeps says so and
 * stays in its group, what only seasons is named apart, and either can be put on the list as to buy for the week.
 */
class ProbablyAtHomeListTest {
    private val nextWeek = "2026-11-23"

    @Test
    fun aLittleOfAFoodThatKeepsIsAtHomeAtTheLimitsOfTheRule() = testApplication {
        val db = Database(pickServer())
        val http = pickClient("alice")
        // The name, its section, the pack it is priced with (null: no price known) and the grams a pick needs.
        val foods = listOf(
            Case("Sugar", ShopSection.BAKING, "200 g", 50.0, atHome = true),
            Case("Flour", ShopSection.BAKING, "200 g", 50.5, atHome = false),
            Case("Rice", ShopSection.WORLD, "5 kg", 99.5, atHome = true),
            Case("Oats", ShopSection.BREAKFAST, "5 kg", 100.0, atHome = false),
            Case("Honey", ShopSection.BREAKFAST, null, 50.0, atHome = true),
            Case("Syrup", ShopSection.BREAKFAST, null, 50.5, atHome = false),
            Case("Paprika", ShopSection.SAUCES, "35 g", 10.0, atHome = true),
            Case("Cumin", ShopSection.SAUCES, "35 g", 10.5, atHome = false),
            // A pack whose text gives no weight: €2 at €10 a kg is 200 g.
            Case("Vinegar", ShopSection.SAUCES, "per fles", 50.0, atHome = true),
            Case("Mustard", ShopSection.SAUCES, "per fles", 50.5, atHome = false),
            Case("Parsley", ShopSection.FRUIT_VEG, "1 kg", 5.0, atHome = false),
            Case("Capers", ShopSection.TINS, "1 kg", 5.0, atHome = false),
            Case("Salt", ShopSection.OTHER, null, 500.0, atHome = true),
        )
        for (food in foods) {
            http.food(food.name, food.section)
            food.pack?.let { db.priceQueries.upsertPrice(food.name, "AH", "AH ${food.name}", it, 2.0, 10.0, "2026-11-15T00:00:00Z", null, null, null) }
        }
        http.food("Water", ShopSection.DRINKS)
        http.pick(http.newRecipe("Feast", 1, foods.joinToString("\n") { "${it.grams} | g | ${it.name}" } + "\n250 | ml | water").id, 1)

        val list = http.list()
        assertEquals(foods.associate { it.name to it.atHome }, list.rows().associate { it.name to it.atHome }, "every food has its row, and water none")
        assertEquals(emptyList(), list.seasonings)
    }

    /** Issue 818: milk and mirin are measured by volume as a row and at home alike, as both pour. */
    @Test
    fun aPouredFoodKeepsItsVolumeAsARowAndAtHome() = testApplication {
        pickServer()
        val http = pickClient("alice")
        http.food("Milk", ShopSection.DAIRY, gramsPerMl = 1.03)
        val mirin = http.food("Mirin", ShopSection.DRINKS, gramsPerMl = 1.1)
        http.pick(http.newRecipe("Custard", 1, "250 | ml | milk\n200 | ml | milk\n15 | ml | mirin").id, 1)
        val measures = mapOf("Milk" to ShoppingMeasure(450.0, "ml", drink = true), "Mirin" to ShoppingMeasure(15.0, "ml", drink = true))
        assertEquals(measures, http.list().rows().associate { it.name to it.measure })

        answer(http.put("/api/shopping/$PICK_WEEK/always/${mirin.id}") { setBody(ShoppingAlwaysInput(ShoppingAlways.AT_HOME)) }, HttpStatusCode.OK)

        val row = http.row("Mirin")
        assertEquals(true to measures["Mirin"], row.atHome to row.measure)
    }

    @Test
    fun thePicksAreAddedUpBeforeTheRule() = testApplication {
        pickServer()
        val http = pickClient("alice")
        http.food("Sugar", ShopSection.BAKING)
        val cake = http.newRecipe("Cake", 2, "30 | g | sugar")
        val tea = http.newRecipe("Tea", 1, "15 | g | sugar")
        http.pick(cake.id, 2)
        assertEquals(30.0 to true, http.row("Sugar").let { it.grams to it.atHome })

        http.pick(tea.id, 1)
        assertEquals(45.0 to true, http.row("Sugar").let { it.grams to it.atHome })
        http.pick(tea.id, 2)
        assertEquals(60.0 to false, http.row("Sugar").let { it.grams to it.atHome })
    }

    @Test
    fun whatCannotBeWeighedAnOwnItemAndALineOfNoFoodStayRowsToBuy() = testApplication {
        pickServer()
        val http = pickClient("alice")
        http.food("Sugar", ShopSection.BAKING)
        http.food("Yeast", ShopSection.BAKING)
        http.food("Salt", ShopSection.SAUCES)
        // Sugar partly by the bag, yeast without an amount, saffron linked to no food; salt is at home by the bag too.
        http.pick(http.newRecipe("Bread", 1, "5 | g | sugar\n1 | bag | sugar\n | | yeast\n2 | g | saffron\n1 | bag | salt").id, 1)
        answer(http.post("/api/shopping/$PICK_WEEK/extras") { setBody(ShoppingExtraInput("Yeast")) }, HttpStatusCode.Created)

        val rows = http.list().rows()
        assertEquals(5.0 to listOf("1 bag"), rows.single { it.name == "Sugar" }.let { it.knownGrams to it.otherAmounts })
        assertEquals(listOf("Saffron", "Sugar", "Yeast", "Yeast"), rows.filterNot { it.atHome }.map { it.name }.sorted())
        assertEquals(listOf("Salt"), rows.filter { it.atHome }.map { it.name })
    }

    @Test
    fun aFoodPutOnTheListAsToBuyIsThatThatWeekOnlyUntilItIsUndone() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val sugar = http.food("Sugar", ShopSection.BAKING)
        val tea = http.newRecipe("Tea", 1, "2 | g | sugar")
        http.pick(tea.id, 1)
        http.pick(tea.id, 1, week = nextWeek)
        val before = http.list()
        assertTrue(before.rows().single().atHome)

        val added = http.toBuy(sugar.id)
        assertEquals(before.rows().map { it.copy(atHome = false, addedToBuy = true) }, added.rows())
        assertEquals(added, http.toBuy(sugar.id), "once more changes nothing")
        assertEquals(added, http.list())
        assertTrue(http.list(nextWeek).rows().single().atHome, "the next week it is at home again")

        assertEquals(before, http.undoToBuy(sugar.id))
        assertEquals(before, http.undoToBuy(sugar.id), "undone twice is as once")
    }

    @Test
    fun aTickedRowStaysARowAndIsAtHomeAgainUnticked() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val sugar = http.food("Sugar", ShopSection.BAKING)
        http.pick(http.newRecipe("Tea", 1, "2 | g | sugar").id, 1)

        assertEquals(listOf(true to false), http.tick("i${sugar.id}").rows().map { it.checked to it.atHome })
        assertEquals(listOf(false to true), http.untick("i${sugar.id}").rows().map { it.checked to it.atHome })
    }

    @Test
    fun whatOnlySeasonsIsNamedApartAndCanBePutOnTheListWithItsAmountAndRecipes() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val spice = http.food("Ras el hanout", ShopSection.SAUCES, negligible = true)
        val salt = http.food("Salt", ShopSection.SAUCES)
        http.food("Parsley", ShopSection.FRUIT_VEG)
        http.food("Water", ShopSection.DRINKS, negligible = true)
        http.pick(http.newRecipe("Curry", 1, "4 | g | ras el hanout\n | | salt, to taste\n | | parsley to garnish\n1 | l | water").id, 1)
        http.pick(http.newRecipe("Dal", 1, "3 | g | ras el hanout").id, 2)

        // Salt "to taste" is at home too; parsley to garnish is fresh, so it is not said to be.
        val both = listOf("Curry", "Dal")
        val before = http.list()
        assertEquals(listOf(ShoppingSeasoning(spice.id, "Ras el hanout", both), ShoppingSeasoning(salt.id, "Salt", listOf("Curry"))), before.seasonings)
        assertEquals(emptyList(), before.groups)

        val added = http.toBuy(spice.id)
        assertEquals(ShoppingRow("i${spice.id}", "Ras el hanout", ShopSection.SAUCES.title, grams = 10.0, recipes = both, addedToBuy = true), added.rows().single())
        assertEquals(listOf("Salt"), added.seasonings.map { it.name })
        assertEquals(before, http.undoToBuy(spice.id))

        // Bought, it stays a row the picks need, also when it is no longer to buy; un-ticked it is at home again.
        http.toBuy(spice.id)
        http.tick("i${spice.id}")
        val bought = http.undoToBuy(spice.id)
        assertEquals(listOf(true, false, 10.0), bought.rows().single().let { listOf(it.checked, it.noLongerNeeded, it.boughtGrams) })
        assertEquals(listOf("Salt"), bought.seasonings.map { it.name })
        assertEquals(before, http.untick("i${spice.id}"))
    }

    @Test
    fun aRowSaysItIsToBuyOnlyBecauseItWasAddedWhileUndoingWouldTakeItAway() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val sugar = http.food("Sugar", ShopSection.BAKING)
        val spice = http.food("Ras el hanout", ShopSection.SAUCES, negligible = true)
        val cake = http.newRecipe("Cake", 1, "40 | g | sugar\n1 | g | ras el hanout")
        http.pick(cake.id, 1)
        answer(http.post("/api/shopping/$PICK_WEEK/extras") { setBody(ShoppingExtraInput("Sugar")) }, HttpStatusCode.Created)
        fun WeekShopping.added() = rows().filter { it.addedToBuy }.map { it.key }
        val keys = listOf("i${sugar.id}", "i${spice.id}")
        assertEquals(emptyList(), http.list().added())

        http.toBuy(sugar.id)
        assertEquals(keys.toSet(), http.toBuy(spice.id).added().toSet(), "not the own item named like the food")
        // Ticked they are bought, and undoing takes neither away; un-ticked they were added still.
        keys.forEach { http.tick(it) }
        assertEquals(emptyList(), http.list().added())
        keys.forEach { http.untick(it) }
        assertEquals(keys.toSet(), http.list().added().toSet())
        // For two cakes 80 g of sugar is to buy anyway, so only the spice is there because it was added.
        http.pick(cake.id, 2)
        assertEquals(listOf("i${spice.id}"), http.list().added())
        assertEquals(listOf(false, false), http.undoToBuy(sugar.id).rows().single { it.key == "i${sugar.id}" }.let { listOf(it.atHome, it.addedToBuy) })
    }

    @Test
    fun aPinchWithoutAnAmountOfAFoodThatKeepsIsNamedApartAndAddedIsARowWithoutAnAmount() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val pepper = http.food("Black pepper", ShopSection.SAUCES)
        http.food("Parsley", ShopSection.FRUIT_VEG)
        http.pick(http.newRecipe("Soup", 1, " | | black pepper\n | | parsley, to garnish\n | | chervil to taste").id, 1)

        // Parsley is fresh and chervil is linked to no food: both are left out, as before.
        val before = http.list()
        assertEquals(listOf(ShoppingSeasoning(pepper.id, "Black pepper", listOf("Soup"))), before.seasonings)
        assertEquals(emptyList(), before.groups)

        val added = http.toBuy(pepper.id)
        assertEquals(ShoppingRow("i${pepper.id}", "Black pepper", ShopSection.SAUCES.title, recipes = listOf("Soup"), addedToBuy = true), added.rows().single().copy(compareWord = null))
        assertEquals(emptyList(), added.seasonings)
        assertEquals(before, http.undoToBuy(pepper.id))
    }

    @Test
    fun aPinchOfAFoodThatHasARowFromAnotherPickIsNotNamedASecondTime() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val pepper = http.food("Black pepper", ShopSection.SAUCES)
        http.pick(http.newRecipe("Soup", 1, " | | black pepper").id, 1)
        val steak = http.newRecipe("Steak", 1, "60 | g | black pepper")
        // 60 g is too much to be at home: a row to buy.
        http.pick(steak.id, 1)
        assertEquals(listOf(60.0 to false), http.list().rows().map { it.grams to it.atHome })
        assertEquals(emptyList(), http.list().seasonings)
        // Then a row that is at home, which is added and put back as such.
        answer(http.delete("/api/picks/$PICK_WEEK/${steak.id}"), HttpStatusCode.OK)
        http.pick(http.newRecipe("Stew", 1, "1 | g | black pepper").id, 1)
        val atHome = http.list()
        assertEquals(listOf(1.0 to true), atHome.rows().map { it.grams to it.atHome })
        assertEquals(emptyList(), atHome.seasonings)
        assertEquals(listOf(true), http.toBuy(pepper.id).rows().map { it.addedToBuy })
        assertEquals(atHome, http.undoToBuy(pepper.id))
    }

    @Test
    fun saltWithAnAmountInOnePickIsARowAndNotNamedApartForAnother() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val salt = http.food("Salt", ShopSection.SAUCES)
        http.pick(http.newRecipe("Soup", 1, " | | salt, to taste").id, 1)
        http.pick(http.newRecipe("Brine", 1, "60 | g | salt").id, 1)
        val list = http.list()
        assertEquals(listOf("i${salt.id}" to true), list.rows().map { it.key to it.atHome })
        assertEquals(emptyList(), list.seasonings)
        assertEquals(listOf(false), http.toBuy(salt.id).rows().map { it.atHome })
    }

    @Test
    fun waterIsNowhereOnTheListAlsoWhenItsRowWasTicked() = testApplication {
        val db = Database(pickServer())
        val http = pickClient("alice")
        val water = http.food("Water", ShopSection.DRINKS)
        http.pick(http.newRecipe("Soup", 1, "500 | ml | water\n200 | g | leek").id, 1)
        // A tick of the row water had before issue 782, which remembers it.
        val alice = db.userQueries.selectBySubject("sub-alice").executeAsOne().id
        db.shoppingQueries.insertCheck(alice, PICK_WEEK, "i${water.id}", "Water", 500.0, null, 0.0, null)

        assertEquals(listOf("Leek"), http.list().rows().map { it.name })
        // An app that still shows the row can take the tick off, tick it and tick it again; none brings it back.
        assertEquals(listOf("Leek"), http.untick("i${water.id}").rows().map { it.name })
        assertEquals(listOf("Leek"), http.tick("i${water.id}").rows().map { it.name })
        answer(http.put("/api/shopping/$PICK_WEEK/again") { setBody(ShoppingRowKey("i${water.id}")) }, HttpStatusCode.Conflict)
        answer(http.put("/api/shopping/$PICK_WEEK/to-buy/${water.id}"), HttpStatusCode.Conflict)

        // Bottles of water put on the list by hand are an own item as any other.
        val own = answer(http.post("/api/shopping/$PICK_WEEK/extras") { setBody(ShoppingExtraInput("Water")) }, HttpStatusCode.Created).body<WeekShopping>()
        assertEquals(listOf("Leek", "Water"), own.rows().map { it.name }.sorted())
    }

    @Test
    fun waterLinkedToNoFoodHasNoRowEither() = testApplication {
        pickServer()
        val http = pickClient("alice")
        http.pick(http.newRecipe("Soup", 1, "500 | ml | Water (cold)\n200 | g | leek").id, 1)
        assertEquals(listOf("Leek"), http.list().rows().map { it.name })
    }

    @Test
    fun onlyAFoodThePicksUseCanBePutOnTheListAsToBuy() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val sugar = http.food("Sugar", ShopSection.BAKING)
        val spice = http.food("Ras el hanout", ShopSection.SAUCES, negligible = true)
        for (id in listOf(sugar.id, spice.id)) answer(http.put("/api/shopping/$PICK_WEEK/to-buy/$id"), HttpStatusCode.Conflict)
        answer(http.put("/api/shopping/$PICK_WEEK/to-buy/999999"), HttpStatusCode.NotFound)
        answer(http.delete("/api/shopping/$PICK_WEEK/to-buy/999999"), HttpStatusCode.NotFound)
        answer(http.put("/api/shopping/$PICK_WEEK/to-buy/sugar"), HttpStatusCode.BadRequest)
        answer(http.delete("/api/shopping/2026-11-17/to-buy/${sugar.id}"), HttpStatusCode.BadRequest)
        // A bought row no pick needs any more is nothing the picks use.
        val tea = http.newRecipe("Tea", 1, "2 | g | sugar")
        http.pick(tea.id, 1)
        http.tick("i${sugar.id}")
        answer(http.delete("/api/picks/$PICK_WEEK/${tea.id}"), HttpStatusCode.OK)
        answer(http.put("/api/shopping/$PICK_WEEK/to-buy/${sugar.id}"), HttpStatusCode.Conflict)
        assertNull(http.untick("i${sugar.id}").rows().firstOrNull())
    }

    /** A food of [section] priced with a [pack], of which a pick needs [grams]. */
    private class Case(val name: String, val section: ShopSection, val pack: String?, val grams: Double, val atHome: Boolean)

    private suspend fun HttpClient.food(name: String, section: ShopSection, negligible: Boolean = false, gramsPerMl: Double? = null): Ingredient {
        val food = answer(post("/api/ingredients") { setBody(IngredientInput(name, negligible = negligible, gramsPerMl = gramsPerMl)) }, HttpStatusCode.Created).body<Ingredient>()
        answer(put("/api/ingredients/${food.id}/section") { setBody(SectionChoice(section.name)) }, HttpStatusCode.OK)
        return food
    }

    private fun WeekShopping.rows(): List<ShoppingRow> = groups.flatMap { it.rows }

    private suspend fun HttpClient.row(name: String): ShoppingRow = list().rows().single { it.name == name }

    private suspend fun HttpClient.toBuy(id: Long): WeekShopping = answer(put("/api/shopping/$PICK_WEEK/to-buy/$id"), HttpStatusCode.OK).body()

    private suspend fun HttpClient.undoToBuy(id: Long): WeekShopping = answer(delete("/api/shopping/$PICK_WEEK/to-buy/$id"), HttpStatusCode.OK).body()

    private suspend fun HttpClient.untick(key: String): WeekShopping =
        answer(put("/api/shopping/$PICK_WEEK") { setBody(ShoppingCheck(key, false)) }, HttpStatusCode.OK).body()
}
