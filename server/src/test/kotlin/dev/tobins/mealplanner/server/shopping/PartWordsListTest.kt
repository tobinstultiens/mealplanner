package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.Portion
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.api.RecipeLineInput
import dev.tobins.mealplanner.api.ShoppingMeasure
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.api.UnmappedText
import dev.tobins.mealplanner.recipes.PlainLines
import dev.tobins.mealplanner.server.ServerConfig
import dev.tobins.mealplanner.server.TestTokens
import dev.tobins.mealplanner.server.module
import dev.tobins.mealplanner.server.openDatabase
import dev.tobins.mealplanner.server.recipes.PICK_WEEK
import dev.tobins.mealplanner.server.recipes.answer
import dev.tobins.mealplanner.server.recipes.pick
import dev.tobins.mealplanner.server.recipes.pickClient
import dev.tobins.mealplanner.server.recipes.rounded
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.time.LocalDate
import kotlin.io.path.createTempFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Written lines to their rows on the list (issue 799), with the catalogue a new account starts with: a part named after
 * its food, garlic counted in pieces, a single item's portion, fillets and a lemon and a half.
 */
class PartWordsListTest {
    /** A server with the NEVO foods these lines need; [packs] with a pack of one fillet known for the chicken and the salmon. */
    private fun ApplicationTestBuilder.seededServer(packs: Boolean = false) {
        val header = "\"NEVO-versie/NEVO-version\"|\"Voedingsmiddelgroep\"|\"Food group\"|\"NEVO-code\"|\"Voedingsmiddelnaam/Dutch food name\"|" +
            "\"Engelse naam/Food name\"|\"Synoniem\"|\"Hoeveelheid/Quantity\"|\"ENERCC (kcal)\"|\"PROT (g)\"|\"FAT (g)\"|\"FASAT (g)\"|" +
            "\"CHO (g)\"|\"SUGAR (g)\"|\"FIBT (g)\"|\"NA (mg)\""
        fun food(group: String, code: Int, name: String) = "NEVO-Online 2025 9.0|$group|$group|$code|$name|$name||per 100g|100|10|5|1|5|1|1|100"
        val nevo = listOf(
            header,
            food("Vegetables", 830, "Garlic raw"),
            food("Vegetables", 2739, "Cucumber raw"),
            food("Meat and poultry", 1432, "Bacon raw"),
            food("Vegetables", 9301, "Celery raw"),
            food("Fruits", 158, "Lemon raw"),
            food("Fruits", 9302, "Lime raw"),
            food("Meat and poultry", 1634, "Chicken fillet raw"),
            food("Fish, crustacean and shellfish", 1587, "Salmon raw"),
        ).joinToString("\n")
        val config = ServerConfig(
            port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null,
            nevoFile = createTempFile("nevo", ".csv").toFile().apply { writeText(nevo) },
        )
        val db = openDatabase(config.databaseUrl).second
        if (packs) {
            for ((name, size) in listOf("Chicken fillet" to "170 g", "Salmon" to "150 g", "Celery" to "1 stuk", "Cucumber" to "1 stuk", "Lemon" to "1 stuk")) {
                db.priceQueries.upsertPrice(name, "AH", "AH $name", size, 3.0, 20.0, "2026-11-15T00:00:00Z", null, null, null)
                db.offerQueries.insertOffer("AH", "AH $name", "30% korting", 7.0, 10.0, size, null, PICK_WEEK, "2026-11-22", null, null)
            }
        }
        application { module(config, db, offerSources = emptyList(), priceSource = null, verifier = TestTokens, today = { LocalDate.parse(PICK_WEEK) }) }
    }

    private suspend fun HttpClient.foods(): List<Ingredient> = get("/api/ingredients").body()

    private suspend fun HttpClient.food(name: String): Ingredient = foods().single { it.name == name }

    private suspend fun HttpClient.newFood(input: IngredientInput): Ingredient = post("/api/ingredients") { setBody(input) }.body()

    private suspend fun HttpClient.save(lines: List<RecipeLineInput>): RecipeDetail =
        answer(post("/api/recipes") { setBody(RecipeInput("Soup", 1, instructions = "Cook.", lines = lines)) }, HttpStatusCode.Created).body()

    private suspend fun HttpClient.rowsOf(lines: List<RecipeLineInput>): List<ShoppingRow> {
        pick(save(lines).summary.id, 1)
        // What only seasons (a bay leaf) is a row once it is to buy.
        list().seasonings.forEach { put("/api/shopping/$PICK_WEEK/to-buy/${it.ingredientId}") }
        return list().groups.flatMap { it.rows }
    }

    /** What the row says of its amount, apart from the weight. */
    private fun ShoppingRow.said() = Triple(name, measure, pieces.takeIf { allPieces })

