package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.Food
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.Portion
import dev.tobins.mealplanner.api.RecipeLineInput
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The amount sheet of a recipe's ingredient, the line typed into the search and a row's own words (issue 639), without drawing them. */
class IngredientAmountTest {
    private fun food(code: Int, en: String, nl: String, kcal: Double, protein: Double, basis: FoodBasis = FoodBasis.PER_100_G) =
        Food(code, nl, en, null, "g", basis, Nutrition(kcal, protein, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0))

    private val chicken = Ingredient(
        1, "Chicken thigh fillet", food(1, "Chicken thigh raw", "Kipdijfilet rauw", 180.0, 18.0), null, null, null, null, false,
        portions = listOf(Portion("fillet", grams = 150.0), Portion("pack", grams = 700.0)),
    )
    private val milk = Ingredient(
        2, "Coconut milk", food(2, "Coconut milk", "Kokosmelk", 200.0, 2.0, FoodBasis.PER_100_ML), null, null, null, null, false,
        portions = listOf(Portion("can", ml = 400.0)),
    )
    private val oil = Ingredient(3, "Olive oil", food(3, "Olive oil", "Olijfolie", 900.0, 0.0), null, 0.9, null, null, false)
    private val lemon = Ingredient(4, "Lemon", food(4, "Lemon", "Citroen", 30.0, 1.0), 100.0, null, null, null, false)
    private val catalogue = listOf(chicken, milk, oil, lemon)
    private val byId = catalogue.associateBy { it.id }

    /** A tablespoon, as the unit table has it. */
    private val TBSP_ML = 14.7868

    private fun adding(food: Ingredient, line: RecipeLineInput? = null) = IngredientAmount.adding(Found.Mine(food), catalogue, line)

    @Test
    fun aFoodPickedStartsInTheAmountItStartsInAndLessAndMoreStepAsTheDesignDoes() {
        // Never used: 100 g, as a picked food starts ([startingAmount]).
        var sheet = adding(chicken)
        assertEquals(listOf("100", "g", "Chicken thigh fillet"), listOf(sheet.row.amount, sheet.row.unit, sheet.row.text))
        sheet = sheet.more()
        assertEquals("150", sheet.row.amount, "50 from 100 on")
        sheet = sheet.less().less()
        assertEquals("50", sheet.row.amount)
        sheet = sheet.less()
        assertEquals("40", sheet.row.amount, "10 below 100")
        repeat(6) { sheet = sheet.less() }
        assertEquals("5", sheet.row.amount, "never below 5")
        sheet = sheet.typing("17a5")
        assertEquals("175", sheet.row.amount, "typed, digits only")
        assertTrue(sheet.ready)
        assertFalse(sheet.typing("").ready, "no amount, nothing to add")
    }

    @Test
    fun theChipsAre100GAndThePortionsAsWhatTheyWeighAndSetTheAmountInGrams() {
        var sheet = adding(chicken)
        val chips = sheet.chips
        assertEquals(listOf(100.0, 150.0, 700.0), chips.map { it.amount })
        assertEquals(listOf("g", "fillet", "pack"), chips.map { it.name })
        assertTrue(sheet.isChosen(chips[0]))

        sheet = sheet.choosing(chips[2])
        assertEquals(listOf("700", "g"), listOf(sheet.row.amount, sheet.row.unit))
        assertTrue(sheet.isChosen(chips[2]))
        assertEquals(1260.0, sheet.adds()!!.kcal, 1e-9)
        assertEquals(126.0, sheet.adds()!!.proteinG, 1e-9)

        // A drink counts in millilitres, its can as what it holds.
        val drink = adding(milk)
        assertEquals("ml", drink.baseUnit)
        assertEquals(listOf("100 ml", "can 400.0"), drink.chips.map { if (it.count != null) "${it.amount.toInt()} ${it.unit}" else "${it.name} ${it.amount}" })
    }

