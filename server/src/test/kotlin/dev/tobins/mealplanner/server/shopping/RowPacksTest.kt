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
import dev.tobins.mealplanner.shopping.saysPiecesAlone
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
 * What to pick up for a row of the list of the week's picks (issue 783): packs of the product taken for the food, else of
 * the offer on the row, else of the product its regular price comes from, and nothing where the pack can't be compared.
 */
class RowPacksTest {
    @Test
    fun thePackIsOfTheTakenProductElseTheOfferElseTheRegularPrice() = testApplication {
        val db = Database(pickServer())
        val http = pickClient("alice")
        val butter = http.food("Butter")
        db.price("Butter", "250 g")
        http.pick(http.newRecipe("Cake", 1, "600 | g | butter").id, 1)
        assertEquals(ShoppingPacks(3, "250 g"), http.row("Butter").pickUp, "the regular price's product")

        db.offer("AH", "AH Butter", "200 g")
        assertEquals(ShoppingPacks(3, "200 g"), http.row("Butter").pickUp, "the offer on the row")

        val products = ProductSearchStore(db)
        products.replaceSearch(Store.JUMBO, "boter", LISTED, listOf("J1"))
        val values = ProductValues(FoodBasis.PER_100_G, Nutrition(700.0, 1.0, null, null, null, null, null, null), Pieces(PackSize(grams = 500.0)))
        products.replaceProduct(Store.JUMBO, StoreListing("J1", "Jumbo Butter", packSize = "500 g", priceEur = 4.0), values, LISTED)
        val taken = answer(http.put("/api/shopping/$PICK_WEEK/product/${butter.id}") { setBody(ShoppingProductInput(Store.JUMBO, "J1")) }, HttpStatusCode.OK)
        assertEquals(ShoppingPacks(2, "500 g"), taken.body<WeekShopping>().row("Butter").pickUp, "the taken product")

        answer(http.delete("/api/shopping/$PICK_WEEK/product/${butter.id}"), HttpStatusCode.OK)
        assertEquals(ShoppingPacks(3, "200 g"), http.row("Butter").pickUp)
    }

    @Test
    fun anOfferThatNamesNoOneSizeLeavesItToTheRegularPackOfItsOwnStoreOnly() = testApplication {
        val db = Database(pickServer())
        val http = pickClient("alice")
        // Each priced with AH's 250 g, and its offer as the store writes it.
        val offers = listOf(
            Triple("Cheese", "AH", "200-250 gram") to ShoppingPacks(2, "250 g"),
            Triple("Ham", "JUMBO", "Alle verpakkingen à 100-175 gram") to null,
            Triple("Salami", "AH", "Diverse soorten") to ShoppingPacks(2, "250 g"),
            Triple("Tofu", "JUMBO", "Per verpakking") to null,
            Triple("Feta", "JUMBO", "Alle verpakkingen à 150 gram, per stuk") to ShoppingPacks(2, "150 gram"),
            // A size of another kind is the offer's own: the regular pack is not said in its place.
            Triple("Wraps", "AH", "8 stuks") to null,
        )
        for ((offer) in offers) {
            val (name, store, size) = offer
            http.food(name)
            db.price(name, "250 g")
            db.offer(store, "$store $name", size)
        }
        http.food("Kiwi")
        db.price("Kiwi", "500 g")
        // A price by weight, though its title names a size: no packs of it.
        db.offerQueries.insertOffer("AH", "AH Kiwi 500 gram", "2,79 per 500 gram", 2.79, 3.49, null, null, PICK_WEEK, "2026-11-22", null, null)
        http.pick(http.newRecipe("Board", 1, (offers.map { it.first.first } + "Kiwi").joinToString("\n") { "300 | g | $it" }).id, 1)

        val rows = http.list().rows()
        assertEquals(offers.associate { it.first.first to it.second } + ("Kiwi" to null), rows.associate { it.name to it.pickUp })
        assertEquals(offers.map { it.first.first }.toSet() + "Kiwi", rows.filter { it.offer != null }.map { it.name }.toSet(), "each shows its offer")
    }

    @Test
    fun piecesAreCountedInPacksOfPiecesAndAPackThatCannotBeComparedIsNone() = testApplication {
        val db = Database(pickServer())
        val http = pickClient("alice")
        for ((name, pack) in listOf("Egg" to "6 stuks", "Onion" to "1 kg", "Cream" to "per fles", "Flour" to "1 kg", "Milk" to "1 l", "Spinach" to "450 g")) {
            http.food(name)
            db.price(name, pack)
        }
        answer(http.post("/api/ingredients") { setBody(IngredientInput("Rice", pricePerKg = 2.0)) }, HttpStatusCode.Created)
        db.price("Rice", "1 kg")
        val lines = "8 | egg | large\n2 | onion | large\n200 | g | cream\n500 | g | flour\n1 | bag | flour\n1100 | ml | milk\n200 | g | rice\n200 | g | spinach\n2 | g | saffron"
        http.pick(http.newRecipe("Feast", 1, lines).id, 1)
        answer(http.post("/api/shopping/$PICK_WEEK/extras") { setBody(ShoppingExtraInput("Egg")) }, HttpStatusCode.Created)

        val rows = http.list().rows().filter { !it.key.startsWith("x") }
        assertEquals(
            mapOf(
                "Cream" to null, "Egg" to ShoppingPacks(2, "6 stuks"), "Flour" to null, "Milk" to ShoppingPacks(2, "1 l"),
                "Onion" to null, "Rice" to null, "Saffron" to null, "Spinach" to ShoppingPacks(1, "450 g"),
            ),
            rows.associate { it.name to it.pickUp },
        )
        assertEquals(listOf(null), http.list().rows().filter { it.key.startsWith("x") }.map { it.pickUp }, "an own item has no amount")
    }

