package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.PackSize
import dev.tobins.mealplanner.api.SectionChoice
import dev.tobins.mealplanner.api.ShoppingProduct
import dev.tobins.mealplanner.api.ShoppingProductInput
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.ingredients.ShoppingKey
import dev.tobins.mealplanner.server.ingredients.products.Pieces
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
import dev.tobins.mealplanner.server.releasedJson
import dev.tobins.mealplanner.shopping.ShopSection
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import dev.tobins.mealplanner.released.api.WeekShopping as ReleasedWeekShopping

/**
 * The product the account takes for a food on the shopping list (issue 711): kept every week, it names the product on
 * the food's row and prices the row and the totals by it, also where another product is cheaper. On [pickServer]'s
 * week, where beef is half price at Jumbo and chicken 30% off at AH, and beef costs €10 a kg by the price lookup.
 */
class ChosenProductsTest {
    /** When the stores' lists below were fetched, in epoch seconds. */
    private val listedAt = 1_800_000_000L

    @Test
    fun aChosenProductPricesItsRowAndTheTotalsOnThisWeeksAndNextWeeksList() = testApplication {
        val products = ProductSearchStore(Database(pickServer()))
        products.list(Store.AH, "rundergehakt", listedAt, StoreListing("41", "AH Rundergehakt", packSize = "300 g", priceEur = 4.5, promotion = "2e halve prijs"), grams = 300.0)
        products.list(Store.JUMBO, "rundergehakt", listedAt, StoreListing("J7", "Jumbo Rundergehakt 1 kg", packSize = "1 kg", priceEur = 8.0), grams = 1000.0)
        val http = pickClient("alice")
        http.everyOfferCounts()
        val kitchen = http.pickKitchen()
        val stew = http.newRecipe("Stew", 2, "400 | g | Beef\n200 | g | Lentils")
        val salad = http.newRecipe("Salad", 1, "200 | g | Chicken\n100 | g | Lettuce")
        http.pick(stew.id, 2)
        http.pick(salad.id, 1)
        val next = "2026-11-23"
        http.pick(stew.id, 2, week = next)

        // AH's 300 g packs, though Jumbo's beef is on offer at half price and the lookup's costs €4 for the 400 g: two of
        // them, €9. The row is under AH with the chicken, without the offer and its saving, and the totals count it.
        val chosen = http.choose(kitchen.beef.id, ShoppingProductInput(Store.AH, "41"))
        val ahBeef = ShoppingProduct(
            Store.AH, "41", "AH Rundergehakt", "300 g", 4.5, Instant.ofEpochSecond(listedAt).toString(), stored = true,
            packs = 2, price = 9.0, promotion = "2e halve prijs",
        )
        assertEquals(
            listOf(Store.AH to listOf("Beef", "Chicken"), null to listOf("Lettuce", "Lentils")),
            chosen.groups.map { group -> group.store to group.rows.map { it.name } },
        )
        val beef = chosen.row("Beef")
        assertEquals(ahBeef, beef.product)
        assertEquals(listOf(null, null), listOf(beef.offer, beef.saving))
        assertEquals(listOf(0.6 to 9.0, 0.0 to 0.0), chosen.groups.map { rounded(it.saving) to rounded(it.productsPrice) })
        assertEquals(0.6 to 9.0, rounded(chosen.saving) to rounded(chosen.productsPrice))
        assertEquals(chosen, http.list(), "kept")

        // Every week the food is on the list: next week's has it too, priced for that week's amount.
        val nextWeek = http.list(next)
        assertEquals(ahBeef, nextWeek.row("Beef").product)
        assertEquals(9.0, rounded(nextWeek.productsPrice))

        // Changed to Jumbo's kilo: one pack, €8, under Jumbo, and Jumbo's own offer on beef is not counted on it.
        val changed = http.choose(kitchen.beef.id, ShoppingProductInput(Store.JUMBO, " J7 "))
        assertEquals(listOf(Store.AH to listOf("Chicken"), Store.JUMBO to listOf("Beef")), changed.groups.take(2).map { g -> g.store to g.rows.map { it.name } })
        val jumbo = changed.row("Beef")
        assertEquals(Triple("J7", 1, 8.0), Triple(jumbo.product?.id, jumbo.product?.packs, jumbo.product?.price))
        assertEquals(listOf(null, null), listOf(jumbo.offer, jumbo.saving))
        assertEquals(0.6 to 8.0, rounded(changed.saving) to rounded(changed.productsPrice))

        // Cleared, the row is the plain food again, as it was before any choice.
        val cleared = answer(http.delete("/api/shopping/$PICK_WEEK/product/${kitchen.beef.id}"), HttpStatusCode.OK).body<WeekShopping>()
        assertNull(cleared.row("Beef").product)
        assertEquals(listOf(Store.AH, Store.JUMBO, null), cleared.groups.map { it.store })
        assertEquals(2.6 to 0.0, rounded(cleared.saving) to rounded(cleared.productsPrice))
        assertNull(http.list(next).row("Beef").product)
        assertEquals(HttpStatusCode.OK, http.delete("/api/shopping/$PICK_WEEK/product/${kitchen.beef.id}").status, "clearing again changes nothing")
    }