    private fun counted(name: String, amount: Double, unit: String) = Triple(name, ShoppingMeasure(amount, unit), null)

    private fun bare(name: String, pieces: Double) = Triple(name, null, pieces)

    /** The row of [written] as a new account of its own reads it: pasted, or saved from the editor with [food] picked. */
    private fun assertRow(expected: Triple<String, ShoppingMeasure?, Double?>, written: String, food: String? = null, setUp: suspend HttpClient.() -> Unit = {}) =
        testApplication {
            seededServer()
            val http = pickClient("alice")
            http.setUp()
            val id = food?.let { http.food(it).id }
            val lines = PlainLines.read(written).map { it.copy(ingredientId = id) }

            assertEquals(expected, http.rowsOf(lines).single().said(), "$written ${food.orEmpty()}")
        }

    @Test
    fun aPartNamedAfterItsFoodIsSaidAsThatPart() {
        for (written in listOf("2 garlic cloves", "2 garlic cloves, minced", "2 | garlic cloves | minced", "2 | garlic clove |", "2 large garlic cloves")) {
            assertRow(counted("Garlic", 2.0, "clove"), written)
        }
        for (written in listOf("2 garlic cloves", "2 garlic cloves, minced")) assertRow(counted("Garlic", 2.0, "clove"), written, food = "Garlic")
    }

    @Test
    fun celerySticksAreSaidAsSticksWithAndWithoutAFoodPicked() {
        val celery: suspend HttpClient.() -> Unit = { newFood(IngredientInput("Celery", 9301, gramsPerPiece = 500.0)) }
        for (written in listOf("3 celery sticks", "3 | celery sticks |")) assertRow(bare("Celery sticks", 3.0), written, setUp = celery)
        assertRow(counted("Celery", 3.0, "stick"), "3 celery sticks", food = "Celery", setUp = celery)
    }

    /** A line naming a part of [food], of which a pack of one piece is sold at 1 euro. */
    private class Part(val written: String, val food: String, val name: String, val amount: Double, val unit: String, val piece: Double)

    private val parts = listOf(
        Part("3 celery sticks", "Celery", "Celery sticks", 3.0, "stick", 500.0),
        Part("10 cucumber slices", "Cucumber", "Cucumber slices", 10.0, "slice", 350.0),
        Part("4 lemon slices", "Lemon", "Lemon slices", 4.0, "slice", 100.0),
    )

    /** The rows of a recipe of [part], saved with its food when [picked], and of one plain piece of the food when [plain]. */
    private fun partRows(part: Part, picked: Boolean, plain: Boolean, check: (Map<String, ShoppingRow>) -> Unit) = testApplication {
        seededServer(packs = true)
        val http = pickClient("alice")
        if (part.food == "Celery") http.newFood(IngredientInput("Celery", 9301, gramsPerPiece = 500.0))
        val id = http.food(part.food).id
        val lines = PlainLines.read(part.written).map { it.copy(ingredientId = id.takeIf { picked }) }
        if (plain) http.pick(http.save(listOf(RecipeLineInput(1.0, "piece", part.food, id))).summary.id, 1)

        check(http.rowsOf(lines).associateBy { it.name })
    }

    /** A plain piece of the food alone: weighed, packed and priced as one. */
    private fun assertWholeOne(part: Part, row: ShoppingRow) {
        assertEquals(bare(part.food, 1.0), row.said())
        assertEquals(part.piece to 1, row.grams to row.pickUp?.count)
    }

    @Test
    fun aPartOfNoPickedFoodIsARowOfItsOwnAndTheFoodsRowStaysAsItWas() {
        for (part in parts) {
            for (plain in listOf(false, true)) {
                partRows(part, picked = false, plain = plain) { rows ->
                    val own = rows.getValue(part.name)
                    assertEquals(bare(part.name, part.amount), own.said())
                    assertEquals(listOf(null, null, null, null), listOf(own.grams, own.knownGrams, own.pickUp, own.product), part.written)
                    assertEquals(if (plain) 2 else 1, rows.size)
                    if (plain) assertWholeOne(part, rows.getValue(part.food))
                }
            }
        }
    }

    @Test
    fun aPartOfAPickedFoodIsNeverWeighedOrPackedAsWholeOnes() {
        for (part in parts) {
            val written = "${part.amount.toInt()} ${part.written.substringAfterLast(' ')}"
            partRows(part, picked = true, plain = false) { rows ->
                val row = rows.getValue(part.food)
                assertEquals(counted(part.food, part.amount, part.unit), row.said())
                assertEquals(listOf(written), row.otherAmounts)
                assertEquals(listOf(null, null, null, null, null), listOf(row.grams, row.knownGrams, row.pieces, row.pickUp, row.product), part.written)
                assertNull(row.saving)
            }
            // Next to a plain one the row keeps that one's weight and says the parts beside it.
            partRows(part, picked = true, plain = true) { rows ->
                val row = rows.values.single()
                assertNull(row.measure)
                assertEquals(listOf(written), row.otherAmounts)
                assertEquals(listOf(null, part.piece, 1.0, null, null, null), listOf(row.grams, row.knownGrams, row.pieces, row.pickUp, row.product, row.saving), part.written)
            }
        }
    }

