package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.PackSize
import dev.tobins.mealplanner.api.SectionChoice
import dev.tobins.mealplanner.api.ShoppingExtraInput
import dev.tobins.mealplanner.api.ShoppingPacks
import dev.tobins.mealplanner.api.ShoppingProductInput
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.ingredients.products.Pieces
import dev.tobins.mealplanner.server.ingredients.products.ProductSearchStore
import dev.tobins.mealplanner.server.ingredients.products.ProductValues
import dev.tobins.mealplanner.server.ingredients.products.StoreListing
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

/**
 * What the rows of the list of the week's picks cost and what they add up to (issue 787). The foods here cost €2.50 for
 * 250 g at AH, unless a test says otherwise.
 */
class RowPriceListTest {
    @Test
    fun aRowCostsItsPacksAtTheRegularPriceAndTheListAndItsGroupTheSum() = testApplication {
        val db = Database(pickServer())
        val http = pickClient("alice")
        db.food(http, "Butter")
        db.food(http, "Curd", pack = "500 g", euros = 1.19)
        http.pick(http.newRecipe("Cake", 1, "600 | g | butter\n900 | g | curd").id, 1)

        val list = http.list()

        assertEquals(Said(7.5, Store.AH, false), list.row("Butter").said())
        assertEquals(Said(2.38, Store.AH, false), list.row("Curd").said())
        assertEquals(Triple(9.88, 0, listOf(9.88)), Triple(list.price, list.unpriced, list.groups.map { it.price }))
    }

    @Test
    fun anOfferOfTwoPacksCountsOnlyWhenTwoAreToPickUpAndForWhatItCovers() = testApplication {
        val db = Database(pickServer())
        val http = pickClient("alice")
        db.food(http, "Butter")
        db.offer(Store.AH, "Butter", "2 voor 4,00", "250 g")
        val cake = http.newRecipe("Cake", 1, "200 | g | butter")
        fun WeekShopping.butter() = row("Butter").let { it.pickUp?.count to it.said() }

        http.pick(cake.id, 1)
        assertEquals(1 to Said(2.5, Store.AH, false), http.list().butter())
        http.pick(cake.id, 2)
        assertEquals(2 to Said(4.0, Store.AH, false), http.list().butter())
        http.pick(cake.id, 3)
        assertEquals(3 to Said(6.5, Store.AH, false), http.list().butter())
    }

    @Test
    fun anOffersOwnPriceBeforeIsTheRegularOneOfItsStoreAndElseTheRegularPriceSaysWhoseItIs() = testApplication {
        val db = Database(pickServer())
        val http = pickClient("alice")
        db.food(http, "Butter")
        db.food(http, "Curd")
        db.offer(Store.JUMBO, "Butter", "2 voor 4,00", "250 g")
        db.offer(Store.JUMBO, "Curd", "1+1 gratis", "250 g", before = 3.0)
        val cake = http.newRecipe("Cake", 1, "200 | g | butter\n200 | g | curd")

        http.pick(cake.id, 1)
        val one = http.list()
        assertEquals(Said(2.5, Store.AH, false), one.row("Butter").said(), "AH's price under Jumbo's offer")
        assertEquals(Said(3.0, Store.JUMBO, false), one.row("Curd").said())

        http.pick(cake.id, 3)
        val three = http.list()
        // Two at the deal and the third at AH's price; the curd's third at Jumbo's own.
        assertEquals(Said(6.5, Store.AH, false), three.row("Butter").said())
        assertEquals(Said(6.0, Store.JUMBO, false), three.row("Curd").said())
    }

    @Test
    fun aRowWhoseOfferIsAtAStoreThatIsNoStopCostsItsRegularPrice() = testApplication {
        val http = pickClient("alice")
        val db = Database(pickServer())
        db.food(http, "Butter")
        db.food(http, "Curd")
        db.offer(Store.AH, "Butter", "25% korting", "250 g")
        db.offer(Store.JUMBO, "Curd", "25% korting", "250 g")
        http.pick(http.newRecipe("Cake", 1, "1000 | g | butter\n500 | g | curd").id, 1)

        val list = http.list()

        assertEquals(Said(7.5, Store.AH, false), list.row("Butter").said())
        val curd = list.row("Curd")
        assertEquals(Store.JUMBO to Said(5.0, Store.AH, false), curd.offerElsewhere?.store to curd.said())
        assertEquals(listOf(Store.AH to 7.5, null to 5.0), list.groups.map { it.store to it.price })
    }

    @Test
    fun aTakenProductCostsWhatItsRowAlreadySaidItDoes() = testApplication {
        val db = Database(pickServer())
        val http = pickClient("alice")
        val butter = db.food(http, "Butter")
        http.pick(http.newRecipe("Cake", 1, "600 | g | butter").id, 1)
        val products = ProductSearchStore(db)
        products.replaceSearch(Store.JUMBO, "boter", LISTED, listOf("J1"))
        val values = ProductValues(FoodBasis.PER_100_G, Nutrition(700.0, 1.0, null, null, null, null, null, null), Pieces(PackSize(grams = 500.0)))
        products.replaceProduct(Store.JUMBO, StoreListing("J1", "Jumbo Butter", packSize = "500 g", priceEur = 4.19), values, LISTED)

        val list = answer(http.put("/api/shopping/$PICK_WEEK/product/${butter.id}") { setBody(ShoppingProductInput(Store.JUMBO, "J1")) }, HttpStatusCode.OK)
            .body<WeekShopping>()

        val row = list.row("Butter")
        assertEquals(Said(8.38, Store.JUMBO, false), row.said())
        assertEquals(8.38, row.product?.price)
        assertEquals(8.38, list.price)
    }

