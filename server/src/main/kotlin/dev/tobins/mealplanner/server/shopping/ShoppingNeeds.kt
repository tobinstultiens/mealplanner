package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.ShoppingItem
import dev.tobins.mealplanner.api.ShoppingProduct
import dev.tobins.mealplanner.nutrition.NutritionCalculator
import dev.tobins.mealplanner.nutrition.inPortionOf
import dev.tobins.mealplanner.recipes.IngredientLine
import dev.tobins.mealplanner.server.ingredients.Catalogue
import dev.tobins.mealplanner.server.ingredients.ShoppingKey
import dev.tobins.mealplanner.server.recipes.RecipeLines
import dev.tobins.mealplanner.shopping.ProbablyAtHome
import dev.tobins.mealplanner.shopping.ShopSection
import dev.tobins.mealplanner.shopping.bestOffer
import dev.tobins.mealplanner.units.Dimension
import kotlin.math.ceil

/** A recipe in the amount to shop for: [portions] of its servings. */
data class PlannedRecipe(val recipeId: Long, val title: String, val portions: Double)

/** One thing to buy, summed over the recipes that use it. [key] identifies it within its list. */
class ShoppingNeed(val key: ShoppingKey, val ingredient: Ingredient?, val name: String, val section: ShopSection) {
    var grams = 0.0
    var gramsKnown = true
    var pieces = 0.0

    /** The part of [pieces] counted in the ingredient itself (`2 | onion`) that has no weight, not in a container (`1 bag`). */
    private var ownPieces = 0.0

    /** What could not be converted to grams and is not the ingredient itself, summed per unit as written, scaled. */
    private val others = linkedMapOf<String, Double>()
    val recipes = linkedSetOf<String>()

    private var otherThanPieces = false

    /** Whether [pieces] says all that is needed: every amount counts whole ones of the food, none a weight or a part. */
    val allPieces: Boolean get() = !otherThanPieces && pieces > 0

    /** The total weight, when every use could be converted to grams and there is some. */
    val totalGrams: Double? get() = grams.takeIf { gramsKnown && it > 0 }

    /** The weight of the lines that could be converted, when [totalGrams] is null because other lines could not. */
    val knownGrams: Double? get() = grams.takeIf { !gramsKnown && it > 0 }

    /** `1 bag`, `250 ml`: [others] rounded up to whole units, in the order first met. */
    val otherAmounts: List<String> get() = others.map { (unit, amount) -> "${ceil(amount - 1e-9).toInt()} $unit" }

    /** Adds a count of the ingredient itself, which [pieces] counts too. */
    fun addOwnPieces(amount: Double) {
        ownPieces += amount
    }

    /** Notes an amount that is no count of whole ones: a weight, a volume, a container or a part such as a clove. */
    fun addOtherThanPieces() {
        otherThanPieces = true
    }

    /** Adds a line that has no weight: a count in a container or a volume without a density. */
    fun addOther(unit: String, amount: Double) {
        others.merge(unit.lowercase(), amount, Double::plus)
    }

    /**
     * The row on the list, with what is known about buying it; nothing is known to be at home. A row with a [chosen]
     * product (issue 711) costs what it costs at that product, and shows its picture, not the price lookup's.
     */
    fun toItem(
        key: ShoppingKey,
        checked: Boolean,
        offers: List<Offer>,
        productImage: String?,
        perKg: Double?,
        chosen: ShoppingProduct? = null,
    ) = ShoppingItem(
        key = key.toString(),
        name = name,
        grams = totalGrams,
        knownGrams = knownGrams,
        otherAmounts = otherAmounts,
        pieces = pieces.takeIf { it > 0 },
        ownPieces = ownPieces.takeIf { it > 0 && otherAmounts.isNotEmpty() },
        category = section.title,
        recipes = recipes.toList(),
        onHand = false,
        checked = checked,
        offers = offers,
        imageUrl = if (chosen != null) chosen.imageUrl else bestOffer(offers)?.imageUrl ?: productImage,
        regularPrice = if (chosen != null) chosen.price else totalGrams?.let { g -> perKg?.let { g / 1000 * it } },
    )
}

/**
 * What some recipes need, in walking order, with the staples and to-taste names they use set apart. [seasonings] is what
 * only seasons, which is no row unless the account wants to buy it (issue 782): the negligible ingredients, and Salt and
 * other foods that keep ([ProbablyAtHome.keeps]) where they are used "to taste", without an amount. One that has a need is
 * not among them.
 */
class ShoppingNeeds(val needs: List<ShoppingNeed>, val seasonings: List<ShoppingNeed>, val staples: List<String>, val toTaste: List<String>)

