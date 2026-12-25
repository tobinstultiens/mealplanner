package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.SectionChoice
import dev.tobins.mealplanner.api.ShoppingCheck
import dev.tobins.mealplanner.api.ShoppingMeasure
import dev.tobins.mealplanner.api.ShoppingPacks
import dev.tobins.mealplanner.api.ShoppingRest
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.api.ShoppingRowKey
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.recipes.PICK_WEEK
import dev.tobins.mealplanner.server.recipes.answer
import dev.tobins.mealplanner.server.recipes.newRecipe
import dev.tobins.mealplanner.server.recipes.pick
import dev.tobins.mealplanner.server.recipes.pickClient
import dev.tobins.mealplanner.server.recipes.pickKitchen
import dev.tobins.mealplanner.server.recipes.pickServer
import dev.tobins.mealplanner.server.recipes.rounded
import dev.tobins.mealplanner.shopping.BuyingUnit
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

/** What is still to buy of a ticked row whose need grew (issue 816), and ticking that rest off. */
class StillToBuyTest {
    /** Ticks the row of [name] at [before] servings of a recipe with [line] for one, and gives it at each of [after]. */
    private suspend fun HttpClient.grown(name: String, line: String, before: Int, vararg after: Int): List<ShoppingRow> {
        val recipe = newRecipe("Dish of $name", 1, line)
        pick(recipe.id, before)
        assertNull(tick(row(name).key).row(name).stillToBuy, "just bought")
        return after.map {
            pick(recipe.id, it)
            row(name)
        }
    }

    private fun assertRest(expected: ShoppingRest?, row: ShoppingRow, message: String? = null) {
        assertEquals(true, row.checked, "an app from before this shows it as ticked")
        val rest = row.stillToBuy
        assertEquals(expected, rest?.copy(grams = rounded(rest.grams), measure = rest.measure?.let { it.copy(amount = rounded(it.amount)!!) }), message)
    }

    @Test
    fun aWeightThatGrowsSaysTheRestAndOneThatShrinksOrGrowsByARoundingNothing() = testApplication {
        pickServer()
        val http = pickClient("alice")
        http.food("Tomato")
        val (more, same, fewer) = http.grown("Tomato", "400 | g | tomato", 3, 5, 3, 1)
        assertRest(ShoppingRest(grams = 800.0), more, "1.2 kg bought, 2 kg needed")
        assertRest(null, same)
        assertRest(null, fewer)

        // 313 g was said as 350 g, and that is what was bought.
        http.food("Leek")
        http.pick(http.newRecipe("Soup", 1, "313 | g | leek").id, 1)
        http.tick(http.row("Leek").key)
        val extra = http.newRecipe("Pie", 1, "10 | g | leek")
        for ((servings, rest) in listOf(3 to null, 5 to null, 14 to ShoppingRest(grams = 103.0))) {
            http.pick(extra.id, servings)
            assertRest(rest, http.row("Leek"), "${servings}0 g more than was needed")
        }
    }

    @Test
    fun aCountThatGrowsSaysHowManyMore() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val foods = mapOf("Lime" to http.food("Lime").id, "Onion" to http.food("Onion", gramsPerPiece = 100.0).id)
        http.food("Garlic", gramsPerPiece = 5.0)
        for (name in listOf("Lime", "Onion")) http.put("/api/ingredients/${foods.getValue(name)}/section") { setBody(SectionChoice("FRUIT_VEG")) }

