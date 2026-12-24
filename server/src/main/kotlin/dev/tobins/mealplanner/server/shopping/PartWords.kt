package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.nutrition.NutritionCalculator
import dev.tobins.mealplanner.recipes.IngredientLine
import dev.tobins.mealplanner.shopping.BuyingUnit
import dev.tobins.mealplanner.units.Dimension

/*
 * Counts of a part of a food that the unit column does not say (issue 799): "2 garlic cloves" names it after the food, and
 * the start catalogue's garlic counts its cloves as pieces. A line of no ingredient stays a row of its own, which names the
 * part ("Celery sticks, 3") and takes no weight or pack from a food. Read for the shopping list alone, as [otherWords] is: the
 * catalogue's lookup, and with it nutrition and cost, stay as they are.
 */

/** A [unit] that a line counts, and the word for it: the recipe's own, where it has one. */
class CountedPart(val unit: BuyingUnit, val written: String)

/**
 * The part that [line], a line of [food], counts beside what its unit says: the one named after the food, unless the
 * food's own name has it ("bay leaves" are whole ones of Bay leaf); or else the clove, for a count in pieces, as the
 * editor saves one, of a garlic whose piece is a clove. Not where the words are of a bulb ("1 large garlic",
 * "1 bol knoflook"), nor for "1 | garlic |", which names the food as its unit. Null when the line counts no such part.
 */
fun countedPart(line: IngredientLine, food: Ingredient): CountedPart? {
    val named = partNamedLast(line)?.takeUnless { named -> food.name.split(notLetters).any { BuyingUnit.of(it) == named.unit } }
    if (named != null) return named
    val pieces = line.dimension == Dimension.COUNT && line.unitWord in pieceUnits
    val bulb = IngredientLine.coreText(line.item).split(notLetters).any { it in bulbWords }
    return CountedPart(BuyingUnit.CLOVE, BuyingUnit.CLOVE.key).takeIf { pieces && !bulb && food.pieceIs(BuyingUnit.CLOVE) }
}

/**
 * What [line]'s count of [part] of [food] weighs: by the food's portion of that name, or its weight per piece where a piece
 * is that part. Null otherwise: a part is never weighed as a whole one, three celery sticks as three bunches (issue 799).
 */
fun partGrams(line: IngredientLine, food: Ingredient, part: BuyingUnit): Double? {
    val portion = food.portions.firstOrNull { BuyingUnit.of(it.name) == part }
    val counted = when {
        portion != null -> line.copy(unit = portion.name)
        food.pieceIs(part) -> line
        else -> return null
    }
    return NutritionCalculator.quantityOf(counted, food)?.grams
}

/**
 * The words for [line]'s food, when they end in a part, and that part; null when they end in none. Those words are the
 * text of a line whose unit counts whole ones (`piece | garlic cloves`, as a typed line reads), or the unit and text of one
 * whose unit names the food (`2 | garlic cloves |`). Another unit says itself what is counted ("1 bag").
 */
private fun partNamedLast(line: IngredientLine): CountedPart? {
    if (line.dimension != Dimension.COUNT) return null
    val words = when {
        line.unitWord in wholeWords -> line.item
        line.unitIsTheIngredient -> line.ingredientText
        else -> return null
    }
    val core = IngredientLine.coreText(words)
    val written = core.substringAfterLast(' ', "")
    return BuyingUnit.of(written)?.takeIf { it.part }?.let { CountedPart(it, written) }
}

private val notLetters = Regex("[^\\p{L}]+")

/** Whether a piece of this food is [part] of it: by its name, at a weight no whole one has. */
private fun Ingredient.pieceIs(part: BuyingUnit): Boolean {
    val (unit, heaviest) = piecesThatAreParts[IngredientLine.coreText(name)] ?: return false
    val grams = gramsPerPiece ?: return false
    return unit == part && grams <= heaviest
}

/**
 * The foods of the start catalogue, and their Dutch names, whose piece is a part, with the most such a part weighs: a clove
 * is a few grams and a bulb some forty.
 */
private val piecesThatAreParts = mapOf(
    "garlic" to (BuyingUnit.CLOVE to 10.0),
    "knoflook" to (BuyingUnit.CLOVE to 10.0),
    "bacon" to (BuyingUnit.SLICE to 30.0),
    "raw ham" to (BuyingUnit.SLICE to 30.0),
    "nori" to (BuyingUnit.SHEET to 10.0),
    "fresh basil" to (BuyingUnit.LEAF to 5.0),
)

/** The units of a count in pieces, not those that mean a whole bulb ("whole", "large"). */
private val pieceUnits = setOf("piece", "pieces", "stuk", "stuks", "st")

/** Words beside the food's name that make a count one of bulbs; a typed line keeps them in its text. */
private val bulbWords = setOf(
    "bulb", "bulbs", "head", "heads", "bol", "bollen", "bolletje", "bolletjes", "whole", "heel", "hele", "large", "big",
    "medium", "small", "groot", "grote", "middelgroot", "middelgrote", "klein", "kleine",
)