/**
 * What [recipes] need. Each is scaled to its portions; staples are left out and only named as a
 * reminder, as is what is used "to taste"; water is left out without a word, as it comes from the tap. Needs come in the
 * order of the walk through the shop, by section ([sectionOf], by ingredient id) and then by name.
 */
fun shoppingNeeds(recipes: List<PlannedRecipe>, lines: Map<Long, RecipeLines>, sectionOf: Map<Long, ShopSection>): ShoppingNeeds {
    val needs = linkedMapOf<ShoppingKey, ShoppingNeed>()
    val seasonings = linkedMapOf<ShoppingKey, ShoppingNeed>()
    val staples = sortedSetOf<String>()
    val toTaste = sortedSetOf<String>()
    for (planned in recipes) {
        val recipe = lines[planned.recipeId] ?: continue
        val factor = planned.portions / recipe.servings
        for ((line, ingredient) in recipe.lines) {
            val name = ingredient?.name ?: IngredientLine.coreText(line.ingredientText)
            if (ProbablyAtHome.isWater(name)) continue
            if (ingredient?.isStaple == true) {
                staples += name
                continue
            }
            val negligible = ingredient?.negligible == true
            val seasons = negligible || (line.amount == null && NutritionCalculator.isSeasoning(line.ingredientText, ingredient))
            if (seasons) toTaste += name
            val section = ingredient?.let { sectionOf[it.id] } ?: ShopSection.OTHER
            // Used "to taste", a fresh food (parsley to garnish) or a line linked to none is not said to be at home.
            val keeps = ingredient != null && (negligible || ProbablyAtHome.isSalt(name) || ProbablyAtHome.keeps(section))
            if (seasons && !keeps) continue
            val key = ingredient?.let { ShoppingKey.Ingredient(it.id) } ?: ShoppingKey.Text(Catalogue.normalise(name))
            val need = (if (seasons) seasonings else needs).getOrPut(key) {
                ShoppingNeed(
                    key = key,
                    ingredient = ingredient,
                    name = ingredient?.name ?: name.replaceFirstChar { it.uppercase() },
                    section = section,
                )
            }
            need.recipes += planned.title
            need.addLine(line, factor)
        }
    }
    return ShoppingNeeds(
        needs = needs.values.sortedWith(walkingOrder),
        seasonings = seasonings.values.filter { it.key !in needs }.sortedWith(walkingOrder),
        staples = staples.toList(),
        toTaste = toTaste.toList(),
    )
}

/** Adds the amount of [line], a line of this need's ingredient, times [factor]; one without an amount ("salt to taste") adds none. */
private fun ShoppingNeed.addLine(line: IngredientLine, factor: Double) {
    val amount = line.amount ?: return
    val weight = gramsOf(line, ingredient)
    if (weight != null) grams += weight * factor else gramsKnown = false
    // A portion ("2 bar", issue 351) is weighed, not a piece of what the store sells; one that is gone says its unit.
    val inPortion = ingredient != null && line.inPortionOf(ingredient)
    if (line.dimension == Dimension.COUNT && !inPortion) pieces += amount * factor
    if (inPortion || !line.countsWholeOnes()) addOtherThanPieces()
    // Only a count that adds no weight: one with a weight per piece is in the grams already.
    if (line.unitIsTheIngredient && !inPortion && weight == null) addOwnPieces(amount * factor)
    val unit = line.unit
    if (weight == null && unit != null && (inPortion || !line.unitIsTheIngredient)) addOther(unit, amount * factor)
}

/** The count units that name a whole one of the food; a clove, a slice or a handful is a part of what the shop sells. */
private val wholeUnits = setOf("piece", "whole")

private fun IngredientLine.countsWholeOnes(): Boolean =
    dimension == Dimension.COUNT && (unitIsTheIngredient || unit?.lowercase() in wholeUnits)

/** The weight of a line with an amount, by the ingredient's conversions or else its own; null when it can't be told. */
private fun gramsOf(line: IngredientLine, ingredient: Ingredient?): Double? =
    ingredient?.let { NutritionCalculator.quantityOf(line, it)?.grams } ?: line.baseAmount.takeIf { line.dimension == Dimension.WEIGHT }

/**
 * The order of the walk through the shop, as [shoppingNeeds] gives it: by section, then by name, the
 * name of the ingredient a row is for where it has one. So an own item named by an alias
 * ("Olijfolie") sorts next to the meals' row of its ingredient ("Olive oil"), after it, as the sort
 * keeps the meals' rows first among equals (issue 116).
 */
internal val walkingOrder = compareBy<ShoppingNeed>({ it.section.ordinal }, { (it.ingredient?.name ?: it.name).lowercase() })