        assertRest(ShoppingRest(pieces = 1.0), http.grown("Lime", "1 | lime |", 2, 3).single(), "without a weight")
        val onion = http.grown("Onion", "0.5 | onion |", 3, 4, 5)
        assertRest(null, onion[0], "one and a half was two onions")
        assertRest(ShoppingRest(pieces = 1.0), onion[1], "with a weight")
        assertRest(ShoppingRest(measure = ShoppingMeasure(2.0, BuyingUnit.CLOVE.key)), http.grown("Garlic", "2 | cloves | garlic", 1, 2).single())
        assertRest(ShoppingRest(measure = ShoppingMeasure(1.0, BuyingUnit.BAG.key)), http.grown("Rocket", "1 | bag | rocket", 1, 2).single(), "a line of no food")
    }

    @Test
    fun aPackWithEnoughLeftCoversTheNewNeed() = testApplication {
        val db = Database(pickServer())
        val http = pickClient("alice")
        http.food("Milk", gramsPerMl = 1.03)
        http.food("Egg")
        db.price("Milk", "1 l")
        db.price("Egg", "6 stuks")

        val milk = http.grown("Milk", "50 | ml | milk", 4, 13, 20, 26)
        assertRest(null, milk[0], "a litre bought for 200 ml holds 650 ml")
        assertRest(null, milk[1], "and just a litre")
        assertRest(ShoppingRest(pickUp = ShoppingPacks(1, "1 l")), milk[2], "not 1.3 l")
        val egg = http.grown("Egg", "1 | egg |", 4, 6, 13)
        assertRest(null, egg[0])
        assertRest(ShoppingRest(pickUp = ShoppingPacks(2, "6 stuks")), egg[1], "a pack in pieces")
    }

    @Test
    fun aRowKnownInPartSaysTheWeightThatGrewAndNoAmountWhereItCannotTell() = testApplication {
        pickServer()
        val http = pickClient("alice")
        http.food("Kale")
        val stew = http.newRecipe("Stew", 1, "200 | g | kale\n1 | bag | kale")
        http.pick(stew.id, 1)
        http.tick(http.row("Kale").key)
        assertRest(null, http.row("Kale"))
        val mash = http.newRecipe("Mash", 1, "300 | g | kale")
        http.pick(mash.id, 1)
        assertRest(ShoppingRest(grams = 300.0), http.row("Kale"))
        http.pick(stew.id, 2)
        assertRest(ShoppingRest(), http.row("Kale"), "a bag more, or something else that is counted")
    }

    @Test
    fun onlyATickedRowThatThePicksNeedHasARest() = testApplication {
        pickServer()
        val http = pickClient("alice")
        http.food("Tomato")
        val sauce = http.newRecipe("Sauce", 1, "400 | g | tomato")
        http.pick(sauce.id, 1)
        val key = http.row("Tomato").key
        http.tick(key)
        http.pick(sauce.id, 3)
        // Un-ticked, all of it is to buy again.
        val off = answer(http.put("/api/shopping/$PICK_WEEK") { setBody(ShoppingCheck(key, false)) }, HttpStatusCode.OK).body<WeekShopping>().row("Tomato")
        assertEquals(listOf(false, null, 1200.0), listOf(off.checked, off.stillToBuy, off.grams))
        http.tick(key)
        answer(http.delete("/api/picks/$PICK_WEEK/${sauce.id}"), HttpStatusCode.OK)
        assertRest(null, http.row("Tomato"), "bought and no longer needed")
    }

    @Test
    fun theRestTickedOffKeepsWhatThePhoneShowedAndBothSavings() = testApplication {
        val db = Database(pickServer())
        val http = pickClient("alice")
        val kitchen = http.pickKitchen()
        val stew = http.newRecipe("Stew", 1, "200 | g | beef")
        http.pick(stew.id, 2)
        val key = "i${kitchen.beef.id}"
        suspend fun beef() = http.list().groups.flatMap { it.rows }.single { it.key == key }
        suspend fun again(shown: ShoppingCheck.Shown?) =
            answer(http.put("/api/shopping/$PICK_WEEK/again") { setBody(ShoppingRowKey(key, shown)) }, HttpStatusCode.OK)
        http.tick(key)
        assertEquals(400.0 to 2.0, beef().let { it.boughtGrams to rounded(it.boughtSaving) })

        // The phone showed 800 g as its rest was ticked off, and another phone has made that 1.2 kg since.
        http.pick(stew.id, 6)
        again(ShoppingCheck.Shown(grams = 800.0))
        assertEquals(800.0 to 4.0, beef().let { it.boughtGrams to rounded(it.boughtSaving) }, "saved on what is bought, not on the 1.2 kg")
        assertRest(ShoppingRest(pickUp = ShoppingPacks(1, "1 kg")), beef())

        // The offer is over when the last of it is bought: what was saved before stays.
        Store.entries.forEach { db.offerQueries.deleteOffers(it.name) }
        again(null)
        assertEquals(1200.0 to 4.0, beef().let { it.boughtGrams to rounded(it.boughtSaving) })
        assertRest(null, beef())
    }

    /** A phone that ticked the row offline at an older, smaller amount, and has the newer list when that goes out. */
    @Test
    fun tickingTheRestNeverRemembersLessThanWasBought() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val kitchen = http.pickKitchen()
        val eggs = http.food("Egg")
        val dish = http.newRecipe("Dish", 1, "200 | g | beef\n2 | egg |")
        http.pick(dish.id, 2)
        for (id in listOf(kitchen.beef.id, eggs.id)) http.tick("i$id")
        http.pick(dish.id, 4)
        suspend fun again(id: Long, shown: ShoppingCheck.Shown): ShoppingRow =
            answer(http.put("/api/shopping/$PICK_WEEK/again") { setBody(ShoppingRowKey("i$id", shown)) }, HttpStatusCode.OK)
                .body<WeekShopping>().groups.flatMap { it.rows }.single { it.key == "i$id" }

        val beef = again(kitchen.beef.id, ShoppingCheck.Shown(grams = 100.0))
        assertEquals(400.0 to 2.0, beef.boughtGrams to rounded(beef.boughtSaving), "nor a saving on what was not bought")
        val egg = again(eggs.id, ShoppingCheck.Shown(pieces = 1.0))
        assertEquals(4.0, egg.boughtPieces)
        assertRest(ShoppingRest(pieces = 4.0), egg)
        assertEquals(6.0, again(eggs.id, ShoppingCheck.Shown(pieces = 6.0)).boughtPieces, "more than before counts")
    }

    private fun Database.price(name: String, pack: String) =
        priceQueries.upsertPrice(name, "AH", "AH $name", pack, 2.5, 10.0, "2026-11-15T00:00:00Z", null, null, null)

    private suspend fun HttpClient.food(name: String, gramsPerMl: Double? = null, gramsPerPiece: Double? = null): Ingredient =
        answer(post("/api/ingredients") { setBody(IngredientInput(name, gramsPerMl = gramsPerMl, gramsPerPiece = gramsPerPiece)) }, HttpStatusCode.Created).body()

    private fun WeekShopping.row(name: String): ShoppingRow = groups.flatMap { it.rows }.single { it.name == name }

    private suspend fun HttpClient.row(name: String): ShoppingRow = list().row(name)
}
