package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.RecipeLineInput
import dev.tobins.mealplanner.api.ShoppingMeasure
import dev.tobins.mealplanner.recipes.HugoRecipeParser
import dev.tobins.mealplanner.recipes.IngredientLine
import dev.tobins.mealplanner.recipes.PlainLines
import dev.tobins.mealplanner.recipes.toIngredientLine
import dev.tobins.mealplanner.server.ingredients.Catalogue
import dev.tobins.mealplanner.server.recipes.RecipeLines
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OtherWordsTest {
    private val parser = HugoRecipeParser()

    private fun line(item: String, amount: Double? = null, unit: String = ""): IngredientLine =
        checkNotNull(parser.line(amount, unit, item, null))

    private fun read(item: String, amount: Double? = null, unit: String = "") = otherWords(line(item, amount, unit))

    private fun food(id: Long, name: String) = Ingredient(id, name, null, null, null, null, null, isStaple = false)

    @Test
    fun theJuiceAndZestOfANumberOfFoodsAreThatManyOfThem() {
        val juice = setOf(FoodPart.JUICE)
        assertEquals(OtherWords("lime", 1.0, parts = juice), read("juice of 1 lime"))
        assertEquals(OtherWords("lemon", 0.25, parts = juice), read("juice from 1/4 lemon"))
        assertEquals(OtherWords("orange", 1.0, parts = setOf(FoodPart.ZEST)), read("zest of 1 orange"))
        assertEquals(OtherWords("lime", 1.0, parts = setOf(FoodPart.JUICE, FoodPart.ZEST)), read("juice and zest of 1 lime"))
        assertEquals(OtherWords("limoen", 1.0, parts = juice), read("sap van 1 limoen"))
        assertEquals(OtherWords("citroen", 0.5, parts = setOf(FoodPart.ZEST)), read("geraspte schil van een halve citroen"))
        assertEquals(OtherWords("lemon", 0.5, parts = juice), read("Freshly squeezed juice of half a lemon (about 2 tbsp), strained"))
    }

    @Test
    fun whitesAndYolksAreThoseOfEggs() {
        val white = setOf(FoodPart.WHITE)
        assertEquals(OtherWords("egg", 1.0, parts = white), read("egg white of 1 egg"))
        assertEquals(OtherWords("ei", 1.0, parts = white), read("eiwit van 1 ei"))
        assertEquals(OtherWords("eieren", 2.0, parts = setOf(FoodPart.YOLK)), read("dooiers van 2 eieren"))
        assertEquals(OtherWords("egg", 2.0, parts = white, named = "egg whites"), read("egg whites", 2.0))
    }

    @Test
    fun aPieceOrABunchOfAFoodIsThatMuchOfIt() {
        assertEquals(OtherWords("ginger", 1.0, "knob"), read("1-inch knob of ginger, crushed"))
        assertEquals(OtherWords("ginger", 0.25, "piece"), read("1/4 thumb-size piece of ginger"))
        assertEquals(OtherWords("ginger", 1.0, "piece"), read("4 cm piece ginger"))
        assertEquals(OtherWords("gember", 1.0, "piece"), read("stukje gember"))
        val whites = OtherWords("scallion", 1.0, "bunch", setOf(FoodPart.WHITE), named = "scallion whites")
        assertEquals(whites, read("1 bunch scallion whites"))
        assertEquals(whites, read("scallion whites", 1.0, "bunch"))
    }

    @Test
    fun aLineOfTwoFoodsIsReadAsNeither() {
        listOf(
            "juice of 1 lime or lemon", "sap van 1 limoen of citroen", "juice of 1 lime and 1 lemon", "juice of 1 lime/lemon",
            "juice of 1 lime (or lemon)", "juice of 1 lime, and zest of 1 orange", "1 bunch parsley and chives",
        ).forEach { assertNull(read(it), it) }
    }

    @Test
    fun whatNamesNoNumberOfFoodsIsLeftAlone() {
        assertNull(read("juice of 1 lime", 2.0), "two amounts")
        assertNull(read("juice of lime", 2.0, "tbsp"), "a volume is no number of limes")
        assertNull(read("egg whites", 100.0, "ml"))
        assertNull(read("egg whites", 1.0, "can"))
        assertNull(read("squeeze of lemon juice"))
        assertNull(read("orange juice", 1.0))
        assertNull(read("white wine"))
    }

    @Test
    fun aFoodNamedWithSuchAWordGoesFirst() {
        // "lime juice" and "orange zest" name foods of their own, which the catalogue finds; they are no part of one here.
        assertNull(read("lime juice"))
        assertNull(read("orange zest"))
        val named = food(1, "Scallion whites")
        val found = withOtherWords(listOf(line("1 bunch scallion whites") to null)) { asked ->
            named.takeIf { Catalogue.singular(asked.item) == Catalogue.singular("scallion whites") }
        }.single()
        assertEquals(named to 1.0, found.second to found.first.amount)
    }

    /** The foods the written lines name, in English and Dutch. */
    private val kitchen = listOf("lime", "lemon", "orange", "egg", "ginger", "scallion", "limoen", "citroen", "sinaasappel", "ei", "gember", "prei", "lente-ui")
        .mapIndexed { index, name -> food(index.toLong(), name) }

    private fun find(line: IngredientLine): Ingredient? =
        kitchen.firstOrNull { it.name == Catalogue.singular(IngredientLine.coreText(line.ingredientText)) }

    /** [written] as a paste of it saves it: a number at its start in the amount's field, with a unit or as pieces. */
    private fun pasted(written: String) = checkNotNull(PlainLines.read(written).single().toIngredientLine())

    /** [written] as the editor saves a row with all of it in the text. */
    private fun typed(written: String) = checkNotNull(RecipeLineInput(text = written).toIngredientLine())

    /** What a row says of its need, as far as its words go by it (issue 793). */
    private data class Said(
        val food: String,
        val pieces: Double,
        val otherAmounts: List<String> = emptyList(),
        /** Whether the row is its count alone ("Lime, 2"). */
        val allPieces: Boolean = true,
        val measure: ShoppingMeasure? = null,
    )

    private fun said(need: ShoppingNeed) = Said(need.name, need.pieces, need.otherAmounts, need.allPieces, need.measure)

    /** The needs of one recipe per list of [recipes]. */
    private fun needs(vararg recipes: List<IngredientLine>) = shoppingNeeds(
        recipes.indices.map { PlannedRecipe(it.toLong(), "R$it", 1.0) },
        recipes.indices.associate { i -> i.toLong() to RecipeLines(1, recipes[i].map { it to find(it) }) },
        emptyMap(),
        ::find,
    ).needs

    private fun rows(lines: List<IngredientLine>) = needs(lines).map(::said)

    private fun whole(food: String, amount: Double) = Said(food, amount)

    /** A knob or a bunch is said by its word; a piece counts as a bare one, as "1 piece" of a food does. */
    private fun part(food: String, amount: Double, measure: String) = Said(
        food,
        amount,
        listOf("1 $measure"),
        allPieces = measure == "piece",
        measure = if (measure == "piece") null else ShoppingMeasure(amount, measure),
    )

    @Test
    fun aWrittenLineCountsForItsFoodPastedAndTyped() {
        val expected = mapOf(
            "juice of 1 lime" to whole("lime", 1.0),
            "juice from 1/4 lemon" to whole("lemon", 0.25),
            "juice of half a lemon" to whole("lemon", 0.5),
            "juice of 1/2 a lemon" to whole("lemon", 0.5),
            "juice of ½ a lemon" to whole("lemon", 0.5),
            "zest of 1 orange" to whole("orange", 1.0),
            "egg white of 1 egg" to whole("egg", 1.0),
            "2 egg whites" to whole("egg", 2.0),
            "1-inch knob of ginger" to part("ginger", 1.0, "knob"),
            "1 inch knob of ginger" to part("ginger", 1.0, "knob"),
            "1 thumb-sized piece of ginger" to part("ginger", 1.0, "piece"),
            "1/4 thumb-size piece of ginger" to part("ginger", 0.25, "piece"),
            "4 cm piece ginger" to part("ginger", 1.0, "piece"),
            "4cm piece ginger" to part("ginger", 1.0, "piece"),
            "1 bunch scallion whites" to part("scallion", 1.0, "bunch"),
            "sap van 1 limoen" to whole("limoen", 1.0),
            "sap van 1/4 citroen" to whole("citroen", 0.25),
            "rasp van 1 sinaasappel" to whole("sinaasappel", 1.0),
            "eiwit van 1 ei" to whole("ei", 1.0),
            "wit van 1 prei" to whole("prei", 1.0),
            "1 bosje lente-ui" to part("lente-ui", 1.0, "bunch"),
            "1 stukje gember" to part("gember", 1.0, "piece"),
            "4 cm stukje gember" to part("gember", 1.0, "piece"),
        )
        for ((written, row) in expected) {
            assertEquals(listOf(row), rows(listOf(pasted(written))), "pasted: $written")
            assertEquals(listOf(row), rows(listOf(typed(written))), "typed: $written")
        }
    }

    @Test
    fun aReadLineAndAPlainLimeOfAnotherRecipeAreACountOfLimes() {
        listOf(pasted("1 lime"), checkNotNull(parser.line(1.0, "lime", "", null))).forEach { plain ->
            val need = needs(listOf(pasted("juice of 1 lime")), listOf(plain)).single()

            assertEquals(2.0 to true, need.pieces to need.allPieces)
            assertNull(need.measure)
        }
    }

    @Test
    fun aKnobAndABunchNextToAPlainOneAreNoBareCount() {
        val need = needs(listOf(typed("1-inch knob of ginger")), listOf(checkNotNull(parser.line(1.0, "ginger", "", null)))).single()

        assertEquals(false to null, need.allPieces to need.measure)
        assertEquals(listOf("1 knob"), need.otherAmounts)
    }

    @Test
    fun countedWhitesAndTheYolksOfEggsAreTheSameEggs() {
        assertEquals(listOf(whole("egg", 2.0)), rows(listOf(pasted("2 egg whites"), pasted("egg yolk of 2 eggs"))))
    }

    @Test
    fun partsOfOneFoodInARecipeComeFromTheSameOnes() {
        val lime = food(1, "Lime")
        val plain = line("", 1.0, "lime") to lime
        val lines = listOf("juice of 1 lime", "juice of 1 lime", "zest of 1 lime", "juice of 1 kumquat").map { line(it) to null }
        val read = withOtherWords(lines + plain) { asked -> lime.takeIf { asked.item == "lime" } }

        // The line of no known food and the plain lime stay; of the parts, the two juices need most.
        assertEquals(listOf(lines.last().first to null, plain), read.dropLast(1))
        assertEquals(lime to 2.0, read.last().let { it.second to it.first.amount })
        val need = shoppingNeeds(listOf(PlannedRecipe(1, "Salsa", 1.0)), mapOf(1L to RecipeLines(1, read)), emptyMap(), { asked -> lime.takeIf { asked.ingredientText == "lime" } })
            .needs.single { it.ingredient == lime }
        assertEquals(3.0 to true, need.pieces to need.allPieces)
    }
}
