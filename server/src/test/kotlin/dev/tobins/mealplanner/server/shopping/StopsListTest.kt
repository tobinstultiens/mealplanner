package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.SectionChoice
import dev.tobins.mealplanner.api.ShoppingCheck
import dev.tobins.mealplanner.api.ShoppingExtraInput
import dev.tobins.mealplanner.api.ShoppingPacks
import dev.tobins.mealplanner.api.ShoppingProductInput
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.api.ShoppingRowKey
import dev.tobins.mealplanner.api.ShopsSetting
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.ingredients.products.Pieces
import dev.tobins.mealplanner.api.PackSize
import dev.tobins.mealplanner.server.ingredients.products.ProductSearchStore
import dev.tobins.mealplanner.server.ingredients.products.ProductValues
import dev.tobins.mealplanner.server.ingredients.products.StoreListing
import dev.tobins.mealplanner.server.recipes.PICK_WEEK
import dev.tobins.mealplanner.server.recipes.answer
import dev.tobins.mealplanner.server.recipes.newRecipe
import dev.tobins.mealplanner.server.recipes.pick
import dev.tobins.mealplanner.server.recipes.pickClient
import dev.tobins.mealplanner.server.recipes.pickKitchen
import dev.tobins.mealplanner.server.recipes.pickServer
import dev.tobins.mealplanner.server.recipes.rounded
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Which stores are a stop on the shopping list (issue 786): the one that saves most, and another that adds €5 or more. On
 * [pickServer]'s week, where a kilo of beef saves €5 at Jumbo and one of chicken €3 at AH; the other foods here cost €10 a
 * kilo too.
 */
class StopsListTest {
    @Test
    fun theStoreThatSavesMostIsAStopWithAFewCentsAndTheFirstOfTwoThatSaveTheSame() = testApplication {
        pickServer()
        val http = pickClient("alice")
        http.pickKitchen()
        val bite = http.newRecipe("Bite", 1, "4 | g | Beef\n5 | g | Chicken")
        http.pick(bite.id, 1)
        val list = http.list()
        assertEquals(listOf(Store.JUMBO to listOf("Beef"), null to listOf("Chicken")), list.names())
        assertEquals(0.02, rounded(list.saving))

        // €3 at both.
        http.pick(http.newRecipe("Feast", 1, "596 | g | Beef\n995 | g | Chicken").id, 1)
        assertEquals(listOf(Store.AH to listOf("Chicken"), null to listOf("Beef")), http.list().names())
    }

    @Test
    fun anExtraStoreJustUnderTheAmountIsNoStopAndOneAtTheAmountIs() = testApplication {
        pickServer()
        val http = pickClient("alice")
        http.pickKitchen()
        // AH saves €6, Jumbo €4.99.
        http.pick(http.newRecipe("Feast", 1, "2000 | g | Chicken\n998 | g | Beef").id, 1)

        val under = http.list()

        assertEquals(listOf(Store.AH to listOf("Chicken"), null to listOf("Beef")), under.names())
        // An app that can name no store there shows a row without an offer; one that can finds it apart.
        val beef = under.row("Beef")
        assertEquals(listOf(null, null), listOf(beef.offer, beef.saving))
        assertEquals(Store.JUMBO to "50% korting", beef.offerElsewhere?.let { it.store to it.deal })
        assertNull(under.row("Chicken").offerElsewhere)
        assertEquals(6.0 to listOf(6.0, 0.0), rounded(under.saving) to under.groups.map { rounded(it.saving) })

        http.pick(http.newRecipe("Bite", 1, "2 | g | Beef").id, 1)
        val enough = http.list()
        assertEquals(listOf(Store.AH to listOf("Chicken"), Store.JUMBO to listOf("Beef")), enough.names())
        assertEquals(11.0 to listOf(6.0, 5.0), rounded(enough.saving) to enough.groups.map { rounded(it.saving) })
        assertEquals(listOf(null, null), enough.rows().map { it.offerElsewhere })

        // The account's own amount, and every offer.
        http.leastSaving(5.01)
        assertEquals(listOf(Store.AH, null), http.list().groups.map { it.store })
        http.everyOfferCounts()
        assertEquals(listOf(Store.AH, Store.JUMBO), http.list().groups.map { it.store })
    }