    @Test
    fun aRowWithAUnitOfItsOwnOpensAndCountsInItAndGramsCanBeChosenAndItsUnitAgain() {
        val row = DraftRow(7, "2", "tbsp", "olive oil", oil.id, null)
        var sheet = IngredientAmount.changing(row, oil)
        assertEquals(listOf("2", "tbsp"), listOf(sheet.row.amount, sheet.row.unit))
        // 2 tbsp is 29.6 ml, 26.6 g of oil: 240 kcal.
        assertEquals(2 * TBSP_ML * 0.9 * 9, sheet.adds()!!.kcal, 1e-6)
        val own = sheet.chips.single { it.ownUnit }
        assertEquals(2 * TBSP_ML * 0.9, own.weight!!, 1e-6)
        assertTrue(sheet.isChosen(own))

        sheet = sheet.more()
        assertEquals(listOf("3", "tbsp"), listOf(sheet.row.amount, sheet.row.unit), "a unit of its own steps by one")
        sheet = sheet.less().less().less()
        assertEquals("0.5", sheet.row.amount, "by a half from one down")

        sheet = sheet.choosing(sheet.chips.first())
        assertEquals(listOf("100", "g"), listOf(sheet.row.amount, sheet.row.unit))
        assertEquals(900.0, sheet.adds()!!.kcal, 1e-9)
        sheet = sheet.choosing(own)
        assertEquals(listOf("2", "tbsp"), listOf(sheet.row.amount, sheet.row.unit), "back to the unit it opened in")
    }

    @Test
    fun aFoodCountedInPiecesHasAChipOfAPiecesWeight() {
        val sheet = adding(lemon)
        // A piece's weight is known: it starts as one piece, which is the row's own unit.
        assertEquals(listOf("1", PIECE), listOf(sheet.row.amount, sheet.row.unit))
        assertEquals(listOf(100.0, 1.0), sheet.chips.map { it.amount })
        assertTrue(sheet.chips[1].ownUnit)
        assertEquals(100.0, sheet.chips[1].weight)

        val inGrams = adding(lemon, RecipeLineInput(50.0, "g", "lemon"))
        assertEquals(listOf(100.0, 100.0), inGrams.chips.map { it.amount }, "100 g, then a piece of 100 g")
        assertEquals(PIECE, inGrams.chips[1].name)

        // A unit of the site that is a piece by another word: its own chip, and no second one of a piece.
        val inLemons = IngredientAmount.changing(DraftRow(5, "1", "lemon", "juiced", lemon.id, null), lemon)
        assertEquals(listOf("g", "lemon"), inLemons.chips.map { it.name })
    }

    @Test
    fun whatOneServingBecomesCountsTheRowInPlaceOfTheOneItWasOrBesideTheOthers() {
        val draft = RecipeDraft(servings = "2").adding(DraftRow(0, "700", "g", "chicken", chicken.id, null))
        // 700 g of chicken: 1260 kcal, 630 a serving.
        val added = adding(milk, RecipeLineInput(200.0, "ml", "coconut milk"))
        assertEquals((1260.0 + 400) / 2, added.servingAfter(draft, byId).kcal, 1e-9)

        val changed = IngredientAmount.changing(draft.rows.single(), chicken).typing("350")
        assertEquals(630.0 / 2, changed.servingAfter(draft, byId).kcal, 1e-9)
    }

    @Test
    fun aNevoFoodIsCountedByAndNamedAsAddingItWouldMakeIt() {
        val rice = food(500, "Rice white raw", "Rijst wit rauw", 350.0, 7.0)
        val sheet = IngredientAmount.adding(Found.NewFood(rice), catalogue, RecipeLineInput(150.0, "g", "rijst"))
        assertEquals(rice, sheet.newFood)
        assertEquals("Rice white raw", sheet.food.name)
        assertEquals("rijst", sheet.row.text)
        assertEquals(525.0, sheet.adds()!!.kcal, 1e-9)
    }

