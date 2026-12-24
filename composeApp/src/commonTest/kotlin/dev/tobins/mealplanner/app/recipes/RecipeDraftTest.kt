package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.Food
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.LabelNutrition
import dev.tobins.mealplanner.api.MappedLine
import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.Portion
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeKind
import dev.tobins.mealplanner.api.RecipeLineInput
import dev.tobins.mealplanner.api.RecipeSource
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.app.Language
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.recipes.HugoRecipeParser
import dev.tobins.mealplanner.recipes.PlainLines
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RecipeDraftTest {
    private fun food(code: Int, en: String, nl: String, kcal: Double, protein: Double, basis: FoodBasis = FoodBasis.PER_100_G) =
        Food(code, nl, en, null, "g", basis, Nutrition(kcal, protein, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0))

    private val chicken = Ingredient(1, "Chicken thigh fillet", food(1, "Chicken thigh raw", "Kipdijfilet rauw", 180.0, 18.0), 110.0, null, null, null, false)
    private val milk = Ingredient(2, "Coconut milk", food(2, "Coconut milk", "Kokosmelk", 200.0, 2.0, FoodBasis.PER_100_ML), null, null, null, null, false)
    private val oil = Ingredient(3, "Olive oil", food(3, "Olive oil", "Olijfolie", 884.0, 0.0), null, 0.91, null, null, false)
    private val lemon = Ingredient(4, "Lemon", food(4, "Lemon", "Citroen", 30.0, 1.0), 100.0, null, null, null, false)
    private val catalogue = listOf(chicken, milk, oil, lemon)

    /** A recipe of the cooking site as the server gives it: lines without an ingredient of their own, each with the one it means. */
    private val stew = RecipeDetail(
        RecipeSummary(
            9, "Stew", "dinner", listOf("winter", "slow"), 4, RecipeSource.COOKING_SITE, RecipeKind.MEAL, plannable = true,
            mealSlots = listOf(MealSlot.LUNCH, MealSlot.DINNER),
        ),
        HugoRecipeParser().parse("x.md", "```ingredients\n# Stew\n700 | g | chicken thighs\n1/3 | l | coconut milk\n1 | lemon | juiced\n# To serve\n| | salt to taste\n```")
            .ingredients.zip(listOf(chicken, milk, lemon, null)).map { (line, meant) -> MappedLine(line, meant?.id, meant?.name, null) },
        "Brown the chicken.\n\n1. Stew it.",
        problems = listOf("Unreadable ingredient line: 1-2 | el | olie"),
    )

    @Test
    fun aRecipeOpenedAndSavedAsItWasIsTheSameRecipe() {
        val draft = stew.toDraft()
        val input = draft.input()
        assertEquals(stew.ingredients.map { RecipeLineInput(it.line.amount, it.line.unit, it.line.item, null, it.line.group) }, input.lines)
        assertEquals(listOf("Stew", "winter", "slow", "Brown the chicken.\n\n1. Stew it.", 4), listOf(input.title) + input.tags + listOf(input.instructions, input.servings))
        assertEquals(listOf(MealSlot.LUNCH, MealSlot.DINNER), input.mealSlots)
        assertEquals(listOf("1-2 | el | olie"), draft.unread)
        // A third of a litre shows as 0.33 and still goes back as a third.
        assertEquals("0.33", draft.rows[1].amount)
        assertEquals(1.0 / 3, input.lines!![1].amount)
    }

    @Test
    fun aChangedRowIsSavedWithTheIngredientItShowsAndTheOthersAsTheyWere() {
        val draft = stew.toDraft().let { it.changing(it.rows[0].key) { row -> row.copy(amount = "800") } }
        assertEquals(
            listOf(RecipeLineInput(800.0, "g", "chicken thighs", chicken.id, "Stew"), RecipeLineInput(1.0 / 3, "l", "coconut milk", null, "Stew")),
            draft.input().lines!!.take(2),
        )
        // Changed back, it is as it was again.
        val back = draft.changing(draft.rows[0].key) { it.copy(amount = "700") }
        assertEquals(stew.toDraft().input(), back.input())
    }

    /**
     * [line] typed into the field under the rows, as the editor makes a row of it ([RecipeEditorState.paste]: read as a plain
     * line, then the ingredient the server read in it), meaning [ingredient].
     */
    private fun RecipeDraft.typing(line: String, ingredient: Ingredient?) = pasting(PlainLines.read(line), listOf(ingredient?.id))

    @Test
    fun eachTypedLineIsARowWithItsOwnKeyUnderTheHeadingRowsAreAddedTo() {
        val draft = RecipeDraft().startingGroup("Sauce").typing("1 chicken thigh fillet", chicken).typing("100 ml coconut milk", milk).typing("2 tbsp olive oil", oil)
        assertEquals(
            listOf(RecipeLineInput(1.0, PIECE, "chicken thigh fillet", 1, "Sauce"), RecipeLineInput(100.0, "ml", "coconut milk", 2, "Sauce"), RecipeLineInput(2.0, "tbsp", "olive oil", 3, "Sauce")),
            draft.rows.map { it.input() },
        )
        assertEquals(listOf(0L, 1L, 2L), draft.rows.map { it.key })
    }

    @Test
    fun aRowOffersTheUnitsItsIngredientHasAndTheOneItIsIn() {
        assertEquals(listOf("g", "ml", PIECE), unitChoices(chicken.copy(gramsPerMl = 1.03), null))
        assertEquals(listOf("g", "ml"), unitChoices(milk, null))
        assertEquals(listOf("g", "ml", "tbsp"), unitChoices(oil, "tbsp"))
        assertEquals(listOf("g", PIECE, "lemon"), unitChoices(lemon, "lemon"))
    }

    @Test
    fun aPickedIngredientStartsInTheUnitLastSavedForItWhenItStillHasThatUnit() {
        val row = ::startingAmount
        assertEquals(100.0 to "g", row(chicken.copy(lastUnit = "g")))
        assertEquals(1.0 to PIECE, row(chicken.copy(lastUnit = PIECE)))
        assertEquals(100.0 to "ml", row(oil.copy(lastUnit = "ml")))
        // A unit the ingredient has lost, or one it never had, is as no history: pieces with a weight per piece, else grams.
        assertEquals(1.0 to PIECE, row(chicken.copy(lastUnit = "ml")))
        assertEquals(100.0 to "g", row(oil.copy(lastUnit = PIECE)))
        assertEquals(100.0 to "g", row(oil.copy(lastUnit = "tbsp")))
    }

    /** A product with the values of its label and two portions (issue 351). */
    private val bar = Ingredient(
        6, "Protein bar", null, null, null, null, null, false,
        label = LabelNutrition(FoodBasis.PER_100_G, Nutrition(400.0, 30.0, null, null, null, null, null, null)),
        portions = listOf(Portion("bar", grams = 45.0), Portion("half", grams = 22.5)),
    )

    @Test
    fun aProductsPortionsAreUnitsOfItsRowAfterTheOthers() {
        assertEquals(listOf("g", "bar", "half"), unitChoices(bar, "g"))
        assertEquals(listOf("g", "bar", "half"), unitChoices(bar, "Bar"), "the row's unit is the portion, in any case")
        assertEquals(listOf("g", PIECE, "bar", "half"), unitChoices(bar.copy(gramsPerPiece = 45.0), null))
        val drink = bar.copy(label = bar.label!!.copy(basis = FoodBasis.PER_100_ML))
        assertEquals(listOf("g", "ml", "bar", "half"), unitChoices(drink, null), "a drink's label is counted per volume")
        // One removed since is not offered, not even to the row in it, which says the portion is gone.
        assertEquals(listOf("g", "half"), unitChoices(bar.copy(portions = bar.portions.drop(1), removedPortions = listOf("bar")), "bar"))
        assertEquals(listOf("g", "half"), unitChoices(bar.copy(portions = bar.portions.drop(1), removedPortions = listOf("bar")), "BAR"))
    }

    @Test
    fun aProductStartsInThePortionLastSavedForItWhileItHasIt() {
        val row = ::startingAmount
        assertEquals(1.0 to "half", row(bar.copy(lastUnit = "half")))
        assertEquals(1.0 to "bar", row(bar.copy(lastUnit = "BAR")))
        assertEquals(100.0 to "g", row(bar.copy(lastUnit = "scoop")), "a portion that is gone is as no history")
        assertEquals(100.0 to "g", row(bar))
    }

    @Test
    fun aRowInAPortionCountsItsWeightAndOneWhosePortionIsGoneIsNotCounted() {
        val draft = RecipeDraft().typing("100 g protein bar", bar).let { it.changing(0) { row -> row.inUnit("bar", bar) } }.changing(0) { it.copy(amount = "2") }
        assertEquals(RowCount.COUNTED, draft.rows.single().count(bar))
        assertEquals(listOf(360.0, 27.0), draft.nutrition(mapOf(bar.id to bar))!!.perServing.let { listOf(it.kcal, it.proteinG) })
        assertEquals("2.222", RecipeDraft().typing("100 g protein bar", bar).rows.single().inUnit("bar", bar).amount, "100 g is 2.222 bars, to a thousandth")
        val gone = bar.copy(portions = emptyList(), removedPortions = listOf("bar"), gramsPerPiece = 40.0)
        assertEquals(RowCount.PORTION_GONE, draft.rows.single().count(gone))
        assertFalse(draft.nutrition(mapOf(bar.id to gone))!!.complete)
        assertEquals(RowCount.NO_NUTRITION, draft.rows.single().count(bar.copy(label = null)))
    }

    @Test
    fun anotherUnitKeepsTheQuantityWhereItIsKnown() {
        val oneThigh = RecipeDraft().typing("1 chicken thigh fillet", chicken).rows.single()
        assertEquals("110", oneThigh.inUnit("g", chicken).amount)
        assertEquals("1.636", oneThigh.copy(amount = "180", unit = "g").inUnit(PIECE, chicken).amount, "to a thousandth")
        assertEquals("29.6", oneThigh.copy(amount = "2", unit = "tbsp").inUnit("ml", oil).amount, "a volume to a volume, to a tenth")
        assertEquals("26.9", oneThigh.copy(amount = "2", unit = "tbsp").inUnit("g", oil).amount, "through its density")
        assertEquals("2", oneThigh.copy(amount = "2", unit = "tbsp").inUnit(PIECE, oil).amount, "unknown: the same number")
        val juiced = stew.toDraft().rows[2].inUnit("g", lemon)
        assertEquals(RecipeLineInput(100.0, "g", "lemon, juiced", lemon.id, "Stew"), juiced.input())
    }

    /** The sheet and the dialog go from sticks to grams: not by the weight of a whole celery (issue 804). */
    @Test
    fun aPartWithoutAWeightIsNotCountedAndKeepsItsNumberInGrams() {
        val celery = chicken.copy(name = "Celery", gramsPerPiece = 500.0)
        for (row in listOf(DraftRow(1, "3", "stick", "celery", celery.id, null), DraftRow(1, "3", PIECE, "sticks celery", celery.id, null))) {
            assertEquals(RowCount.WEIGHT_UNKNOWN, row.count(celery))
            assertEquals("3", row.inUnit("g", celery).amount)
            assertEquals("120", row.inUnit("g", celery.copy(portions = listOf(Portion("stick", grams = 40.0)))).amount)
        }
    }

    /** A drink counted per 100 ml without a known density, with its pack of 1 l and a glass as portions (issue 354). */
    private val drink = Ingredient(
        7, "Drink yoghurt", null, null, null, null, null, false,
        label = LabelNutrition(FoodBasis.PER_100_ML, Nutrition(31.0, 3.1, null, null, null, null, null, null)),
        portions = listOf(Portion("pack", ml = 1000.0), Portion("glass", ml = 250.0)),
    )

    /** A product whose density and piece weight are known, with a portion in ml and one in g. */
    private val shake = Ingredient(
        8, "Protein shake", null, 200.0, 1.05, null, null, false,
        label = LabelNutrition(FoodBasis.PER_100_G, Nutrition(60.0, 10.0, null, null, null, null, null, null)),
        portions = listOf(Portion("bottle", ml = 330.0), Portion("scoop", grams = 30.0)),
    )

    private fun row(amount: String, unit: String) = DraftRow(0, amount, unit, "", 7, null)

    @Test
    fun aUnitChangeKeepsTheQuantityBetweenEveryKindOfUnitTheRowCounts() {
        fun DraftRow.to(unit: String, ingredient: Ingredient) = inUnit(unit, ingredient).amount
        // Volumes: millilitres and portions in ml, also of a drink whose weight is not known.
        assertEquals("0.5", row("500", "ml").to("pack", drink))
        assertEquals("1000", row("1", "pack").to("ml", drink))
        assertEquals("4", row("1", "pack").to("glass", drink))
        assertEquals("1", row("250", "ml").to("glass", drink))
        // Weights: grams, portions in g and pieces.
        assertEquals("2", row("90", "g").to("bar", bar))
        assertEquals("90", row("2", "bar").to("g", bar))
        assertEquals("1", row("2", "half").to("bar", bar))
        assertEquals("1.75", row("350", "g").to(PIECE, shake))
        // Across the two through the known density.
        assertEquals("693", row("2", "bottle").to("g", shake))
        assertEquals("2", row("693", "g").to("bottle", shake))
        assertEquals("28.6", row("1", "scoop").to("ml", shake))
        assertEquals("23.1", row("2", "bottle").to("scoop", shake))
        assertEquals("190.5", row("1", PIECE).to("ml", shake))
        assertEquals("1.733", row("330", "ml").to(PIECE, shake))
        // No density: a weight and a volume are not turned into each other, the number stays.
        assertEquals("100", row("100", "g").to("ml", drink))
        assertEquals("100", row("100", "g").to("pack", drink))
        assertEquals("2", row("2", "bar").to("ml", bar))
    }

    /** A product per 100 g sold in a pack of 650 g. */
    private val peanutButter = Ingredient(
        9, "Peanut butter", null, null, null, null, null, false,
        label = LabelNutrition(FoodBasis.PER_100_G, Nutrition(630.0, 25.0, null, null, null, null, null, null)),
        portions = listOf(Portion("pack", grams = 650.0)),
    )

    @Test
    fun aChangeOfUnitCountsTheSameQuantityAndBackGivesTheAmountItWas() {
        fun counted(row: DraftRow, ingredient: Ingredient) =
            RecipeDraft(servings = "1", rows = listOf(row.copy(ingredientId = ingredient.id))).nutrition(mapOf(ingredient.id to ingredient))!!.perServing.kcal!!
        val grams = row("100", "g").copy(ingredientId = peanutButter.id)
        val pack = grams.inUnit("pack", peanutButter)
        assertEquals("0.154", pack.amount, "shown to a thousandth")
        assertEquals(100.0 / 650.0, pack.input().amount!!, 1e-12)
        assertEquals(counted(grams, peanutButter), counted(pack, peanutButter), 1e-9)
        val back = pack.inUnit("g", peanutButter)
        assertEquals("100", back.amount)
        assertEquals(100.0, back.input().amount)

        val ml = row("330", "ml")
        val ofPack = ml.inUnit("pack", drink)
        assertEquals("0.33", ofPack.amount)
        assertEquals(counted(ml, drink), counted(ofPack, drink), 1e-9)
        assertEquals(330.0, ofPack.inUnit("glass", drink).inUnit("ml", drink).input().amount, "through two portions and back")
        // A number typed over the shown one is the one typed.
        assertEquals(0.2, ofPack.copy(amount = "0.2").input().amount)
    }

    @Test
    fun aPortionNamesASizeAndChangingUnitsLeavesTheRowsTextAsItWas() {
        val picked = RecipeDraft().typing("1 pack Drink yoghurt", drink).rows.single()
        assertEquals("pack" to "Drink yoghurt", picked.unit to picked.label(drink))
        val roundTrip = picked.inUnit("ml", drink).inUnit("pack", drink).inUnit("glass", drink).inUnit("pack", drink)
        assertEquals("Drink yoghurt", roundTrip.text)
        assertEquals("Drink yoghurt", roundTrip.label(drink))
        assertEquals(RecipeLineInput(1.0, "pack", "Drink yoghurt", drink.id, null), roundTrip.input(), "the saved line carries no unit in its text")
        // A unit that names the ingredient still goes into the text, as before.
        assertEquals("lemon, juiced", stew.toDraft().rows[2].inUnit("g", lemon).text)
    }

    @Test
    fun aRowOfAVolumeWhoseWeightIsNotKnownSaysItsMillilitres() {
        val pack = row("1", "pack").copy(text = "Drink yoghurt")
        assertEquals("Drink yoghurt · 1000 ml · 310 kcal", rowNote(pack, drink, pack.count(drink), Strings.English).replace(Typography.nbsp, ' '))
        val bottle = row("1", "bottle").copy(text = "Protein shake", ingredientId = shake.id)
        assertEquals("Protein shake · 347 g · 208 kcal", rowNote(bottle, shake, bottle.count(shake), Strings.English).replace(Typography.nbsp, ' '), "its weight is known")
    }

    @Test
    fun theTotalsAreThoseOfTheLinesSavedAndSayWhatIsNotCounted() {
        val draft = RecipeDraft(servings = "2").typing("1 chicken thigh fillet", chicken).pasting(PlainLines.read("200 ml coconut milk\nras el hanout"), listOf(milk.id, null))
        val nutrition = draft.nutrition(catalogue.associateBy { it.id })!!
        assertEquals((180.0 * 1.1 + 400.0) / 2, nutrition.perServing.kcal!!, 1e-9)
        assertEquals(emptyList(), nutrition.uncounted, "a row without an amount is not missing a weight")
        assertEquals(listOf(RowCount.COUNTED, RowCount.COUNTED, RowCount.NO_INGREDIENT), draft.rows.map { it.count(it.ingredientId?.let(catalogue.associateBy { c -> c.id }::get)) })
        assertNull(draft.copy(servings = "0").nutrition(emptyMap()))
        assertEquals(RowCount.WEIGHT_UNKNOWN, draft.rows[0].copy(unit = "slice").count(chicken.copy(gramsPerPiece = null)))
        assertEquals(RowCount.NO_NUTRITION, draft.rows[0].count(chicken.copy(food = null)))
    }

    @Test
    fun pastedLinesGoUnderTheirOwnHeadingOrTheOneRowsAreAddedTo() {
        val draft = RecipeDraft().startingGroup("Main").pasting(PlainLines.read("200 g kip\n# Saus\n2 el sojasaus"), listOf(1L, null))
        assertEquals(listOf("Main", "Saus"), draft.rows.map { it.group })
        assertEquals(listOf(1L, null), draft.rows.map { it.ingredientId })
        assertEquals("Saus", draft.addingTo)
        // Renamed to nothing it is removed: its row goes up, before the first heading, and new rows go under "Main", where they show.
        val renamed = draft.renaming("Saus", " ")
        assertEquals(listOf(null, "Main"), renamed.rows.map { it.group })
        assertEquals(draft.ungrouping("Saus"), renamed)
        assertEquals("Main", renamed.addingTo)
    }

    @Test
    fun anEmptyGroupRemovedIsGone() {
        val draft = RecipeDraft().startingGroup("Main").typing("200 g kip", chicken).startingGroup("Sauce").startingGroup("To serve")
        val removed = draft.ungrouping("Sauce")
        assertEquals(listOf("Main", "To serve"), removed.groups)
        assertEquals(listOf("To serve"), removed.emptyGroups)
        assertEquals(draft.rows, removed.rows)
        assertEquals("To serve", removed.addingTo, "new rows still go where they went")
        val last = removed.ungrouping("To serve")
        assertEquals(emptyList(), last.emptyGroups)
        assertEquals("Main", last.addingTo, "new rows go under the last row's heading, where they show")
    }

    @Test
    fun aGroupWithIngredientsRemovedLeavesThemWithoutAGroupInTheirOrderAboveTheFirstHeading() {
        val draft = RecipeDraft().typing("1 tbsp olive oil", oil)
            .startingGroup("Stew").typing("200 g kip", chicken).typing("100 ml coconut milk", milk)
            .startingGroup("Sauce").typing("2 tbsp olive oil", oil).typing("50 ml coconut milk", milk)
        val removed = draft.ungrouping("Sauce")
        assertEquals(listOf(0L, 3L, 4L, 1L, 2L), removed.rows.map { it.key })
        assertEquals(listOf(null, null, null, "Stew", "Stew"), removed.rows.map { it.group })
        assertEquals(draft.rows.filter { it.group == "Sauce" }.map { it.copy(group = null) }, removed.rows.slice(1..2), "as they were, in their order")
        assertEquals(listOf("Stew", "Sauce"), draft.groups)
        assertEquals(listOf("Stew"), removed.groups)
        assertEquals("Stew", removed.addingTo)
        // The first group removed: its rows stay where they are, after the row that had none.
        assertEquals(listOf(null, null, null, "Sauce", "Sauce"), draft.ungrouping("Stew").rows.map { it.group })
        assertEquals(draft.rows.map { it.key }, draft.ungrouping("Stew").rows.map { it.key })
    }

    @Test
    fun aRowMovedToAnotherGroupIsItsLastRowAndOneMovedToNoGroupStandsAboveTheFirstHeading() {
        val draft = RecipeDraft().startingGroup("Sauce").typing("2 tbsp olive oil", oil).typing("1 clove garlic", chicken)
            .startingGroup("Base").typing("200 g rice", chicken)
        val (oilRow, garlic, rice) = draft.rows

        val toBase = draft.changing(oilRow.key) { it.copy(group = "Base") }
        assertEquals(listOf(garlic.key, rice.key, oilRow.key), toBase.rows.map { it.key })
        assertEquals(listOf("Sauce", "Base", "Base"), toBase.rows.map { it.group })

        val toNone = draft.changing(garlic.key) { it.copy(group = null) }
        assertEquals(listOf(garlic.key, oilRow.key, rice.key), toNone.rows.map { it.key })
        assertEquals(listOf(null, "Sauce", "Base"), toNone.rows.map { it.group })

        val sameGroup = draft.changing(oilRow.key) { it.copy(amount = "3") }
        assertEquals(draft.rows.map { it.key }, sameGroup.rows.map { it.key }, "a row that stays in its group stays in its place")

        val toEmpty = draft.startingGroup("To serve").changing(oilRow.key) { it.copy(group = "To serve") }
        assertEquals(listOf(garlic.key, rice.key, oilRow.key), toEmpty.rows.map { it.key })
    }

    @Test
    fun aGroupWhoseLastRowIsRemovedStaysAsAnEmptyGroupInItsPlace() {
        val draft = RecipeDraft().startingGroup("Main").typing("200 g kip", chicken).startingGroup("Sauce").typing("2 el soja", oil)
        val without = draft.removing(draft.rows.first().key)
        assertEquals(listOf("Main"), without.emptyGroups)
        assertEquals(listOf("Sauce"), without.rows.map { it.group })
        assertEquals(listOf("Sauce"), without.withoutEmptyGroups().groups)
    }

    @Test
    fun aRecipeIsSavedOnlyWithANameServingsAndRowsThatRead() {
        val good = RecipeDraft(title = "Bowl", servings = "2").typing("1 chicken thigh fillet", chicken)
        assertTrue(good.canSave)
        assertFalse(good.copy(title = " ").canSave)
        assertFalse(good.copy(servings = "101").canSave)
        assertFalse(good.copy(rows = emptyList()).canSave)
        assertFalse(good.changing(0) { it.copy(amount = "a bit") }.canSave)
        assertTrue(good.changing(0) { it.copy(amount = "1/2") }.canSave)
        assertEquals(0.5, good.changing(0) { it.copy(amount = "0,5") }.rows[0].amountValue)
    }

    @Test
    fun aFoundFoodSaysTheNameItWasFoundByWhenTheRowDoesNotShowIt() {
        val ribeye = food(7, "Beef prime rib raw", "Runderentrecote rauw", 150.0, 20.0)
        val mine = Ingredient(8, "Prime rib", ribeye, null, null, null, null, false)
        assertEquals("Runderentrecote rauw", alsoNamed(Found.NewFood(ribeye), "entrecôte", Language.ENGLISH))
        assertEquals("Beef prime rib raw", alsoNamed(Found.NewFood(ribeye), "prime rib", Language.DUTCH))
        assertEquals(null, alsoNamed(Found.NewFood(ribeye), "beef prime", Language.ENGLISH))
        assertEquals("Runderentrecote rauw", alsoNamed(Found.Mine(mine), "entrecote", Language.ENGLISH))
        assertEquals(null, alsoNamed(Found.Mine(mine), "prime", Language.ENGLISH), "the row's own name holds it")
        assertEquals(listOf(Found.NewFood(ribeye)), found(emptyList(), listOf(ribeye), "ENTRECÔTE"))
        assertEquals(listOf(Found.Mine(mine)), found(listOf(mine), emptyList(), "entrecôte"))
    }

    @Test
    fun aSearchFindsMyIngredientsInEitherLanguageAndFoodsIDoNotHaveYet() {
        val rice = food(5, "Rice white raw", "Rijst wit rauw", 350.0, 7.0)
        val kip = food(1, "Chicken thigh raw", "Kipdijfilet rauw", 180.0, 18.0)
        assertEquals(listOf(Found.Mine(chicken)), found(catalogue, emptyList(), "kipdij"))
        assertEquals(listOf(Found.Mine(chicken), Found.NewFood(rice)), found(catalogue, listOf(kip, rice), "rauw"))
        assertEquals(emptyList(), found(catalogue, listOf(rice), "r"))
        assertEquals("Lemon (NEVO) (NEVO)", nameFor(food(9, "Lemon", "Citroen", 0.0, 0.0), catalogue + lemon.copy(id = 9, name = "lemon (nevo)")))
    }
}