    /** The recipe's numbers and the list go by one rule (issue 804), whether the part is the line's unit or in its words. */
    @Test
    fun aPartInTheUnitIsWeighedByTheRecipeAndTheListAlike() {
        val stick = Portion("stick", grams = 40.0)
        val slice = Portion("slice", grams = 5.0)
        data class Case(val written: String, val food: String, val portion: Portion?, val grams: Double?, val measure: ShoppingMeasure, val said: String)
        val cases = listOf("3 | stick | celery", "3 | sticks | celery", "3 sticks celery").flatMap {
            listOf(Case(it, "Celery", null, null, ShoppingMeasure(3.0, "stick"), "3 stick"), Case(it, "Celery", stick, 120.0, ShoppingMeasure(3.0, "stick"), ""))
        } + listOf("10 | slice | cucumber", "10 slices cucumber").flatMap {
            listOf(Case(it, "Cucumber", null, null, ShoppingMeasure(10.0, "slice"), "10 slice"), Case(it, "Cucumber", slice, 50.0, ShoppingMeasure(10.0, "slice"), ""))
        } + listOf(
            Case("4 | wedges | lemon", "Lemon", null, null, ShoppingMeasure(4.0, "wedges", asWritten = true), "4 wedges"),
            Case("3 cloves garlic", "Garlic", null, 12.0, ShoppingMeasure(3.0, "clove"), ""),
        )
        for (case in cases) testApplication {
            seededServer(packs = true)
            val http = pickClient("alice")
            http.newFood(IngredientInput("Celery", 9301, gramsPerPiece = 500.0))
            val food = http.food(case.food)
            case.portion?.let {
                answer(http.put("/api/ingredients/${food.id}") { setBody(IngredientInput(food.name, food.food?.nevoCode, food.gramsPerPiece, portions = listOf(it))) }, HttpStatusCode.OK)
            }

            val recipe = http.save(PlainLines.read(case.written).map { it.copy(ingredientId = food.id) })
            http.pick(recipe.summary.id, 1)
            val row = http.list().groups.flatMap { it.rows }.single()

            assertEquals(case.grams, recipe.ingredients.single().grams, case.toString())
            assertEquals(case.grams ?: 0.0, rounded(recipe.summary.nutrition?.perServing?.kcal), "100 kcal per 100 g")
            assertEquals(case.grams != null, recipe.summary.nutrition?.complete)
            assertEquals(case.grams != null, recipe.summary.cost != null)
            assertEquals(case.grams to case.measure, row.grams to row.measure, case.toString())
            if (case.grams == null) {
                assertEquals(case.said, row.otherAmounts.single().replace("sticks", "stick").replace("slices", "slice"))
                assertEquals(listOf(null, null, null), listOf(row.pieces, row.pickUp, row.saving), case.toString())
            }
            // The texts to link say which part needs a weight, until a portion gives it.
            val unmapped = http.get("/api/mappings/unmapped").body<List<UnmappedText>>()
            val written = if (case.grams == null) listOf(food.id to case.written.split(' ', '|').first { it.isNotEmpty() && !it[0].isDigit() }) else emptyList()
            assertEquals(written, unmapped.map { it.linkedIngredient?.id to it.part }, case.toString())
        }
    }

    @Test
    fun aPartWeighsWhatThePortionOfThatNameOrAPieceThatIsThePartDoes() {
        val celery: suspend HttpClient.() -> Unit = {
            newFood(IngredientInput("Celery", 9301, gramsPerPiece = 500.0, portions = listOf(Portion("stalk", grams = 60.0), Portion("Sticks", grams = 40.0))))
        }
        for ((written, food, grams) in listOf(Triple("3 celery sticks", "Celery", 120.0), Triple("2 bacon slices", "Bacon", 30.0), Triple("2 garlic cloves", "Garlic", 8.0))) {
            testApplication {
                seededServer()
                val http = pickClient("alice")
                if (food == "Celery") http.celery()
                val id = http.food(food).id

                val row = http.rowsOf(PlainLines.read(written).map { it.copy(ingredientId = id) }).single()

                assertEquals(grams to emptyList(), row.grams to row.otherAmounts, written)
            }
        }
    }