    @Test
    fun anExtraStoreCountsOnlyWhatItSavesMoreThanAStop() = testApplication {
        val db = Database(pickServer())
        val http = pickClient("alice")
        http.pickKitchen()
        db.food(http, "Cheese")
        db.offer(Store.JUMBO, "Cheese", "30% korting", "300 g")
        db.offer(Store.LIDL, "Cheese", "40% korting", "450 g")
        // Lidl would save €8 on two kilos of cheese; Jumbo, where one goes for the beef, €6 on them.
        val feast = http.newRecipe("Feast", 1, "1000 | g | Beef\n2000 | g | Cheese")
        http.pick(feast.id, 1)
        val near = http.list()
        assertEquals(listOf(Store.JUMBO to listOf("Beef", "Cheese")), near.names())
        assertEquals(11.0, rounded(near.saving))
        assertNull(near.row("Cheese").offerElsewhere, "it has an offer where it is")

        // For three times as much it adds €6.
        http.pick(feast.id, 3)
        assertEquals(listOf(Store.JUMBO to listOf("Beef"), Store.LIDL to listOf("Cheese")), http.list().names())
    }

    @Test
    fun aRowOfAStoreThatIsNoStopGoesToItsSecondBestOffer() = testApplication {
        val db = Database(pickServer())
        val http = pickClient("alice")
        http.pickKitchen()
        db.food(http, "Cheese")
        db.offer(Store.AH, "Cheese", "20% korting", "200 g")
        db.offer(Store.LIDL, "Cheese", "40% korting", "450 g")
        db.offer(Store.JUMBO, "Cheese", "30% korting", "300 g")
        // Jumbo saves €8 in all; Lidl's 40% on the kilo of cheese €4, €1 more than Jumbo's 30%, and AH €2.
        http.pick(http.newRecipe("Feast", 1, "1000 | g | Beef\n1000 | g | Cheese").id, 1)

        val list = http.list()

        assertEquals(listOf(Store.JUMBO to listOf("Beef", "Cheese")), list.names())
        val cheese = list.row("Cheese")
        assertEquals(Triple(Store.JUMBO, "30% korting", 3.0), Triple(cheese.offer?.store, cheese.offer?.deal, rounded(cheese.saving)))
        assertEquals(ShoppingPacks(4, "300 g"), cheese.pickUp, "the pack of the offer it goes by")
        assertEquals(8.0, rounded(list.saving))
        assertEquals(listOf(8.0), list.groups.map { rounded(it.saving) })
    }

    @Test
    fun underAnyStoreARowTakesTheRegularPackAndNotThatOfItsOfferElsewhere() = testApplication {
        val db = Database(pickServer())
        val http = pickClient("alice")
        http.pickKitchen()
        db.food(http, "Cheese")
        db.offer(Store.JUMBO, "Cheese", "30% korting", "300 g")
        answer(http.post("/api/ingredients") { setBody(IngredientInput("Tofu", pricePerKg = 10.0)) }, HttpStatusCode.Created)
        db.offer(Store.JUMBO, "Tofu", "30% korting", "200 g")
        val board = http.newRecipe("Board", 1, "2000 | g | Chicken\n600 | g | Cheese\n600 | g | Tofu")
        http.pick(board.id, 1)

        val list = http.list()

        assertEquals(listOf(Store.AH to listOf("Chicken"), null to listOf("Cheese", "Tofu")), list.names())
        assertEquals(ShoppingPacks(2, "500 g"), list.row("Cheese").pickUp)
        // Its price is set by hand, so no pack of it is known: the offer's is Jumbo's, where nobody goes for it.
        assertEquals("200 g" to null, list.row("Tofu").let { it.offerElsewhere?.packSize to it.pickUp })
        // What is still to buy after a tick is said in the same pack.
        http.tick(list.row("Cheese").key)
        http.leastSaving(100.0)
        http.pick(board.id, 2)
        assertEquals(ShoppingPacks(1, "500 g"), http.list().row("Cheese").stillToBuy?.pickUp)
    }

    @Test
    fun aTakenProductMakesItsStoreAStopWhateverItAdds() = testApplication {
        val db = Database(pickServer())
        val http = pickClient("alice")
        val kitchen = http.pickKitchen()
        db.product(Store.JUMBO, "J1")
        http.pick(http.newRecipe("Stew", 1, "1000 | g | Chicken\n100 | g | Beef\n100 | g | Lentils").id, 1)
        assertEquals(listOf(Store.AH, null), http.list().groups.map { it.store })

        val taken = http.take(kitchen.lentils.id, "J1")

        assertEquals(listOf(Store.AH to listOf("Chicken"), Store.JUMBO to listOf("Beef", "Lentils")), taken.names())
        assertEquals(3.5, rounded(taken.saving))
    }