    @Test
    fun aCountWrittenWithAUnitHasItsPacksAndSaysItsPiecesAlone() = testApplication {
        val db = Database(pickServer())
        val http = pickClient("alice")
        val foods = listOf("Egg" to "6 stuks", "Leek" to "3 stuks", "Lemon" to "4 stuks", "Pepper" to "3 stuks", "Lime" to "3 stuks")
        val ids = foods.associate { (name, pack) ->
            db.price(name, pack)
            name to http.food(name).also { http.put("/api/ingredients/${it.id}/section") { setBody(SectionChoice("FRUIT_VEG")) } }.id
        }
        // A count beside a bag or a volume is only part of what is needed.
        val lines = "8 | stuks | egg\n2 | piece | leek\n2 | whole | lemon\n2 | stuks | pepper\n1 | bag | pepper\n2 | stuks | lime\n250 | ml | lime"
        http.pick(http.newRecipe("Feast", 1, lines).id, 1)

        val rows = http.list().rows().associate { it.name to (it.pickUp to it.saysPiecesAlone()) }
        val expected = mapOf(
            "Egg" to (ShoppingPacks(2, "6 stuks") to true), "Leek" to (ShoppingPacks(1, "3 stuks") to true),
            "Lemon" to (ShoppingPacks(1, "4 stuks") to true), "Pepper" to (null to false), "Lime" to (null to false),
        )
        assertEquals(expected, rows)

        // A product taken for the food counts its packs the same way.
        val products = ProductSearchStore(db)
        products.replaceSearch(Store.AH, "eieren", LISTED, listOf("E1"))
        val values = ProductValues(FoodBasis.PER_100_G, Nutrition(140.0, 12.0, null, null, null, null, null, null), Pieces(PackSize(grams = null)))
        products.replaceProduct(Store.AH, StoreListing("E1", "AH Eggs", packSize = "4 stuks", priceEur = 2.0), values, LISTED)
        val taken = answer(http.put("/api/shopping/$PICK_WEEK/product/${ids["Egg"]}") { setBody(ShoppingProductInput(Store.AH, "E1")) }, HttpStatusCode.OK)
        val egg = taken.body<WeekShopping>().row("Egg")
        assertEquals(ShoppingPacks(2, "4 stuks") to 4.0, egg.pickUp to egg.product?.price)
    }

    @Test
    fun aRowSaysWhetherPiecesAreAllItNeeds() = testApplication {
        pickServer()
        val http = pickClient("alice")
        listOf("Onion", "Pepper", "Garlic", "Carrot", "Leek").forEach { http.food(it) }
        val first = "2 | onion | large\n2 | stuks | pepper\n4 | cloves | garlic\n100 | g | carrot\n1 | leek |"
        http.pick(http.newRecipe("Soup", 1, first).id, 1)
        // An amount without a unit is counted nowhere, so the pieces are not all of the pepper.
        http.pick(http.newRecipe("Stew", 1, "1 | carrot |\n | | leek\n2 | | pepper").id, 1)

        val rows = http.list().rows().associate { it.name to it.allPieces }
        assertEquals(mapOf("Onion" to true, "Pepper" to false, "Garlic" to false, "Carrot" to false, "Leek" to true), rows)
    }

    @Test
    fun aTickAndTheSavingKeepTheExactAmount() = testApplication {
        val db = Database(pickServer())
        val http = pickClient("alice")
        val butter = http.food("Butter")
        db.price("Butter", "250 g")
        db.offer("AH", "AH Butter", "250 g")
        http.pick(http.newRecipe("Cake", 1, "313 | g | butter").id, 1)

        val row = http.row("Butter")
        assertEquals(313.0 to ShoppingPacks(2, "250 g"), row.grams to row.pickUp)
        // 313 g at €10 a kg with 25% off: the saving is of what is used, not of the two packs.
        assertEquals(0.7825, row.saving!!, 1e-9)
        val ticked = http.tick("i${butter.id}").rows().single()
        assertEquals(listOf(313.0, 313.0, row.saving), listOf(ticked.grams, ticked.boughtGrams, ticked.boughtSaving))
    }

    @Test
    fun aRowNoPickNeedsAnyMoreHasNoPacks() = testApplication {
        val db = Database(pickServer())
        val http = pickClient("alice")
        val butter = http.food("Butter")
        db.price("Butter", "250 g")
        val cake = http.newRecipe("Cake", 1, "300 | g | butter")
        http.pick(cake.id, 1)
        http.tick("i${butter.id}")
        answer(http.delete("/api/picks/$PICK_WEEK/${cake.id}"), HttpStatusCode.OK)
        assertNull(http.row("Butter").pickUp)
    }

    private fun Database.price(name: String, pack: String) =
        priceQueries.upsertPrice(name, "AH", "AH $name", pack, 2.5, 10.0, "2026-11-15T00:00:00Z", null, null, null)

    private fun Database.offer(store: String, title: String, size: String, deal: String = "25% korting") =
        offerQueries.insertOffer(store, title, deal, null, null, size, null, PICK_WEEK, "2026-11-22", null, null)

    private suspend fun HttpClient.food(name: String): Ingredient =
        answer(post("/api/ingredients") { setBody(IngredientInput(name)) }, HttpStatusCode.Created).body()

    private fun WeekShopping.rows(): List<ShoppingRow> = groups.flatMap { it.rows }

    private fun WeekShopping.row(name: String): ShoppingRow = rows().single { it.name == name }

    private suspend fun HttpClient.row(name: String): ShoppingRow = list().row(name)

    private companion object {
        /** When the taken product's list was fetched, in epoch seconds. */
        const val LISTED = 1_800_000_000L
    }
}