    @Test
    fun aFoodNamedByThatWordStaysACountOfItself() {
        for (written in listOf("2 bay leaves", "2 | bay leaves |", "2 bay leaf")) assertRow(bare("Bay leaf", 2.0), written)
        assertRow(bare("Bay leaf", 2.0), "2 bay leaves", food = "Bay leaf")
        assertRow(bare("Bay leaves", 2.0), "2 bay leaves", setUp = { newFood(IngredientInput("Bay leaves")) }, food = "Bay leaves")
    }

    @Test
    fun garlicAddedInTheEditorAsPiecesIsSaidInCloves() {
        for (text in listOf("Garlic", "knoflook")) {
            testApplication {
                seededServer()
                val http = pickClient("alice")
                val garlic = http.food("Garlic")

                val row = http.rowsOf(listOf(RecipeLineInput(5.0, "piece", text, garlic.id))).single()

                assertEquals(counted("Garlic", 5.0, "clove"), row.said())
                assertEquals(20.0, row.grams)
            }
        }
        assertRow(counted("Garlic", 2.0, "clove"), "2 garlic")
    }

    @Test
    fun aBulbOfGarlicStaysACountOfBulbs() {
        assertRow(bare("Knoflook", 2.0), "2 knoflook", food = "Knoflook", setUp = { newFood(IngredientInput("Knoflook", 830, gramsPerPiece = 40.0)) })
        for (written in listOf("1 whole garlic", "1 large garlic", "1 | garlic |")) assertRow(bare("Garlic", 1.0), written)
        for (written in listOf("1 bulb garlic", "1 bol knoflook", "1 large head garlic")) assertRow(bare("Garlic", 1.0), written, food = "Garlic")
    }

    @Test
    fun aLineInTheSingleItemsPortionIsABareCount() {
        for (item in listOf("item", "los stuk")) {
            testApplication {
                seededServer()
                val http = pickClient("alice")
                val soda = http.newFood(IngredientInput("Wrap", portions = listOf(Portion(item, grams = 60.0))))

                val row = http.rowsOf(listOf(RecipeLineInput(2.0, item, "Wrap", soda.id))).single()

                assertEquals(bare("Wrap", 2.0), row.said(), item)
                assertEquals(true to 120.0, row.otherAmounts.isEmpty() to row.grams)
            }
        }
    }

    @Test
    fun filletsOfMeatAndFishAreCountedNextToTheirWeight() {
        for ((food, section, each) in listOf(Triple("Salmon", "Fish", 150.0), Triple("Chicken fillet", "Meat", 170.0))) {
            for ((count, fillet) in listOf(1 to "fillet", 2 to "fillets", 2 to "filets")) {
                for (packs in listOf(false, true)) {
                    testApplication {
                        seededServer(packs)
                        val http = pickClient("alice")
                        val id = http.food(food).id

                        val lines = PlainLines.read("$count | $fillet | ${food.lowercase()}").map { it.copy(ingredientId = id) }
                        val row = http.rowsOf(lines).single()

                        assertEquals(bare(food, count.toDouble()), row.said(), "$count $fillet $food")
                        assertEquals(section to count * each, row.category to row.grams)
                        assertEquals(count.takeIf { packs }, row.pickUp?.count)
                    }
                }
            }
        }
    }

    @Test
    fun theJuiceOfALemonAndAHalfCountsForTheLemon() {
        for (written in listOf("juice of 1½ lemons", "juice of 1 ½ lemons", "sap van 1½ citroen", "zest of 1½ lemons")) {
            assertRow(bare("Lemon", 1.5), written)
            assertRow(bare("Lemon", 1.5), " | | $written")
        }
    }

    @Test
    fun theRecipesNutritionAndCostAreAsBeforeTheList() = testApplication {
        seededServer(packs = true)
        val http = pickClient("alice")
        http.newFood(IngredientInput("Celery", 9301, gramsPerPiece = 500.0))
        val lines = PlainLines.read("2 garlic cloves\n3 celery sticks\njuice of 1½ lemons\n2 bay leaves\n2 | fillets | salmon")
        val garlic = http.food("Garlic").id
        val salmon = http.food("Salmon").id
        val picked = lines.map { line -> line.copy(ingredientId = salmon.takeIf { "salmon" in line.text } ?: garlic.takeIf { "garlic" in line.text }) }
        val before = http.save(picked)

        http.pick(before.summary.id, 1)
        http.list()
        val after: RecipeDetail = answer(http.get("/api/recipes/${before.summary.id}"), HttpStatusCode.OK).body()

        assertEquals(before, after)
        // As before: 2 pieces of garlic of 4 g and 2 fillets of 150 g are counted; the list's reading is not the recipe's.
        assertEquals(308.0, rounded(after.summary.nutrition?.perServing?.kcal))
        assertEquals(6.16, rounded(after.summary.cost?.perServing))
        assertEquals(listOf(true, false, false, true, true), after.ingredients.map { it.ingredientId != null })
    }
}
