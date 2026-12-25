package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.Food
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.LabelNutrition
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.Portion
import dev.tobins.mealplanner.api.ShoppingMeasure
import dev.tobins.mealplanner.recipes.HugoRecipeParser
import dev.tobins.mealplanner.recipes.IngredientLine
import dev.tobins.mealplanner.server.ingredients.ShoppingKey
import dev.tobins.mealplanner.server.recipes.RecipeLines
import dev.tobins.mealplanner.shopping.MILLILITRES
import dev.tobins.mealplanner.shopping.ShopSection
import dev.tobins.mealplanner.units.Dimension
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShoppingNeedsTest {
    private val onion = Ingredient(2, "Onion", null, null, null, null, null, isStaple = false)
    private val spinach = Ingredient(1, "Spinach", null, null, null, null, null, isStaple = false)

    private fun grams(amount: Double, item: String) = IngredientLine(amount, "g", Dimension.WEIGHT, amount, item, null)
    private fun count(amount: Double, unit: String, item: String) = IngredientLine(amount, unit, Dimension.COUNT, null, item, null)
    private fun millilitres(amount: Double, item: String) = IngredientLine(amount, "ml", Dimension.VOLUME, amount, item, null)

    /** The catalogue's lookup of a line's text, by name alone. */
    private fun foodNamed(foods: List<Ingredient>): (IngredientLine) -> Ingredient? =
        { line -> foods.firstOrNull { it.name.equals(IngredientLine.coreText(line.ingredientText).removeSuffix("s"), ignoreCase = true) } }

    private val garlic = Ingredient(3, "Garlic", null, 4.0, null, null, null, isStaple = false)
    private val sweetcorn = Ingredient(4, "Sweetcorn (canned)", null, 140.0, null, null, null, isStaple = false)
    private val milk = Ingredient(5, "Milk", null, null, 1.03, null, null, isStaple = false)

    /** The one need of [recipes] of [ingredient] in [section], a recipe per argument, each for two portions. */
    private fun need(ingredient: Ingredient, section: ShopSection, vararg recipes: IngredientLine): ShoppingNeed {
        val planned = recipes.indices.map { PlannedRecipe(it.toLong(), "R$it", 2.0) }
        val lines = recipes.mapIndexed { i, line -> i.toLong() to RecipeLines(1, listOf(line to ingredient)) }.toMap()
        return shoppingNeeds(planned, lines, mapOf(ingredient.id to section), foodNamed(listOf(ingredient))).needs.single()
    }

    private fun measureOf(ingredient: Ingredient, section: ShopSection, vararg recipes: IngredientLine) =
        need(ingredient, section, *recipes).measure

    @Test
    fun aFoodInTinsOnlySaysItsTinsAddedUpAcrossThePicks() {
        val need = need(sweetcorn, ShopSection.TINS, count(1.0, "can", "sweetcorn"), count(0.5, "blik", "mais"), count(1.0, "tins", "sweetcorn"))

        assertEquals(ShoppingMeasure(5.0, "can"), need.measure)
        assertEquals(700.0, need.totalGrams, "the weight and the pieces stay as they were")
        assertEquals(5.0, need.pieces)
    }

    @Test
    fun aFoodInClovesOnlySaysItsCloves() {
        val need = need(garlic, ShopSection.FRUIT_VEG, count(3.0, "clove", "garlic"), count(2.0, "teentjes", "knoflook"))

        assertEquals(ShoppingMeasure(10.0, "clove"), need.measure)
        assertEquals(40.0, need.totalGrams)
    }

    @Test
    fun aFoodByVolumeOnlySaysItsMillilitres() {
        val need = need(milk, ShopSection.DAIRY, millilitres(40.0, "milk"), IngredientLine(1.0, "tbsp", Dimension.VOLUME, 15.0, "milk", null))

        assertEquals(ShoppingMeasure(110.0, MILLILITRES, drink = true), need.measure, "it pours: a millilitre weighs more than a gram")
        assertEquals(113.3, need.totalGrams!!, 1e-9)
    }

    @Test
    fun aDrinkIsOneByItsSectionAndInTheDairyByALabelPer100Ml() {
        val wine = Ingredient(6, "Red wine", null, null, 1.0, null, null, isStaple = false)
        val label = LabelNutrition(FoodBasis.PER_100_ML, Nutrition(47.0, 3.4, 1.5, 1.0, 4.8, 4.8, 0.0, 40.0))
        val line = millilitres(75.0, "wine")

        assertEquals(ShoppingMeasure(150.0, MILLILITRES, drink = true), measureOf(wine, ShopSection.DRINKS, line))
        assertEquals(ShoppingMeasure(150.0, MILLILITRES, drink = true), measureOf(milk.copy(label = label), ShopSection.DAIRY, line))
        assertEquals(ShoppingMeasure(150.0, MILLILITRES), measureOf(milk.copy(label = label), ShopSection.SAUCES, line))
    }

    @Test
    fun ofTheDairyWhatPoursIsADrink() {
        fun food(name: String, density: Double?, group: String? = null) = Ingredient(
            10, name, group?.let { Food(1, name, name, null, it, FoodBasis.PER_100_G, Nutrition(1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0)) },
            null, density, null, null, isStaple = false,
        )
        val cups = IngredientLine(1.0, "cup", Dimension.VOLUME, 240.0, "food", null)
        fun drink(food: Ingredient, section: ShopSection = ShopSection.DAIRY) = measureOf(food, section, cups)!!.drink

        val pouring = listOf(
            food("Milk", 1.03), food("Whipping cream", 1.0), food("Full-fat yoghurt", 1.03, "Milk and milk products"),
            food("Buttermilk", null, "Milk and milk products"),
        )
        for (food in pouring) assertTrue(drink(food), food.name)
        val solid = listOf(
            food("Butter", 0.95, "Fats and oils"), food("Margarine", null, "Fats and oils"), food("Gouda cheese", null, "Cheese"),
            food("Flour", 0.53), food("Grated cheese", 0.4, "Milk and milk products"), food("Spread of my own", null),
        )
        for (food in solid) assertFalse(drink(food), food.name)
        assertFalse(drink(food("Milk", 1.03), ShopSection.SAUCES), "only of the dairy")
    }

    @Test
    fun milkPartlyByWeightAndPartlyByVolumeIsOneWeight() {
        val need = need(milk, ShopSection.DAIRY, millilitres(100.0, "milk"), grams(50.0, "milk"))

        assertNull(need.measure)
        assertEquals(2 * (100.0 * 1.03 + 50.0), need.totalGrams!!, 1e-9)
    }

    @Test
    fun aFoodUsedInMixedWaysKeepsTheWeightAlone() {
        val weight = grams(100.0, "food")
        val cloves = count(1.0, "clove", "garlic")
        assertNull(measureOf(sweetcorn, ShopSection.TINS, count(1.0, "can", "sweetcorn"), weight))
        assertNull(measureOf(garlic, ShopSection.FRUIT_VEG, weight, cloves))
        assertNull(measureOf(milk, ShopSection.DAIRY, millilitres(40.0, "milk"), weight))
        assertNull(measureOf(garlic, ShopSection.FRUIT_VEG, cloves, count(1.0, "garlic", "")), "a whole head is not a clove")
        assertNull(measureOf(garlic, ShopSection.FRUIT_VEG, cloves, IngredientLine(null, null, null, null, "garlic", null)), "one without an amount")
        assertNull(measureOf(sweetcorn, ShopSection.TINS, count(1.0, "can", "sweetcorn"), count(1.0, "jar", "sweetcorn")))
    }

    @Test
    fun aPartWithoutAWeightCostsNothingByTheKiloAloneOrBesideAWeighedLine() {
        val cucumber = Ingredient(8, "Cucumber", null, 350.0, null, null, null, isStaple = false)
        val slices = count(10.0, "piece", "cucumber slices")
        for (lines in listOf(listOf(slices), listOf(grams(200.0, "cucumber"), slices))) {
            val need = need(cucumber, ShopSection.FRUIT_VEG, *lines.toTypedArray())

            val item = need.toItem(need.key, checked = false, offers = emptyList(), productImage = null, perKg = 3.0)

            assertNull(item.regularPrice)
            assertNull(item.grams)
            assertEquals(listOf("20 slices"), item.otherAmounts)
        }
    }

    @Test
    fun aRowWithAPartWithoutAWeightSaysNoSavingWhateverElseTheFoodKnows() {
        val cheese = Ingredient(9, "Cheese", null, null, null, null, null, isStaple = false)
        val slice = count(1.0, "slice", "cheese")
        for (food in listOf(cheese, cheese.copy(gramsPerPiece = 500.0))) {
            assertEquals(true, need(food, ShopSection.DAIRY, grams(200.0, "cheese"), slice).partUnweighed)
        }
        assertEquals(false, need(cheese.copy(gramsPerPiece = 20.0), ShopSection.DAIRY, slice).partUnweighed)
    }

    @Test
    fun meatAndFishAreAskedForByWeight() {
        val ham = Ingredient(7, "Ham", null, 20.0, null, null, null, isStaple = false)

        assertNull(measureOf(ham, ShopSection.MEAT, count(2.0, "slice", "ham")))
        assertNull(measureOf(ham, ShopSection.FISH, count(2.0, "slice", "ham")))
        assertEquals(ShoppingMeasure(4.0, "slice"), measureOf(ham, ShopSection.DELI, count(2.0, "slice", "ham")))
        assertNull(millilitresNeeded(need(ham, ShopSection.MEAT, grams(100.0, "ham")), null, "1 l"))
    }

    /** The one need of [amount] [unit] of a loose vegetable, as a line saved with that food reads. */
    private fun written(unit: String, amount: Double = 2.0, food: Ingredient = spinach): ShoppingNeed =
        need(food, ShopSection.FRUIT_VEG, HugoRecipeParser().line(amount, unit, "spinach", null)!!.copy(ingredientId = food.id))

    @Test
    fun aWordThatDoesNotMeanWholeOnesIsNeverABareCount() {
        val known = mapOf(
            "teen" to "clove", "tenen" to "clove", "sprigs" to "sprig", "takken" to "sprig", "handvol" to "handful",
            "handjevol" to "handful", "sneden" to "slice", "sneeën" to "slice", "sticks" to "stick", "knobs" to "knob",
            "leaves" to "leaf", "blaadjes" to "leaf", "Bunches" to "bunch", "bags" to "bag", "cans" to "can", "bakje" to "tub",
        )
        for ((word, unit) in known) {
            val need = written(word)

            assertEquals(ShoppingMeasure(4.0, unit), need.measure, word)
            assertEquals(false, need.allPieces, word)
            assertEquals(4.0, need.pieces, "the count stays as it was")
        }
        for ((word, said) in mapOf("florps" to "florps", "Flinks." to "flinks.", "ml." to "ml.")) {
            val need = written(word)

            assertEquals(ShoppingMeasure(4.0, said.removeSuffix("."), asWritten = true), need.measure, word)
            assertEquals(listOf(false, false), listOf(need.allPieces, need.countsPacks), word)
            assertEquals(listOf("4 $said"), need.otherAmounts, "no count of the food itself")
        }
    }

    @Test
    fun piecesSizesAndTheFoodsOwnNameAreABareCount() {
        for (word in listOf("stuks", "piece", "whole", "large", "Middelgroot", "hele", "st.", "  ", "spinach", "Spinachs")) {
            val need = written(word)

            assertEquals(true, need.allPieces, word)
            assertEquals(true, need.countsPacks, word)
            assertNull(need.measure, word)
        }
        // A weight or a volume by its word is read as one, whatever the case.
        assertEquals(400.0, written("KG", 0.2).totalGrams)
        assertEquals(ShoppingMeasure(2000.0, MILLILITRES), written("L", 1.0).measure)
    }

    @Test
    fun containersCountPacksAndPartsDoNot() {
        assertEquals(listOf(true, false), listOf("cans", "tins", "jars", "bags", "bottles", "tubs").map { written(it).countsPacks }.distinct() + written("tenen").countsPacks)
        assertEquals(false, written("can").countsPacks, "as before: the parser knows one can as no whole one")
    }

    @Test
    fun aPortionOfThatNameIsSaidByItsWordAndWeighed() {
        val bars = spinach.copy(portions = listOf(Portion("bar", grams = 45.0)))

        val need = written("bar", food = bars)

        assertEquals(ShoppingMeasure(4.0, "bar", asWritten = true), need.measure)
        assertEquals(180.0, need.totalGrams)
        assertEquals(false, need.countsPacks)
    }

    @Test
    fun twoWordsNobodyKnowsAreSaidAsAMixedRow() {
        val lines = listOf("florps", "flinks").map { HugoRecipeParser().line(1.0, it, "spinach", null)!!.copy(ingredientId = spinach.id) }

        val need = need(spinach, ShopSection.FRUIT_VEG, *lines.toTypedArray())

        assertNull(need.measure)
        assertEquals(listOf("2 florps", "2 flinks"), need.otherAmounts)
        assertEquals(false, need.allPieces)
    }

    /** The needs of one-serving recipes, one per argument, each planned for [portions] portions. */
    private fun needs(portions: Double, vararg recipes: List<Pair<IngredientLine, Ingredient?>>): List<ShoppingNeed> {
        val planned = recipes.indices.map { PlannedRecipe(it.toLong(), "R$it", portions) }
        val lines = recipes.mapIndexed { i, l -> i.toLong() to RecipeLines(1, l) }.toMap()
        return shoppingNeeds(planned, lines, emptyMap(), foodNamed(listOf(onion, spinach))).needs
    }

    @Test
    fun weightAndAnUnweighableCountOfOneIngredientAreBothKept() {
        val need = needs(2.0, listOf(grams(200.0, "spinach") to spinach), listOf(count(1.0, "bag", "spinach") to spinach)).single()

        assertNull(need.totalGrams, "the weight of the whole is still unknown")
        assertEquals(400.0, need.knownGrams)
        assertEquals(listOf("2 bag"), need.otherAmounts)
        assertEquals(2.0, need.pieces, "pieces keeps its meaning")
    }

    @Test
    fun anUnlinkedVolumeIsKeptScaledToThePortions() {
        val need = needs(2.0, listOf(millilitres(125.0, "coconut milk") to null)).single()

        assertEquals(listOf("250 ml"), need.otherAmounts)
        assertNull(need.knownGrams)
        assertNull(need.totalGrams)
    }

    @Test
    fun amountsAreSummedPerUnitAndRoundedUp() {
        val need = needs(
            1.0,
            listOf(count(1.5, "can", "tomatoes") to null),
            listOf(count(1.0, "Can", "tomatoes") to null),
            listOf(count(0.2, "clove", "tomatoes") to null),
        ).single()

        assertEquals(listOf("3 can", "1 clove"), need.otherAmounts)
    }

    @Test
    fun aWeighableIngredientHasNoOtherAmounts() {
        val need = needs(1.0, listOf(grams(300.0, "spinach") to spinach)).single()

        assertEquals(300.0, need.totalGrams)
        assertNull(need.knownGrams)
        assertEquals(emptyList(), need.otherAmounts)
    }

    @Test
    fun aCountOfTheIngredientItselfStaysInPieces() {
        val onion = Ingredient(2, "Onion", null, null, null, null, null, isStaple = false)
        val need = needs(1.0, listOf(count(2.0, "onion", "") to onion)).single()

        assertEquals(2.0, need.pieces)
        assertEquals(emptyList(), need.otherAmounts)
    }

    @Test
    fun theOnionsAreKeptNextToABagOfThem() {
        val onion = Ingredient(2, "Onion", null, null, null, null, null, isStaple = false)
        val item = needs(
            1.0,
            listOf(count(2.0, "onion", "") to onion),
            listOf(count(1.0, "bag", "onions") to onion),
        ).single().toItem(ShoppingKey.Ingredient(2), checked = false, offers = emptyList(), productImage = null, perKg = null)

        assertEquals(listOf("1 bag"), item.otherAmounts)
        assertEquals(2.0, item.ownPieces, "the two onions themselves, which the bag is not")
    }

    @Test
    fun onionsWithAWeightPerPieceAreInTheWeightAndNotCountedAgain() {
        val onion = Ingredient(2, "Onion", null, 110.0, null, null, null, isStaple = false)
        val item = needs(
            1.0,
            listOf(count(2.0, "onion", "") to onion),
            listOf(count(1.0, "bag", "onions") to onion),
        ).single().toItem(ShoppingKey.Ingredient(2), checked = false, offers = emptyList(), productImage = null, perKg = null)

        assertEquals(330.0, item.grams, "the two onions and the bag, all weighed")
        assertEquals(emptyList(), item.otherAmounts)
        assertNull(item.ownPieces, "the onions are in the weight already")
    }

    @Test
    fun aWeighedLineIsNotCountedInOwnPiecesWhileAnUnweighedOneIs() {
        // No weight per piece: the two onions and the bag cannot be weighed, the 200 g line can.
        val item = needs(
            1.0,
            listOf(grams(200.0, "onion") to onion),
            listOf(count(2.0, "onion", "") to onion),
            listOf(count(1.0, "bag", "onions") to onion),
        ).single().toItem(ShoppingKey.Ingredient(2), checked = false, offers = emptyList(), productImage = null, perKg = null)

        assertEquals(200.0, item.knownGrams)
        assertEquals(2.0, item.ownPieces)
        assertEquals(listOf("1 bag"), item.otherAmounts)
    }

    @Test
    fun withoutOtherAmountsThePiecesSayItAll() {
        val onion = Ingredient(2, "Onion", null, null, null, null, null, isStaple = false)
        val item = needs(1.0, listOf(count(2.0, "onion", "") to onion)).single()
            .toItem(ShoppingKey.Ingredient(2), checked = false, offers = emptyList(), productImage = null, perKg = null)

        assertEquals(2.0, item.pieces)
        assertNull(item.ownPieces)
    }
}