    /**
     * A row without a chosen product is priced as before, on a list where another food has one: the expectations of two
     * tests of [WeekShoppingViewTest], the savings of `aRowWithAnOfferIsUnderItsStoreWithTheDealAndTheListSavesTheSum`
     * (chicken €0.60 under AH, beef €2 under Jumbo, €2.60 in all) and what the beef's tick keeps in
     * `unpickingTakesTheUntickedRowsAwayAndKeepsTheTickedOneAsBought` (€2).
     */
    @Test
    fun aRowWithoutAChoiceIsPricedAsBefore() = testApplication {
        val products = ProductSearchStore(Database(pickServer()))
        products.list(Store.AH, "linzen", listedAt, StoreListing("7", "AH Linzen", packSize = "400 g", priceEur = 1.29), grams = 400.0)
        val http = pickClient("alice")
        http.everyOfferCounts()
        val kitchen = http.pickKitchen()
        val stew = http.newRecipe("Stew", 2, "400 | g | Beef\n200 | g | Lentils")
        val salad = http.newRecipe("Salad", 1, "200 | g | Chicken\n100 | g | Lettuce")
        http.pick(stew.id, 2)
        http.pick(salad.id, 1)
        val before = http.list()

        val after = http.choose(kitchen.lentils.id, ShoppingProductInput(Store.AH, "7"))

        for (name in listOf("Beef", "Chicken", "Lettuce")) assertEquals(before.row(name), after.row(name), name)
        assertEquals(listOf(0.6, 2.0), listOf("Chicken", "Beef").map { rounded(after.row(it).saving) })
        assertEquals(2.6, rounded(after.saving))
        assertEquals(1.29, rounded(after.productsPrice))
        // Ticked, the beef keeps Jumbo's €2, as a tick did before.
        val ticked = http.tick("i${kitchen.beef.id}").row("Beef")
        assertEquals(Store.JUMBO to 2.0, ticked.offer?.store to rounded(ticked.boughtSaving))
    }

