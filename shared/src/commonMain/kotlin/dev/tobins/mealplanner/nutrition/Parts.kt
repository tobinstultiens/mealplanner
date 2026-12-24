package dev.tobins.mealplanner.nutrition

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.Portion
import dev.tobins.mealplanner.recipes.IngredientLine
import dev.tobins.mealplanner.shopping.BuyingUnit
import dev.tobins.mealplanner.units.Dimension

/*
 * A count of a part of a food ("3 sticks celery"), and whether the food's weight per piece is that part's (issue 804). One
 * weight per piece serves both a celery of 500 g and a clove of garlic of 4 g, and nothing says which of the two it is; so
 * it is told by how much such a part can weigh. The one rule of nutrition, cost and the shopping list.
 */

/**
 * A part a recipe counts, in the words of its [unit], or in its own where the shopping list has no unit for it (the
 * installed app words every [BuyingUnit] and knows no wedge). A piece of a food is this part when it weighs no more than
 * the most such a part does: [heaviestOfProduce] grams of what grows, whose piece is mostly the whole one and whose parts
 * are small, and [heaviest] of any other food, such as bread, cheese and cold cuts, which come in slices. A food that only
 * has a label does not say what it is and goes by [heaviest]. The limits lie under the lightest whole ones that people do
 * cut up so; a part that is heavier needs a portion of its name.
 */
enum class PartOfFood(
    val unit: BuyingUnit?,
    private val heaviestOfProduce: Double,
    private val heaviest: Double = heaviestOfProduce,
    private val words: Set<String> = emptySet(),
) {
    /** A bulb of garlic is some 40 g. */
    CLOVE(BuyingUnit.CLOVE, 10.0),

    /** A slice of bread is 35 g and a thick one or one of cake up to 80 g; a ball of mozzarella is 125 g, a gherkin 30 g. */
    SLICE(BuyingUnit.SLICE, 10.0, 80.0),

    /** A stick of celery is 40 g and a whole carrot 70 g; an American stick of butter is 113 g. */
    STICK(BuyingUnit.STICK, 60.0, 120.0),

    /** A stalk may be the whole one (a leek, 150 g), but not of celery or broccoli, from 300 g. */
    STALK(BuyingUnit.STALK, 200.0),
    SPRIG(BuyingUnit.SPRIG, 5.0),
    LEAF(BuyingUnit.LEAF, 30.0),

    /** A knob of ginger is 15 g; a pack of butter is no knob. */
    KNOB(BuyingUnit.KNOB, 40.0),

    /** A wedge of lemon is some 15 g, a whole shallot 30 g and a lime 65 g. */
    WEDGE(null, 25.0, 60.0, setOf("wedge", "wedges", "partje", "partjes", "parten")),

    /** What comes in sheets (nori, puff pastry) has the sheet as its piece, whatever it weighs. */
    SHEET(BuyingUnit.SHEET, Double.MAX_VALUE),

    // Not less than a whole one but several or some of them, so nothing here tells a wrong weight: by the piece, as ever.
    BUNCH(BuyingUnit.BUNCH, Double.MAX_VALUE),
    HANDFUL(BuyingUnit.HANDFUL, Double.MAX_VALUE),
    PINCH(BuyingUnit.PINCH, Double.MAX_VALUE),
    ;

    /** Whether a piece of [food] weighs what this part of it can. */
    fun isPieceOf(food: Ingredient): Boolean {
        val grams = food.gramsPerPiece ?: return false
        return grams <= if (food.food?.groupEn in produce) heaviestOfProduce else heaviest
    }

    companion object {
        /** NEVO's groups of what grows; ginger and basil are among the herbs. */
        private val produce = setOf("Vegetables", "Fruits", "Potatoes and tubers", "Herbs and spices")

        /** The part [word] writes, in any case; null for another word. */
        fun of(word: String): PartOfFood? {
            val written = word.trim().trimEnd('.').lowercase()
            val unit = BuyingUnit.of(written)
            return entries.firstOrNull { if (it.unit == null) written in it.words else it.unit == unit }
        }
    }
}

/** A [part] that a line counts, and the word for it as [written] in the recipe. */
class CountedPart(val part: PartOfFood, val written: String)

/** The units that count whole ones of a food: pieces, and sizes. The words after them may still name a part of it. */
val wholeUnits = setOf(
    "piece", "pieces", "stuk", "stuks", "st", "whole", "heel", "hele", "large", "big", "medium", "small",
    "groot", "grote", "middelgroot", "middelgrote", "klein", "kleine",
)

/** The unit as a word to compare: lower case and without the dot of an abbreviation; empty for none. */
val IngredientLine.unitWord: String get() = unit.orEmpty().trim().trimEnd('.').lowercase()

/**
 * The part of [food] this line counts: its unit (`3 | sticks | celery`), or else the word its text starts or ends with
 * ("3 sticks celery" and "3 celery sticks", which a line without a unit keeps in its text). Null when it counts whole ones,
 * something else ("1 bag") or nothing; and when the food's own name has the part: "2 bay leaves" are whole ones of Bay leaf.
 */
fun IngredientLine.countedPart(food: Ingredient): CountedPart? {
    if (dimension != Dimension.COUNT) return null
    val written = unit?.takeIf { PartOfFood.of(it) != null }
        ?: when {
            unitWord in wholeUnits -> partNamedIn(item)
            unitIsTheIngredient -> partNamedIn(ingredientText)
            else -> null
        }
        ?: return null
    val part = PartOfFood.of(written)!!
    return CountedPart(part, written).takeIf { food.name.split(notLetters).none { PartOfFood.of(it) == part } }
}

/** The word for a part that [text] starts or ends with, next to the food's; not where it says how the food is cut ("1 cucumber in slices"). */
private fun partNamedIn(text: String): String? {
    val words = IngredientLine.withoutDescriptors(IngredientLine.coreText(text)).split(' ')
    if (words.size < 2) return null
    if (PartOfFood.of(words.first()) != null) return words.first()
    return words.last().takeIf { PartOfFood.of(it) != null && words.none(cutInto::contains) }
}

/** Words between a whole food and what is made of it: "1 komkommer in plakjes", "2 carrots cut into sticks", "1 lemon for wedges". */
private val cutInto = setOf("in", "into", "to", "tot", "for", "voor", "as", "als", "cut", "gesneden")

private val notLetters = Regex("[^\\p{L}]+")

/** The portion of [this] that names [part], in any of its words and both languages; null for none. */
internal fun Ingredient.portionOf(part: PartOfFood): Portion? = portions.firstOrNull { PartOfFood.of(it.name) == part }

/** True when a line of [part] of [this] weighs its weight per piece: a piece is that part, and no portion of that name was removed. */
internal fun Ingredient.pieceIs(part: PartOfFood): Boolean =
    removedPortions.none { PartOfFood.of(it) == part } && part.isPieceOf(this)