    @Test
    fun aProductTakenForAFoodAtHomeIsNoReasonToGoToItsStore() = testApplication {
        val db = Database(pickServer())
        val http = pickClient("alice")
        http.pickKitchen()
        val sugar = db.food(http, "Sugar", ShopSection.BAKING)
        db.product(Store.JUMBO, "J1")
        http.pick(http.newRecipe("Stew", 1, "1000 | g | Chicken\n100 | g | Beef\n5 | g | Sugar").id, 1)

        val atHome = http.take(sugar.id, "J1")
        assertTrue(atHome.row("Sugar").atHome)
        assertEquals(null, atHome.storeOf("Beef"))

        // To buy after all, it is one.
        val toBuy = answer(http.put("/api/shopping/$PICK_WEEK/to-buy/${sugar.id}"), HttpStatusCode.OK).body<WeekShopping>()
        assertEquals(Store.JUMBO, toBuy.storeOf("Beef"))
    }

    @Test
    fun anAccountWithOneStoreKeepsItsOffersThere() = testApplication {
        pickServer()
        val http = pickClient("alice")
        http.pickKitchen()
        http.pick(http.newRecipe("Stew", 1, "1000 | g | Chicken\n100 | g | Beef").id, 1)
        answer(http.put("/api/shops") { setBody(ShopsSetting(listOf(Store.JUMBO, Store.AH))) }, HttpStatusCode.OK)
        assertEquals(null, http.list().storeOf("Beef"))

        answer(http.put("/api/shops") { setBody(ShopsSetting(listOf(Store.JUMBO))) }, HttpStatusCode.OK)

        assertEquals(Store.JUMBO to 0.5, http.list().let { it.storeOf("Beef") to rounded(it.saving) })
    }

    @Test
    fun whatIsProbablyAtHomeCountsForNoStoreUntilItIsToBuy() = testApplication {
        val db = Database(pickServer())
        val http = pickClient("alice")
        http.pickKitchen()
        val sugar = db.food(http, "Sugar", ShopSection.BAKING)
        db.offer(Store.JUMBO, "Sugar", "50% korting", "1 kg")
        // AH saves €6 and Jumbo €4.90 on the beef; the 40 g of sugar would make that €5.10.
        http.pick(http.newRecipe("Stew", 1, "2000 | g | Chicken\n980 | g | Beef\n40 | g | Sugar").id, 1)
        val before = http.list()
        assertEquals(true to null, before.row("Sugar").atHome to before.storeOf("Beef"))
        assertEquals(6.0, rounded(before.saving))

        // An app that does not set it apart can tick it: that moves no other row either.
        val ticked = http.tick("i${sugar.id}")
        assertEquals(false to null, ticked.row("Sugar").atHome to ticked.storeOf("Beef"))
        http.untick("i${sugar.id}")

        val added = answer(http.put("/api/shopping/$PICK_WEEK/to-buy/${sugar.id}"), HttpStatusCode.OK).body<WeekShopping>()
        assertEquals(Store.JUMBO to 11.1, added.storeOf("Beef") to rounded(added.saving))
    }

    @Test
    fun saltCountsOnceItIsToBuyThoughARecipesCostLeavesItOut() = testApplication {
        val db = Database(pickServer())
        val http = pickClient("alice")
        http.pickKitchen()
        val salt = db.food(http, "Salt", ShopSection.SAUCES)
        db.offer(Store.JUMBO, "Salt", "50% korting", "1 kg")
        http.pick(http.newRecipe("Curry", 1, "2000 | g | Chicken\n980 | g | Beef\n40 | g | Salt").id, 1)
        assertEquals(null, http.list().storeOf("Beef"))

        val added = answer(http.put("/api/shopping/$PICK_WEEK/to-buy/${salt.id}"), HttpStatusCode.OK).body<WeekShopping>()

        assertEquals(Store.JUMBO to 0.2, added.storeOf("Beef") to rounded(added.row("Salt").saving))
    }