    @Test
    fun anotherFoodKeepsTheAmountWhereItCountsAndElseWhatItWeighed() {
        // 300 g of chicken given to the coconut milk: 300 of its unit, ml, would not be grams; the weight carries over as is.
        val chickenRow = DraftRow(3, "300", "g", "chicken thighs", chicken.id, "Stew")
        val toLemon = IngredientAmount.changing(chickenRow, chicken).withFood(Found.Mine(lemon), catalogue)
        assertEquals(listOf("300", "g", "Lemon", lemon.id, "Stew"), toLemon.row.let { listOf(it.amount, it.unit, it.text, it.ingredientId, it.group) })
        assertTrue(toLemon.changing)
        assertEquals(3, toLemon.row.key)

        // "1 lemon" given to the olive oil: a lemon is no unit of oil, so what it weighed, 100 g.
        val lemonRow = DraftRow(5, "1", "lemon", "juiced", lemon.id, null)
        val toOil = IngredientAmount.changing(lemonRow, lemon).withFood(Found.Mine(oil), catalogue)
        assertEquals(listOf("100", "g", "Olive oil"), toOil.row.let { listOf(it.amount, it.unit, it.text) })
        assertEquals(900.0, toOil.adds()!!.kcal, 1e-9)
        assertEquals(listOf("g"), toOil.chips.map { it.name }, "no chip of the lemon's unit any more")

        // A row named after its food is named after the new one.
        val named = DraftRow(6, "150", "g", "Lemon", lemon.id, null)
        val toChicken = IngredientAmount.changing(named, lemon).withFood(Found.Mine(chicken), catalogue)
        assertEquals(listOf("150", "g", "Chicken thigh fillet"), toChicken.row.let { listOf(it.amount, it.unit, it.text) })
    }

    /** Issue 657: the recipe's own words of a row, in a field of its sheet. */
    @Test
    fun aRowsOwnWordsAreTypedInItsSheetAndEmptiedReadAsTheFoodsName() {
        val juiced = IngredientAmount.changing(DraftRow(5, "200", "g", "lemon, juiced", lemon.id, null), lemon)
        assertEquals("lemon, juiced", juiced.shownWords)
        val zest = juiced.naming("zest only ")
        assertEquals("zest only ", zest.shownWords, "as typed")
        assertEquals("zest only", zest.row.text)
        val emptied = zest.naming("")
        assertEquals("", emptied.shownWords)
        assertEquals("Lemon", emptied.row.text, "emptied, the food's name")

        // A row named after its food: the field is empty, with the name as its hint; typing the name does not empty it.
        val named = IngredientAmount.changing(DraftRow(6, "150", "g", "Lemon", lemon.id, null), lemon)
        assertEquals("", named.shownWords)
        assertEquals("Lemon", named.naming("Lemon").shownWords)
    }

    @Test
    fun wordsTypedStayWithTheOwnUnitAndAnotherFoodClearsThemAndSoDoesAnEmptiedRow() {
        val row = DraftRow(5, "1", "lemon", "juiced", lemon.id, null)
        val typed = IngredientAmount.changing(row, lemon).naming("squeezed")
        val toOil = typed.withFood(Found.Mine(oil), catalogue)
        assertEquals(listOf("Olive oil", ""), listOf(toOil.row.text, toOil.shownWords), "issue 701: the words typed for the old food go")

        // Grams chosen, then the row's own unit again: the words typed stay.
        val back = typed.choosing(typed.chips.first()).let { it.choosing(it.chips.single { chip -> chip.ownUnit }) }
        assertEquals(listOf("1", "lemon", "squeezed"), back.row.let { listOf(it.amount, it.unit, it.text) })

        val emptied = typed.naming(" ").withFood(Found.Mine(chicken), catalogue)
        assertEquals(listOf("Chicken thigh fillet", ""), listOf(emptied.row.text, emptied.shownWords))
    }

    @Test
    fun onARowWhoseUnitNamesItsFoodTheFieldIsTheRowsTextWhateverUnitIsChosenAfter() {
        val row = IngredientAmount.changing(DraftRow(5, "1", "lemon", "juiced", lemon.id, null), lemon)
        fun IngredientAmount.grams() = choosing(chips.first { it.name == "g" })

        // Typed, then 100 g: the row is what the field shows, not "lemon, squeezed".
        val squeezed = row.naming("squeezed").grams()
        assertEquals(listOf("100", "g", "squeezed", "squeezed"), listOf(squeezed.row.amount, squeezed.row.unit, squeezed.row.text, squeezed.shownWords))

        // Emptied, then 100 g: the food's name, not "lemon, Lemon".
        val emptied = row.naming("").grams()
        assertEquals(listOf("Lemon", ""), listOf(emptied.row.text, emptied.shownWords))

        // Emptied in the row's own unit, which names the food already: saved as "1 lemon", not "1 lemon Lemon".
        val inLemons = row.naming("")
        assertEquals("", inLemons.row.text)
        assertEquals(RecipeLineInput(1.0, "lemon", "", lemon.id, null), inLemons.row.input())
        assertEquals("lemon", inLemons.row.label(lemon))
        assertNull(inLemons.row.ownWords(lemon), "nothing more than the food under its name")

        // Typed, 100 g, the own unit again: the field and the row agree at every step; another food then clears both.
        var sheet = row.naming("zest only")
        for (step in listOf<(IngredientAmount) -> IngredientAmount>({ it.grams() }, { it.choosing(it.chips.single { chip -> chip.ownUnit }) })) {
            sheet = step(sheet)
            assertEquals(listOf("zest only", "zest only"), listOf(sheet.row.text, sheet.shownWords))
        }
        sheet = sheet.withFood(Found.Mine(oil), catalogue).more()
        assertEquals(listOf("Olive oil", ""), listOf(sheet.row.text, sheet.shownWords))
        assertEquals(oil.id, sheet.row.ingredientId)
    }