    @Test
    fun aProductGoneFromTheStoredListsKeepsItsNameAndLastPriceWithItsTime() = testApplication {
        val db = Database(pickServer())
        val products = ProductSearchStore(db)
        val listing = StoreListing("41", "AH Rundergehakt", packSize = "300 g", priceEur = 4.5, promotion = "Bonus")
        products.list(Store.AH, "rundergehakt", listedAt, listing, grams = 300.0)
        val http = pickClient("alice")
        val kitchen = http.pickKitchen()
        http.pick(http.newRecipe("Stew", 2, "400 | g | Beef").id, 2)
        http.choose(kitchen.beef.id, ShoppingProductInput(Store.AH, "41"))

        // A day later the word's list is fetched again with a new price, which the list shows, and its copy keeps.
        val later = listedAt + 86_400
        products.replaceSearch(Store.AH, "rundergehakt", later, listOf("41"))
        products.updateListing(Store.AH, listing.copy(priceEur = 5.0))
        val repriced = http.list().row("Beef").product
        assertEquals(Triple(5.0, Instant.ofEpochSecond(later).toString(), 10.0), Triple(repriced?.packPrice, repriced?.priceKnownAt, repriced?.price))

        // Then no list has it and its values are old: the stored products drop it, and the choice did not keep it there.
        products.deleteSearchesBefore(later + 1, later + 1)
        assertEquals(0, db.productSearchQueries.selectValuesFetchedAt("AH", listOf("41")).executeAsList().size)
        val gone = http.list()
        assertEquals(
            ShoppingProduct(Store.AH, "41", "AH Rundergehakt", "300 g", 5.0, Instant.ofEpochSecond(later).toString(), stored = false, packs = 2, price = 10.0),
            gone.row("Beef").product,
        )
        assertEquals(Store.AH, gone.groups.single().store)
        assertEquals(10.0, rounded(gone.productsPrice))

        // Only what the server stored can be chosen: it is gone now, and another store's or an unknown product never was.
        for (input in listOf(ShoppingProductInput(Store.AH, "41"), ShoppingProductInput(Store.LIDL, "41"), ShoppingProductInput(Store.JUMBO, "nope"))) {
            assertEquals(HttpStatusCode.NotFound, http.put("/api/shopping/$PICK_WEEK/product/${kitchen.beef.id}") { setBody(input) }.status, input.toString())
        }
        assertEquals(HttpStatusCode.BadRequest, http.put("/api/shopping/$PICK_WEEK/product/${kitchen.beef.id}") { setBody(ShoppingProductInput(Store.AH, " ")) }.status)
        assertEquals(HttpStatusCode.BadRequest, http.put("/api/shopping/2026-11-17/product/${kitchen.beef.id}") { setBody(ShoppingProductInput(Store.AH, "41")) }.status)
        assertEquals(HttpStatusCode.NotFound, http.put("/api/shopping/$PICK_WEEK/product/999") { setBody(ShoppingProductInput(Store.AH, "41")) }.status)
        assertEquals(gone, http.list(), "a refused choice leaves the one kept")
    }

    /** The released app (v0.1.19) reads the list with a chosen product, its row under the product's store and the totals without another store's saving. */
    @Test
    fun theReleasedAppReadsAListWithAChosenProduct() = testApplication {
        ProductSearchStore(Database(pickServer())).list(Store.AH, "rundergehakt", listedAt, StoreListing("41", "AH Rundergehakt", packSize = "300 g", priceEur = 4.5), grams = 300.0)
        val http = pickClient("alice")
        val kitchen = http.pickKitchen()
        http.pick(http.newRecipe("Stew", 2, "400 | g | Beef\n200 | g | Lentils").id, 2)
        http.choose(kitchen.beef.id, ShoppingProductInput(Store.AH, "41"))

        val read = releasedJson.decodeFromString<ReleasedWeekShopping>(http.get("/api/shopping/$PICK_WEEK").bodyAsText())
        assertEquals(listOf(Store.AH.name to listOf("Beef"), null to listOf("Lentils")), read.groups.map { g -> g.store?.name to g.rows.map { it.name } })
        assertEquals(listOf(null, null), read.groups.first().rows.single().let { listOf(it.offer, it.saving) })
        assertEquals(0.0, read.saving)
    }

    /** Whether a row is of so little that it is probably at home (issue 782) goes by the pack the account takes, not the price lookup's. */
    @Test
    fun aRowIsProbablyAtHomeByThePackOfTheChosenProduct() = testApplication {
        val products = ProductSearchStore(Database(pickServer()))
        products.list(Store.AH, "linzen", listedAt, StoreListing("51", "AH Linzen", packSize = "100 g", priceEur = 1.0), grams = 100.0)
        val http = pickClient("alice")
        val kitchen = http.pickKitchen()
        http.put("/api/ingredients/${kitchen.lentils.id}/section") { setBody(SectionChoice("WORLD")) }
        http.pick(http.newRecipe("Soup", 2, "60 | g | Lentils").id, 2)
        assertEquals(true, http.list().row("Lentils").atHome, "60 g of the kilo of the price lookup")
        assertEquals(false, http.choose(kitchen.lentils.id, ShoppingProductInput(Store.AH, "51")).row("Lentils").atHome, "60 g of 100 g")
    }