    @Test
    fun aLineInOtherWordsCountsForItsStoreAndSaysWhatItSaves() = testApplication {
        val db = Database(pickServer())
        val http = pickClient("alice")
        http.pickKitchen()
        db.food(http, "Lime")
        db.offer(Store.JUMBO, "Lime", "50% korting", "1 kg")
        // AH saves €6 and Jumbo €4.90 on the beef; the limes, 100 g each, save €0.50 apiece, of which the pick itself counts only the whole one.
        http.pick(http.newRecipe("Tacos", 1, "2000 | g | Chicken\n980 | g | Beef\n1 | lime | \n | | juice of 1 lime").id, 1)

        val list = http.list()

        assertEquals(listOf(Store.AH, Store.JUMBO), list.groups.map { it.store })
        assertEquals(listOf(4.9, 1.0, 11.9), listOf(list.row("Beef").saving, list.row("Lime").saving, list.saving).map(::rounded))
        http.pick(http.newRecipe("Salsa", 1, " | | juice of 1 lime").id, 1)
        assertEquals(1.5, rounded(http.list().row("Lime").saving))
    }

    @Test
    fun tickingMovesNoRowAndKeepsWhatEachSaves() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val kitchen = http.pickKitchen()
        http.pick(http.newRecipe("Feast", 1, "1000 | g | Beef\n1000 | g | Chicken\n100 | g | Lettuce").id, 1)
        answer(http.post("/api/shopping/$PICK_WEEK/extras") { setBody(ShoppingExtraInput("Beef")) }, HttpStatusCode.Created)
        val before = http.list()
        assertEquals(listOf(Store.JUMBO to listOf("Beef", "Beef"), null to listOf("Lettuce", "Chicken")), before.names())