    @Test
    fun theOldFoodsNameTypedGoesWithAnotherFoodAndAFieldLeftAloneFollowsIt() {
        val named = DraftRow(6, "150", "g", "Lemon", lemon.id, null)
        val typed = IngredientAmount.changing(named, lemon).naming("Lemon").withFood(Found.Mine(chicken), catalogue)
        assertEquals(listOf("Chicken thigh fillet", ""), listOf(typed.row.text, typed.shownWords))

        val untouched = IngredientAmount.changing(named, lemon).withFood(Found.Mine(chicken), catalogue)
        assertEquals(listOf("Chicken thigh fillet", ""), listOf(untouched.row.text, untouched.shownWords))
    }

    /** Issue 701. */
    @Test
    fun anotherFoodClearsTheRowsWordsAndTheSameFoodAgainKeepsThem() {
        val own = IngredientAmount.changing(DraftRow(5, "200", "g", "lemon, juiced", lemon.id, null), lemon)
        val typed = own.naming("zest only")
        for (sheet in listOf(own, typed)) {
            val toOil = sheet.withFood(Found.Mine(oil), catalogue)
            assertEquals(listOf("Olive oil", ""), listOf(toOil.row.text, toOil.shownWords))
        }
        for (sheet in listOf(own, typed)) {
            val same = sheet.withFood(Found.Mine(lemon), catalogue)
            assertEquals(listOf(sheet.row.text, sheet.shownWords), listOf(same.row.text, same.shownWords), "nothing changed")
        }
        // The amount changed keeps the words.
        assertEquals("lemon, juiced", own.more().row.text)
    }

    @Test
    fun aRowsGroupIsChangedInItsSheet() {
        val sheet = IngredientAmount.changing(DraftRow(1, "100", "g", "chicken", chicken.id, "Stew"), chicken)
        assertEquals("To serve", sheet.inGroup("To serve").row.group)
        assertNull(sheet.inGroup(null).row.group)
    }

    @Test
    fun anAmountAndAFoodTypedIntoTheSearchAreReadAsAPastedLine() {
        assertEquals(RecipeLineInput(400.0, "ml", "coconut milk"), typedLine("400 ml coconut milk"))
        assertEquals(RecipeLineInput(2.0, "tbsp", "olijfolie"), typedLine("2 el olijfolie"))
        assertNull(typedLine("coconut milk"), "no amount: a search")
        assertNull(typedLine("400 ml"), "no food")
        assertEquals("coconut milk", searchWords("400 ml coconut milk"))
        assertEquals("chick", searchWords("chick"))
    }

    @Test
    fun theRecipesOwnWordsShowWhenTheySayMoreThanTheFood() {
        fun row(text: String, unit: String? = "g") = DraftRow(0, "1", unit, text, null, null)
        assertNull(row("coconut milk", "ml").ownWords(milk))
        assertNull(row("kipdijfilet").ownWords(chicken), "the NEVO food's Dutch name")
        assertNull(row("lemons", PIECE).ownWords(lemon), "a plural")
        assertEquals("lemon, juiced", row("lemon, juiced", PIECE).ownWords(lemon))
        assertEquals("free-range chicken thigh", row("free-range chicken thigh").ownWords(chicken))
    }
}