    @Test
    fun aFoodWithoutAKnownPackCostsItsWeightAndSaysAbout() = testApplication {
        val db = Database(pickServer())
        val http = pickClient("alice")
        db.food(http, "Curd", pack = "per 100 g")
        answer(http.post("/api/ingredients") { setBody(IngredientInput("Honey", pricePerKg = 8.0)) }, HttpStatusCode.Created)
        http.pick(http.newRecipe("Bowl", 1, "600 | g | curd\n250 | g | honey").id, 1)

        val list = http.list()

        assertEquals(null to Said(6.0, Store.AH, true), list.row("Curd").let { it.pickUp to it.said() })
        assertEquals(Said(2.0, null, true), list.row("Honey").said(), "a price set by hand is no store's")
        assertEquals(8.0, list.price)
    }

    @Test
    fun aRowWithoutAPriceSaysNoneAndIsCountedAndWhatIsNotToBuyIsNeither() = testApplication {
        val db = Database(pickServer())
        val http = pickClient("alice")
        db.food(http, "Butter")
        val sugar = db.food(http, "Sugar")
        answer(http.put("/api/ingredients/${sugar.id}/section") { setBody(SectionChoice(ShopSection.BAKING.name)) }, HttpStatusCode.OK)
        answer(http.post("/api/ingredients") { setBody(IngredientInput("Capers")) }, HttpStatusCode.Created)
        answer(http.post("/api/shopping/$PICK_WEEK/extras") { setBody(ShoppingExtraInput("Sponges")) }, HttpStatusCode.Created)
        val cake = http.newRecipe("Cake", 1, "200 | g | butter\n80 | g | capers\n2 | g | sugar")
        http.pick(cake.id, 1)

        val list = http.list()

        assertNull(list.row("Capers").price)
        assertNull(list.row("Sponges").price)
        assertEquals(true to null, list.row("Sugar").let { it.atHome to it.price })
        assertEquals(2.5 to 2, list.price to list.unpriced)
        assertEquals(listOf(2.5 to 2), list.groups.map { it.price to it.unpriced })

        // Ticking changes neither, also not of what is at home.
        for (row in list.rows()) {
            val ticked = http.tick(row.key)
            assertEquals(2.5 to 2, ticked.price to ticked.unpriced, "after ${row.name}")
        }

        // More of a ticked row than was bought: the row and the sum are of the whole need.
        http.pick(cake.id, 3)
        val grown = http.list()
        assertEquals(7.5, grown.row("Butter").price)
        assertEquals(ShoppingPacks(2, "250 g"), grown.row("Butter").stillToBuy?.pickUp)

        // A bought row no pick needs any more is not in the sum.
        http.pick(http.newRecipe("Toast", 1, "200 | g | butter").id, 1)
        answer(http.delete("/api/picks/$PICK_WEEK/${cake.id}"), HttpStatusCode.OK)
        val unpicked = http.list()
        assertEquals(true to null, unpicked.row("Capers").let { it.noLongerNeeded to it.price })
        assertEquals(2.5 to 1, unpicked.price to unpicked.unpriced)
    }

    @Test
    fun aListOfOnlyRowsWithoutAPriceHasNoSum() = testApplication {
        pickServer()
        val http = pickClient("alice")
        answer(http.post("/api/shopping/$PICK_WEEK/extras") { setBody(ShoppingExtraInput("Sponges")) }, HttpStatusCode.Created)

        val list = http.list()

        assertEquals(null to 1, list.price to list.unpriced)
    }

    /** What a row says of its price. */
    private data class Said(val euros: Double?, val store: Store?, val about: Boolean)

    private fun ShoppingRow.said() = Said(price, priceStore, priceAbout)

    private fun WeekShopping.rows(): List<ShoppingRow> = groups.flatMap { it.rows }

    private fun WeekShopping.row(name: String): ShoppingRow = rows().single { it.name == name }

    private suspend fun Database.food(http: HttpClient, name: String, pack: String = "250 g", euros: Double = 2.5): Ingredient {
        priceQueries.upsertPrice(name, "AH", "AH $name", pack, euros, 10.0, "2026-11-15T00:00:00Z", null, null, null)
        return answer(http.post("/api/ingredients") { setBody(IngredientInput(name)) }, HttpStatusCode.Created).body()
    }

    private fun Database.offer(store: Store, name: String, deal: String, size: String, before: Double? = null) =
        offerQueries.insertOffer(store.name, "$store $name", deal, null, before, size, null, PICK_WEEK, "2026-11-22", null, null)

    private companion object {
        /** When the taken product's list was fetched, in epoch seconds. */
        const val LISTED = 1_800_000_000L
    }
}
