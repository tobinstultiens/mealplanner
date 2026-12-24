package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.nutrition.CountedPart
import dev.tobins.mealplanner.nutrition.PartOfFood
import dev.tobins.mealplanner.nutrition.countedPart
import dev.tobins.mealplanner.nutrition.unitWord
import dev.tobins.mealplanner.recipes.IngredientLine
import dev.tobins.mealplanner.shopping.BuyingUnit
import dev.tobins.mealplanner.units.Dimension

/*
 * What part of a food a line on the shopping list says (issue 799). Which part a line counts, and what that weighs, is the
 * rule of nutrition and cost too ([countedPart], in `shared`). A line of no ingredient stays a row of its own, which names
 * the part ("Celery sticks, 3") and takes no weight or pack from a food.
 */

/**
 * The part that [line], a line of [food], is said to count: the one it names ([countedPart]); or else the clove, for a
 * count in pieces, as the editor saves one, of a garlic whose piece is a clove. Not where the words are of a bulb
 * ("1 large garlic", "1 bol knoflook"), nor for "1 | garlic |", which names the food as its unit. Null for whole ones.
 */
internal fun partToSay(line: IngredientLine, food: Ingredient): CountedPart? {
    line.countedPart(food)?.let { return it }
    val pieces = line.dimension == Dimension.COUNT && line.unitWord in pieceUnits
    val bulb = IngredientLine.coreText(line.item).split(notLetters).any { it in bulbWords }
    val clove = IngredientLine.coreText(food.name) in garlic && PartOfFood.CLOVE.isPieceOf(food)
    return CountedPart(PartOfFood.CLOVE, BuyingUnit.CLOVE.key).takeIf { pieces && !bulb && clove }
}

private val notLetters = Regex("[^\\p{L}]+")

/** The names of the one food whose pieces are said as a part: the start catalogue's, and the Dutch one. */
private val garlic = setOf("garlic", "knoflook")

/** The units of a count in pieces, not those that mean a whole bulb ("whole", "large"). */
private val pieceUnits = setOf("piece", "pieces", "stuk", "stuks", "st")

/** Words beside the food's name that make a count one of bulbs; a typed line keeps them in its text. */
private val bulbWords = setOf(
    "bulb", "bulbs", "head", "heads", "bol", "bollen", "bolletje", "bolletjes", "whole", "heel", "hele", "large", "big",
    "medium", "small", "groot", "grote", "middelgroot", "middelgrote", "klein", "kleine",
)
