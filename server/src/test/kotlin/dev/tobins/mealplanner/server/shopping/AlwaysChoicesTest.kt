package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.SectionChoice
import dev.tobins.mealplanner.api.ShoppingAlways
import dev.tobins.mealplanner.api.ShoppingAlwaysInput
import dev.tobins.mealplanner.api.ShoppingCheck
import dev.tobins.mealplanner.api.ShoppingExtraInput
import dev.tobins.mealplanner.api.ShoppingRow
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
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The foods always at home and always to buy on the list of the week's picks (issue 784): what is set goes before the rule of
 * [ProbablyAtHomeListTest], every week, and what is put on the week's list as to buy before a food being always at home.
 */
class AlwaysChoicesTest {
    private val nextWeek = "2026-11-23"

    @Test
    fun aFoodAlwaysAtHomeIsThereWhateverItsAmountEveryWeekUntilItIsCleared() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val rice = http.food("Rice", ShopSection.WORLD)
        val leek = http.food("Leek", ShopSection.FRUIT_VEG)
        val yeast = http.food("Yeast", ShopSection.BAKING)
        // 400 g, an amount in bags and none at all: each is to buy by the rule.
        val feast = http.newRecipe("Feast", 1, "400 | g | rice\n1 | bag | leek\n | | yeast")
        http.pick(feast.id, 1)
        http.pick(feast.id, 1, week = nextWeek)
        val before = http.list()
        assertEquals(List(3) { false }, before.rows().map { it.atHome })

        val foods = listOf(rice, leek, yeast)
        val set = foods.map { http.always(it.id, ShoppingAlways.AT_HOME) }.last()
        // At home, the three rows without a price are no rows to buy any more (issue 787).
        val atHome = before.groups.map { group -> group.copy(rows = group.rows.map { it.copy(atHome = true, always = ShoppingAlways.AT_HOME) }, unpriced = 0) }
        assertEquals(atHome, set.groups)
        assertEquals(set, http.always(rice.id, ShoppingAlways.AT_HOME), "once more changes nothing")
        assertEquals(List(3) { true }, http.list(nextWeek).rows().map { it.atHome })