        for (row in before.rows()) {
            val ticked = http.tick(row.key)
            assertEquals(before.names(), ticked.names(), "after ${row.name}")
            assertEquals(before.saving, ticked.saving)
        }
        val ticked = http.list()
        assertEquals(5.0, rounded(ticked.rows().single { it.key == "i${kitchen.beef.id}" }.boughtSaving))
        // Chicken is on offer at AH, which is no stop: bought anywhere, it saved nothing.
        assertEquals(Store.AH to 0.0, ticked.row("Chicken").let { it.offerElsewhere?.store to it.boughtSaving })
    }

    @Test
    fun aTickSentLateOfARowUnderAnyStoreSavesNothingAndOneFromBeforeKeepsWhatThePhoneShowed() = testApplication {
        val db = Database(pickServer())
        val http = pickClient("alice")
        val kitchen = http.pickKitchen()
        val tofu = db.food(http, "Tofu")
        db.offer(Store.AH, "Tofu", "30% korting", "300 g")
        // Jumbo saves €5 and AH €1.50.
        http.pick(http.newRecipe("Feast", 1, "1000 | g | Beef\n400 | g | Chicken\n100 | g | Tofu").id, 1)
        assertEquals(listOf(null, null), listOf("Chicken", "Tofu").map { http.list().storeOf(it) })
        suspend fun late(key: String, shown: ShoppingCheck.Shown) =
            answer(http.put("/api/shopping/$PICK_WEEK") { setBody(ShoppingCheck(key, true, shown = shown)) }, HttpStatusCode.OK)
                .body<WeekShopping>().rows().single { it.key == key }.boughtSaving

        // As an app sends a row without a saving.
        assertEquals(0.0, late("i${tofu.id}", ShoppingCheck.Shown(grams = 100.0, saving = 0.0, tickedOn = "2026-11-15")))
        // A phone whose list had AH as a stop when it was ticked there.
        assertEquals(1.2, late("i${kitchen.chicken.id}", ShoppingCheck.Shown(grams = 400.0, saving = 1.2, savingStore = Store.AH, tickedOn = "2026-11-15")))
    }

    @Test
    fun aBoughtRowNoPickNeedsStaysAtTheStoreItSavedAtThoughThatIsNoStopNow() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val kitchen = http.pickKitchen()
        val feast = http.newRecipe("Feast", 1, "1000 | g | Beef")
        http.pick(feast.id, 1)
        http.pick(http.newRecipe("Salad", 1, "100 | g | Chicken").id, 1)
        http.tick("i${kitchen.beef.id}")
        answer(http.delete("/api/picks/$PICK_WEEK/${feast.id}"), HttpStatusCode.OK)

        val list = http.list()

        assertEquals(listOf(Store.AH to listOf("Chicken"), Store.JUMBO to listOf("Beef")), list.names())
        assertEquals(listOf(true, 5.0, null, null), list.row("Beef").let { listOf(it.noLongerNeeded, rounded(it.boughtSaving), it.offer, it.offerElsewhere) })
    }

    @Test
    fun aRowThatNeedsMoreAfterItsStoreIsNoStopAnyMoreKeepsTheStoreItsTickSavedAt() = testApplication {
        val db = Database(pickServer())
        val http = pickClient("alice")
        val kitchen = http.pickKitchen()
        val beef = "i${kitchen.beef.id}"
        val stew = http.newRecipe("Stew", 1, "800 | g | Beef")
        http.pick(stew.id, 1)
        http.tick(beef)
        // AH saves €9 now, and Jumbo's €8 on 1.6 kg of beef is not enough to go there too.
        http.leastSaving(10.0)
        val feast = http.newRecipe("Feast", 1, "3000 | g | Chicken")
        http.pick(feast.id, 1)
        http.pick(stew.id, 2)
        val grown = http.list()
        assertEquals(null to 4.0, grown.storeOf("Beef") to rounded(grown.row("Beef").boughtSaving))
        assertNotNull(grown.row("Beef").stillToBuy)

        val again = answer(http.put("/api/shopping/$PICK_WEEK/again") { setBody(ShoppingRowKey(beef)) }, HttpStatusCode.OK).body<WeekShopping>().row("Beef")

        // The rest was bought anywhere and saved nothing; the €4 were saved at Jumbo.
        assertEquals(listOf(1600.0, 4.0, null), listOf(again.boughtGrams, rounded(again.boughtSaving), again.stillToBuy))
        assertEquals("JUMBO", db.shoppingQueries.selectChecks(db.userQueries.selectBySubject("sub-alice").executeAsOne().id, PICK_WEEK).executeAsList().single().savingStore)
        answer(http.delete("/api/picks/$PICK_WEEK/${stew.id}"), HttpStatusCode.OK)
        assertEquals(Store.JUMBO, http.list().storeOf("Beef"))
    }

    /** A food priced at €10 a kg with AH's pack of 500 g, 100 g a piece. */
    private suspend fun Database.food(http: HttpClient, name: String, section: ShopSection = ShopSection.OTHER): Ingredient {
        priceQueries.upsertPrice(name, "AH", "AH $name", "500 g", 5.0, 10.0, "2026-11-15T00:00:00Z", null, null, null)
        val food = answer(http.post("/api/ingredients") { setBody(IngredientInput(name, gramsPerPiece = 100.0)) }, HttpStatusCode.Created).body<Ingredient>()
        answer(http.put("/api/ingredients/${food.id}/section") { setBody(SectionChoice(section.name)) }, HttpStatusCode.OK)
        return food
    }

    private fun Database.offer(store: Store, name: String, deal: String, size: String) =
        offerQueries.insertOffer(store.name, "$store $name", deal, null, null, size, null, PICK_WEEK, "2026-11-22", null, null)

    /** A product [id] of [store] that the comparison stored, a pack of 500 g of €2. */
    private fun Database.product(store: Store, id: String) {
        val products = ProductSearchStore(this)
        products.replaceSearch(store, "product", LISTED, listOf(id))
        val values = ProductValues(FoodBasis.PER_100_G, Nutrition(200.0, 20.0, null, null, null, null, null, null), Pieces(PackSize(grams = 500.0)))
        products.replaceProduct(store, StoreListing(id, "$store product", packSize = "500 g", priceEur = 2.0), values, LISTED)
    }

    private suspend fun HttpClient.take(ingredientId: Long, id: String): WeekShopping =
        answer(put("/api/shopping/$PICK_WEEK/product/$ingredientId") { setBody(ShoppingProductInput(Store.JUMBO, id)) }, HttpStatusCode.OK).body()

    private suspend fun HttpClient.leastSaving(euros: Double) = answer(put("/api/shops") { setBody(ShopsSetting(leastSaving = euros)) }, HttpStatusCode.OK)

    private suspend fun HttpClient.untick(key: String) =
        answer(put("/api/shopping/$PICK_WEEK") { setBody(ShoppingCheck(key, false)) }, HttpStatusCode.OK)

    private fun WeekShopping.rows(): List<ShoppingRow> = groups.flatMap { it.rows }

    private fun WeekShopping.row(name: String): ShoppingRow = rows().single { it.name == name }

    private fun WeekShopping.storeOf(name: String): Store? = groups.single { group -> group.rows.any { it.name == name } }.store

    private fun WeekShopping.names(): List<Pair<Store?, List<String>>> = groups.map { group -> group.store to group.rows.map { it.name } }

    private companion object {
        /** When the product's list was fetched, in epoch seconds. */
        const val LISTED = 1_800_000_000L
    }
}