    @Test
    fun aRowIsPricedByThePacksItsAmountNeeds() {
        fun need(grams: Double = 0.0, pieces: Double = 0.0, ingredient: Ingredient = food) =
            ShoppingNeed(ShoppingKey.Ingredient(ingredient.id), ingredient, ingredient.name, ShopSection.OTHER).also {
                it.grams = grams
                it.pieces = pieces
            }
        fun product(packSize: String?, grams: Double? = null, ml: Double? = null, pieces: Long? = null, price: Double? = 2.0) =
            ChosenProduct(Store.JUMBO, "1", ProductCopy("Wraps", packSize, grams, ml, pieces, price, listedAt, null), stored = true, promotion = null)
        fun ChosenProduct.packsAndPrice(need: ShoppingNeed) = on(need).let { it.packs to it.price }

        // By weight, rounded up: 1 kg of 400 g packs is three.
        assertEquals(3 to 6.0, product("400 g", grams = 400.0).packsAndPrice(need(grams = 1000.0)))
        // A weight the store's text gives, when its own figure is missing; exactly two packs is two.
        assertEquals(2 to 4.0, product("2 x 250 g").packsAndPrice(need(grams = 1000.0)))
        // A litre at the food's density: 1500 g of milk of 1.03 g/ml is two packs.
        assertEquals(2 to 4.0, product("1 l", ml = 1000.0).packsAndPrice(need(grams = 1500.0, ingredient = food.copy(gramsPerMl = 1.03))))
        // Pieces by the pack's pieces, where the row has no weight: 10 wraps of packs of 8.
        assertEquals(2 to 4.0, product("8 stuks", pieces = 8).packsAndPrice(need(pieces = 10.0)))
        // Pieces also when the pack's weight is known but the row's is not.
        assertEquals(1 to 2.0, product("8 stuks", grams = 480.0, pieces = 8).packsAndPrice(need(pieces = 6.0)))
        // What can't be compared costs one pack, and says so: a row in bags, and a pack without a size.
        val inBags = need(pieces = 2.0).also {
            it.addOther("bag", 2.0)
            it.addOtherThanBare(countsPacks = false)
        }
        assertEquals(null to 2.0, product("8 stuks", pieces = 8).packsAndPrice(inBags))
        assertEquals(null to 2.0, product(null).packsAndPrice(need(grams = 500.0)))
        // A count written in stuks is listed with its unit, and is pieces all the same.
        val inStuks = need(pieces = 10.0).also { it.addOther("piece", 10.0) }
        assertEquals(2 to 4.0, product("8 stuks", pieces = 8).packsAndPrice(inStuks))
        // Cloves or slices are no pieces of a pack, nor are pieces that are only part of the amount.
        val cloves = need(grams = 50.0, pieces = 10.0).also { it.addOtherThanBare(countsPacks = false) }
        assertEquals(null to 2.0, product(null, pieces = 8).packsAndPrice(cloves))
        val partlyByWeight = need(grams = 200.0, pieces = 10.0).also {
            it.gramsKnown = false
            it.addOtherThanBare(countsPacks = false)
        }
        assertEquals(null to 2.0, product("8 stuks", pieces = 8).packsAndPrice(partlyByWeight))
        // A product without a price prices nothing.
        assertEquals(1 to null, product("500 g", grams = 500.0, price = null).packsAndPrice(need(grams = 500.0)))
    }

    private val food = Ingredient(1, "Wraps", null, null, null, null, null, isStaple = false)

    /** Stores [listing], with a pack of [grams], as [store]'s whole list for [word] fetched [at]. */
    private fun ProductSearchStore.list(store: Store, word: String, at: Long, listing: StoreListing, grams: Double) {
        replaceSearch(store, word, at, listOf(listing.productId))
        val values = ProductValues(FoodBasis.PER_100_G, Nutrition(200.0, 20.0, null, null, null, null, null, null), Pieces(PackSize(grams = grams)))
        replaceProduct(store, listing, values, at)
    }

    private suspend fun HttpClient.choose(ingredientId: Long, input: ShoppingProductInput): WeekShopping =
        answer(put("/api/shopping/$PICK_WEEK/product/$ingredientId") { setBody(input) }, HttpStatusCode.OK).body()

    private fun WeekShopping.row(name: String): ShoppingRow = groups.flatMap { it.rows }.single { it.name == name }
}