        foods.forEach { http.clearAlways(it.id) }
        assertEquals(before, http.list())
        assertEquals(before, http.clearAlways(rice.id), "cleared twice is as once")
    }

    @Test
    fun aFoodAlwaysToBuyIsARowWhateverItsAmountUntilItIsCleared() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val sugar = http.food("Sugar", ShopSection.BAKING)
        val spice = http.food("Ras el hanout", ShopSection.SAUCES, negligible = true)
        val pepper = http.food("Black pepper", ShopSection.SAUCES)
        val salt = http.food("Salt", ShopSection.SAUCES)
        val parsley = http.food("Parsley", ShopSection.FRUIT_VEG)
        http.pick(http.newRecipe("Curry", 2, "4 | g | sugar\n6 | g | ras el hanout\n | | black pepper\n | | salt, to taste\n | | parsley, to garnish").id, 1)
        val before = http.list()
        assertEquals(listOf("Sugar" to true), before.rows().map { it.name to it.atHome })
        assertEquals(setOf("Ras el hanout", "Black pepper", "Salt"), before.seasonings.map { it.name }.toSet())

        val foods = listOf(sugar, spice, pepper, salt, parsley)
        val set = foods.map { http.always(it.id, ShoppingAlways.BUY) }.last()
        assertEquals(
            mapOf("Sugar" to 2.0, "Ras el hanout" to 3.0, "Black pepper" to null, "Salt" to null, "Parsley" to null),
            set.rows().associate { it.name to it.grams },
        )
        for (row in set.rows()) assertEquals(listOf(false, false, ShoppingAlways.BUY, listOf("Curry")), listOf(row.atHome, row.addedToBuy, row.always, row.recipes), row.name)
        assertEquals(emptyList(), set.seasonings)

        foods.forEach { http.clearAlways(it.id) }
        assertEquals(before, http.list())
    }

    @Test
    fun whatOnlySeasonsStaysASeasoningWhenItIsAlwaysAtHomeAndAFreshFoodBecomesOne() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val spice = http.food("Ras el hanout", ShopSection.SAUCES, negligible = true)
        val parsley = http.food("Parsley", ShopSection.FRUIT_VEG)
        // Much of the spice, and parsley without an amount: by the rule parsley is nowhere but among the "to taste" names.
        http.pick(http.newRecipe("Curry", 1, "300 | g | ras el hanout\n | | parsley, to garnish").id, 1)
        assertEquals(listOf("Ras el hanout"), http.list().seasonings.map { it.name })

        http.always(spice.id, ShoppingAlways.AT_HOME)
        val set = http.always(parsley.id, ShoppingAlways.AT_HOME)
        val curry = listOf("Curry")
        assertEquals(
            setOf(ShoppingSeasoning(spice.id, "Ras el hanout", curry, ShoppingAlways.AT_HOME), ShoppingSeasoning(parsley.id, "Parsley", curry, ShoppingAlways.AT_HOME)),
            set.seasonings.toSet(),
        )
        assertEquals(emptyList(), set.groups)
        val added = http.toBuy(parsley.id)
        assertEquals(listOf(Triple("Parsley", true, ShoppingAlways.AT_HOME)), added.rows().map { Triple(it.name, it.addedToBuy, it.always) })
        assertEquals(set, http.undoToBuy(parsley.id))
    }

    @Test
    fun aFoodAlwaysAtHomeIsPutOnOneWeeksListAsToBuy() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val rice = http.food("Rice", ShopSection.WORLD)
        val bowl = http.newRecipe("Bowl", 1, "400 | g | rice")
        http.pick(bowl.id, 1)
        http.pick(bowl.id, 1, week = nextWeek)
        val atHome = http.always(rice.id, ShoppingAlways.AT_HOME)

        val added = http.toBuy(rice.id)
        assertEquals(listOf(listOf(false, true, ShoppingAlways.AT_HOME)), added.rows().map { listOf(it.atHome, it.addedToBuy, it.always) })
        assertEquals(added, http.always(rice.id, ShoppingAlways.AT_HOME), "set again (a request sent twice), it does not go home")
        assertEquals(listOf(true), http.list(nextWeek).rows().map { it.atHome }, "that week only")
        assertEquals(atHome, http.undoToBuy(rice.id))
    }

    @Test
    fun aFoodPutOnTheListIsAtHomeAtOnceWhenItIsSetToAlwaysBeThere() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val sugar = http.food("Sugar", ShopSection.BAKING)
        val tea = http.newRecipe("Tea", 1, "2 | g | sugar")
        http.pick(tea.id, 1)
        http.pick(tea.id, 1, week = nextWeek)
        http.toBuy(sugar.id)
        http.toBuy(sugar.id, nextWeek)

        val set = http.always(sugar.id, ShoppingAlways.AT_HOME)
        assertEquals(listOf(true to false), set.rows().map { it.atHome to it.addedToBuy })
        assertEquals(listOf(false to true), http.list(nextWeek).rows().map { it.atHome to it.addedToBuy }, "another week's list stays as the account made it")
        assertEquals(listOf(true to false), http.clearAlways(sugar.id).rows().map { it.atHome to it.addedToBuy }, "and nothing brings it back")
    }

    @Test
    fun aFoodPutOnTheListIsAsItWasAfterBeingSetToAlwaysBuyAndCleared() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val sugar = http.food("Sugar", ShopSection.BAKING)
        http.pick(http.newRecipe("Tea", 1, "2 | g | sugar").id, 1)
        val added = http.toBuy(sugar.id)

        // To buy anyway now, so there is nothing to undo.
        val set = http.always(sugar.id, ShoppingAlways.BUY)
        assertEquals(listOf(false to false), set.rows().map { it.atHome to it.addedToBuy })
        assertEquals(added, http.clearAlways(sugar.id))
    }

    @Test
    fun aTickedRowStaysTickedAndIsWhereItIsSetOnceUnticked() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val rice = http.food("Rice", ShopSection.WORLD)
        val spice = http.food("Ras el hanout", ShopSection.SAUCES, negligible = true)
        http.pick(http.newRecipe("Bowl", 1, "400 | g | rice\n1 | g | ras el hanout").id, 1)
        http.always(spice.id, ShoppingAlways.BUY)
        val keys = listOf("i${rice.id}", "i${spice.id}")
        keys.forEach { http.tick(it) }

        http.always(rice.id, ShoppingAlways.AT_HOME)
        val set = http.always(spice.id, ShoppingAlways.AT_HOME)
        assertEquals(keys.toSet(), set.rows().map { it.key }.toSet())
        for (row in set.rows()) assertEquals(listOf(true, false, false, ShoppingAlways.AT_HOME), listOf(row.checked, row.atHome, row.noLongerNeeded, row.always), row.name)
        assertEquals(emptyList(), set.seasonings)

        val unticked = keys.map { key -> answer(http.put("/api/shopping/$PICK_WEEK") { setBody(ShoppingCheck(key, false)) }, HttpStatusCode.OK).body<WeekShopping>() }.last()
        assertEquals(listOf("Rice" to true), unticked.rows().map { it.name to it.atHome })
        assertEquals(listOf("Ras el hanout"), unticked.seasonings.map { it.name })
    }

    @Test
    fun aBoughtRowNoPickNeedsSaysWhatIsSetAndAnOwnItemNamedLikeTheFoodDoesNot() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val rice = http.food("Rice", ShopSection.WORLD)
        val bowl = http.newRecipe("Bowl", 1, "400 | g | rice")
        http.pick(bowl.id, 1)
        http.tick("i${rice.id}")
        answer(http.delete("/api/picks/$PICK_WEEK/${bowl.id}"), HttpStatusCode.OK)
        answer(http.post("/api/shopping/$PICK_WEEK/extras") { setBody(ShoppingExtraInput("Rice")) }, HttpStatusCode.Created)

        // No pick needs it, and it can be set all the same: it is for every week.
        val rows = http.always(rice.id, ShoppingAlways.AT_HOME).rows()
        assertEquals(
            setOf(listOf("i${rice.id}", true, true, false, ShoppingAlways.AT_HOME), listOf(rows.single { it.key.startsWith("x:") }.key, false, false, false, null)),
            rows.map { listOf(it.key, it.checked, it.noLongerNeeded, it.atHome, it.always) }.toSet(),
        )
    }

    @Test
    fun aStapleIsAtHomeOnTheListAndCanBeSetToBuyOrLeftToTheRule() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val rice = answer(http.post("/api/ingredients") { setBody(IngredientInput("Rice", isStaple = true)) }, HttpStatusCode.Created).body<Ingredient>()
        http.pick(http.newRecipe("Bowl", 1, "400 | g | rice").id, 1)

        val before = http.list()
        assertEquals(listOf(400.0 to (true to ShoppingAlways.AT_HOME)), before.rows().map { it.grams to (it.atHome to it.always) })
        assertEquals(emptyList(), before.staples)
        assertEquals(listOf(true), http.toBuy(rice.id).rows().map { it.addedToBuy })
        assertEquals(before, http.undoToBuy(rice.id))
        assertEquals(listOf(false to ShoppingAlways.BUY), http.always(rice.id, ShoppingAlways.BUY).rows().map { it.atHome to it.always })

        assertEquals(listOf(false to null), http.clearAlways(rice.id).rows().map { it.atHome to it.always })
        val foods = answer(http.get("/api/ingredients"), HttpStatusCode.OK).body<List<Ingredient>>()
        assertEquals(false, foods.single { it.id == rice.id }.isStaple, "the mark is gone too, or it would be at home again")
    }

    @Test
    fun waterIsOnNoListWhateverIsSet() = testApplication {
        val db = Database(pickServer())
        val http = pickClient("alice")
        val water = http.food("Water", ShopSection.DRINKS)
        http.pick(http.newRecipe("Soup", 1, "500 | ml | water\n200 | g | leek").id, 1)
        for (always in ShoppingAlways.entries) answer(http.put("/api/shopping/$PICK_WEEK/always/${water.id}") { setBody(ShoppingAlwaysInput(always)) }, HttpStatusCode.Conflict)
        // A food set before it was named water.
        val alice = db.userQueries.selectBySubject("sub-alice").executeAsOne().id
        db.shoppingQueries.upsertAlways(alice, water.id, ShoppingAlways.BUY.name)
        assertEquals(listOf("Leek"), http.list().rows().map { it.name })
        http.clearAlways(water.id)
        assertEquals(emptyMap(), ShoppingStore(db, alice).always())
    }

    @Test
    fun aValueOfALaterServerCountsAsNoneAndWhatIsNoSettingIsRefused() = testApplication {
        val db = Database(pickServer())
        val http = pickClient("alice")
        val sugar = http.food("Sugar", ShopSection.BAKING)
        http.pick(http.newRecipe("Tea", 1, "2 | g | sugar").id, 1)
        val before = http.list()
        val alice = db.userQueries.selectBySubject("sub-alice").executeAsOne().id
        db.shoppingQueries.upsertAlways(alice, sugar.id, "ON_SUNDAYS")
        assertEquals(before, http.list())

        val path = "/api/shopping/$PICK_WEEK/always"
        for (body in listOf("""{"always":"SOMETIMES"}""", "{}")) answer(http.put("$path/${sugar.id}") { setBody(body) }, HttpStatusCode.BadRequest)
        val input = ShoppingAlwaysInput(ShoppingAlways.BUY)
        answer(http.put("$path/999999") { setBody(input) }, HttpStatusCode.NotFound)
        answer(http.delete("$path/999999"), HttpStatusCode.NotFound)
        answer(http.put("$path/sugar") { setBody(input) }, HttpStatusCode.BadRequest)
        answer(http.put("/api/shopping/2026-11-17/always/${sugar.id}") { setBody(input) }, HttpStatusCode.BadRequest)
        answer(http.delete("/api/shopping/2026-11-17/always/${sugar.id}"), HttpStatusCode.BadRequest)
        assertEquals(before, http.list())
    }

    private suspend fun HttpClient.food(name: String, section: ShopSection, negligible: Boolean = false): Ingredient {
        val food = answer(post("/api/ingredients") { setBody(IngredientInput(name, negligible = negligible)) }, HttpStatusCode.Created).body<Ingredient>()
        answer(put("/api/ingredients/${food.id}/section") { setBody(SectionChoice(section.name)) }, HttpStatusCode.OK)
        return food
    }

    private fun WeekShopping.rows(): List<ShoppingRow> = groups.flatMap { it.rows }

    private suspend fun HttpClient.always(id: Long, always: ShoppingAlways): WeekShopping =
        answer(put("/api/shopping/$PICK_WEEK/always/$id") { setBody(ShoppingAlwaysInput(always)) }, HttpStatusCode.OK).body()

    private suspend fun HttpClient.clearAlways(id: Long): WeekShopping = answer(delete("/api/shopping/$PICK_WEEK/always/$id"), HttpStatusCode.OK).body()

    private suspend fun HttpClient.toBuy(id: Long, week: String = PICK_WEEK): WeekShopping = answer(put("/api/shopping/$week/to-buy/$id"), HttpStatusCode.OK).body()

    private suspend fun HttpClient.undoToBuy(id: Long): WeekShopping = answer(delete("/api/shopping/$PICK_WEEK/to-buy/$id"), HttpStatusCode.OK).body()
}
