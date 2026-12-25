package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.ShoppingItem
import dev.tobins.mealplanner.api.ShoppingMeasure
import dev.tobins.mealplanner.api.ShoppingProduct
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.nutrition.CountedPart
import dev.tobins.mealplanner.nutrition.NutritionCalculator
import dev.tobins.mealplanner.nutrition.countedPart
import dev.tobins.mealplanner.nutrition.inPortionOf
import dev.tobins.mealplanner.nutrition.unitWord
import dev.tobins.mealplanner.nutrition.values
import dev.tobins.mealplanner.nutrition.wholeUnits
import dev.tobins.mealplanner.recipes.IngredientLine
import dev.tobins.mealplanner.server.ingredients.Catalogue
import dev.tobins.mealplanner.server.ingredients.ShoppingKey
import dev.tobins.mealplanner.server.recipes.RecipeLines
import dev.tobins.mealplanner.shopping.BuyingUnit
import dev.tobins.mealplanner.shopping.ITEM_PORTION_DUTCH
import dev.tobins.mealplanner.shopping.ITEM_PORTION_ENGLISH
import dev.tobins.mealplanner.shopping.MILLILITRES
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

    /**
     * Whether a line counts a part the food has no weight for ([countedPart]): what an offer saves on this row is then not
     * known and not said (issue 799).
     */
    var partUnweighed = false
    var pieces = 0.0

    /** The part of [pieces] counted in the ingredient itself (`2 | onion`) that has no weight, not by another word (`1 bag`). */
    private var ownPieces = 0.0

    /** What could not be converted to grams and is not the ingredient itself, summed per unit as written, scaled. */
    private val others = linkedMapOf<String, Double>()
    val recipes = linkedSetOf<String>()

    private var otherThanBare = false
    private var otherThanPacks = false

    /** The sum of the amounts in [measureUnit], the unit the lines so far share; [mixed] once one does not. */
    private var measureAmount = 0.0
    private var measureUnit: String? = null
    private var measureWritten = false
    private var mixed = false

    /** Meat and fish are asked for by weight, whatever their amounts count or measure. */
    val askedByWeight: Boolean get() = section == ShopSection.MEAT || section == ShopSection.FISH

    /** What every amount of this counts or measures in ([ShoppingRow.measure]); never of what is [askedByWeight]. */
    val measure: ShoppingMeasure?
        get() {
            val unit = measureUnit?.takeUnless { mixed || askedByWeight } ?: return null
            return ShoppingMeasure(measureAmount, unit, drink = unit == MILLILITRES && !measureWritten && isDrink(), asWritten = measureWritten)
        }

    /** A drink by its section; milk and its like are with the dairy, where only a label's values per 100 ml say it pours. */
    private fun isDrink(): Boolean =
        section == ShopSection.DRINKS || (section == ShopSection.DAIRY && ingredient?.values?.basis == FoodBasis.PER_100_ML)

    /** Whether [pieces] says all that is needed: every amount is a bare count of the food ([ShoppingRow.allPieces]). */
    val allPieces: Boolean get() = !otherThanBare && pieces > 0

    /**
     * Whether a pack counted in pieces holds [pieces]: every amount is a bare count or one of containers ("2 cans"), as a
     * part of the food or a word nobody knows is no piece of a pack.
     */
    val countsPacks: Boolean get() = !otherThanPacks && pieces > 0

    /** The total weight, when every use could be converted to grams and there is some. */
    val totalGrams: Double? get() = grams.takeIf { gramsKnown && it > 0 }

    /** The weight of the lines that could be converted, when [totalGrams] is null because other lines could not. */
    val knownGrams: Double? get() = grams.takeIf { !gramsKnown && it > 0 }

    /** `1 bag`, `250 ml`: [others] rounded up to whole units, in the order first met. */
    val otherAmounts: List<String> get() = others.map { (unit, amount) -> "${ceil(amount - 1e-9).toInt()} $unit" }

    /** This need with [share] of each of its amounts. */
    operator fun times(share: Double): ShoppingNeed = ShoppingNeed(key, ingredient, name, section).also {
        it.grams = grams * share
        it.gramsKnown = gramsKnown
        it.partUnweighed = partUnweighed
        it.pieces = pieces * share
        it.ownPieces = ownPieces * share
        others.mapValuesTo(it.others) { (_, amount) -> amount * share }
        it.recipes += recipes
        it.otherThanBare = otherThanBare
        it.otherThanPacks = otherThanPacks
        it.measureAmount = measureAmount * share
        it.measureUnit = measureUnit
        it.measureWritten = measureWritten
        it.mixed = mixed
    }

    /** Adds a count of the ingredient itself, which [pieces] counts too. */
    fun addOwnPieces(amount: Double) {
        ownPieces += amount
    }

    /** Notes an amount that is no bare count; [countsPacks] when a pack's pieces hold it all the same. */
    fun addOtherThanBare(countsPacks: Boolean) {
        otherThanBare = true
        if (!countsPacks) otherThanPacks = true
    }

    /**
     * Adds a line's [amount] in [unit], null for a line that has neither a countable unit nor a volume. [asWritten] when
     * [unit] is the recipe's own word.
     */
    fun addMeasure(unit: String?, amount: Double, asWritten: Boolean = false) {
        if (unit == null || (measureUnit != null && (unit != measureUnit || asWritten != measureWritten))) {
            mixed = true
        } else {
            measureUnit = unit
            measureWritten = asWritten
            measureAmount += amount
        }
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
 * What some recipes need, in walking order, with the to-taste names they use set apart. [seasonings] is what
 * only seasons, which is no row unless the account wants to buy it (issue 782): the negligible ingredients, and Salt and
 * other foods that keep ([ProbablyAtHome.keeps]), or that the account set something for, where they are used "to taste",
 * without an amount. One that has a need is not among them.
 */
class ShoppingNeeds(val needs: List<ShoppingNeed>, val seasonings: List<ShoppingNeed>, val toTaste: List<String>)

/**
 * What [recipes] need. Each is scaled to its portions; what is used "to taste" is left out and only named as a
 * reminder; water is left out without a word, as it comes from the tap. Needs come in the
 * order of the walk through the shop, by section ([sectionOf], by ingredient id) and then by name. [foodNamed] looks a
 * line's text up in the account's catalogue, which tells a count of the food itself (`2 | rode ui`) from one in a word
 * (`2 | handvol`). A line of no ingredient that says one of its foods in other words counts for that food
 * ([withOtherWords]). [always] are the foods the account always has at home or always buys (issue 784), by id: those are
 * named also where a fresh one is only used "to taste" (parsley to garnish), so that the list can put them where they go.
 */
fun shoppingNeeds(
    recipes: List<PlannedRecipe>,
    lines: Map<Long, RecipeLines>,
    sectionOf: Map<Long, ShopSection>,
    foodNamed: (IngredientLine) -> Ingredient?,
    always: Set<Long> = emptySet(),
): ShoppingNeeds {
    val needs = linkedMapOf<ShoppingKey, ShoppingNeed>()
    val seasonings = linkedMapOf<ShoppingKey, ShoppingNeed>()
    val toTaste = sortedSetOf<String>()
    for (planned in recipes) {
        val recipe = lines[planned.recipeId] ?: continue
        val factor = planned.portions / recipe.servings
        for ((line, ingredient) in withOtherWords(recipe.lines, foodNamed)) {
            val name = ingredient?.name ?: IngredientLine.coreText(line.ingredientText)
            if (ProbablyAtHome.isWater(name)) continue
            val negligible = ingredient?.negligible == true
            val seasons = negligible || (line.amount == null && NutritionCalculator.isSeasoning(line.ingredientText, ingredient))
            if (seasons) toTaste += name
            val section = ingredient?.let { sectionOf[it.id] } ?: ShopSection.OTHER
            // Used "to taste", a fresh food (parsley to garnish) or a line linked to none is not said to be at home.
            val keeps = ingredient != null &&
                (negligible || ingredient.id in always || ProbablyAtHome.isSalt(name) || ProbablyAtHome.keeps(section))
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
            val namesFood = ingredient == null || foodNamed(line.copy(ingredientId = null))?.id == ingredient.id
            need.addLine(line, factor, namesFood)
        }
    }
    return ShoppingNeeds(
        needs = needs.values.sortedWith(walkingOrder),
        seasonings = seasonings.values.filter { it.key !in needs }.sortedWith(walkingOrder),
        toTaste = toTaste.toList(),
    )
}

/**
 * Adds the amount of [line], a line of this need's ingredient, times [factor]; one without an amount ("salt to taste") adds
 * none. [namesFood] says that the line's unit, if it is one the parser does not know, is the food's own name.
 */
private fun ShoppingNeed.addLine(line: IngredientLine, factor: Double, namesFood: Boolean) {
    val amount = line.amount ?: return addMeasure(null, 0.0)
    // A portion ("2 bar", issue 351) is weighed, not a piece of what the store sells; one that is gone says its unit. The
    // portion of a product sold one by one is that piece.
    val inAnyPortion = ingredient != null && line.inPortionOf(ingredient)
    val inPortion = inAnyPortion && line.unitWord !in itemPortionWords
    val part = ingredient?.takeUnless { inAnyPortion }?.let { partToSay(line, it) }
    val weight = gramsOf(line, ingredient)
    if (weight != null) grams += weight * factor else gramsKnown = false
    if (part != null && weight == null) partUnweighed = true
    // A part of a food whose weight per piece is a whole one's is no piece of it, to be counted or packed as one.
    val lessThanAPiece = part != null && weight == null && ingredient.gramsPerPiece != null
    if (line.dimension == Dimension.COUNT && !inPortion && !lessThanAPiece) pieces += amount * factor
    val bare = part == null && !inPortion && line.isBareCount(namesFood, askedByWeight)
    if (!bare) addOtherThanBare(countsPacks = part == null && !inPortion && line.isContainerCount())
    // Only a count that adds no weight: one with a weight per piece is in the grams already.
    val own = bare && line.unitIsTheIngredient
    if (own && weight == null) addOwnPieces(amount * factor)
    val unit = part?.written ?: line.unit
    if (weight == null && unit != null && !own) addOther(unit, amount * factor)
    if (part != null) addPart(part, amount * factor) else addMeasureOf(line, bare, inPortion, factor)
}

/** Adds [amount] of [part], in the recipe's own word where the list has no unit for it. */
private fun ShoppingNeed.addPart(part: CountedPart, amount: Double) =
    addMeasure(part.part.unit?.key ?: part.written.lowercase(), amount, asWritten = part.part.unit == null)

/**
 * Adds [line]'s volume, or its count in the word it is written with, which a portion of that name ("can") is too: a
 * [BuyingUnit] by its key, another word as written. A bare count has no such word.
 */
private fun ShoppingNeed.addMeasureOf(line: IngredientLine, bare: Boolean, inPortion: Boolean, factor: Double) {
    val millilitres = line.baseAmount.takeIf { line.dimension == Dimension.VOLUME && !inPortion }
    if (millilitres != null) return addMeasure(MILLILITRES, millilitres * factor)
    val amount = (line.amount ?: 0.0) * factor
    val word = line.unitWord.takeIf { line.dimension == Dimension.COUNT && !bare && it !in wholeWords && it.isNotEmpty() }
    val known = word?.let(BuyingUnit::of)
    addMeasure(known?.key ?: word, amount, asWritten = word != null && known == null)
}

/** The names of the portion of a product sold one by one, which counts whole ones. */
private val itemPortionWords = setOf(ITEM_PORTION_ENGLISH, ITEM_PORTION_DUTCH)

/** The words that count whole ones of a food: pieces, sizes and the portion of a single item. */
internal val wholeWords = wholeUnits + itemPortionWords

/** A fillet is a whole one of the meat and fish, which the counter sells by the fillet. */
private val filletWords = setOf("fillet", "fillets", "filet", "filets")

/**
 * Whether the line counts whole ones of the food and says no more: without a unit, with a word for that ([wholeWords]), or
 * with the food's own name ([namesFood], `2 | onion`). Any other word is said with the count, whether or not this version
 * knows it (issue 793): a list of the words for parts is never complete. Of meat and fish ([byWeight]) a fillet is a whole
 * one too, said next to the weight.
 */
private fun IngredientLine.isBareCount(namesFood: Boolean, byWeight: Boolean): Boolean =
    dimension == Dimension.COUNT &&
        (unitWord.isEmpty() || unitWord in wholeWords || (byWeight && unitWord in filletWords) ||
            (unitIsTheIngredient && namesFood && BuyingUnit.of(unitWord) == null))

/** A count of containers the parser reads as the food itself ("2 cans"): a pack counted in pieces holds them (issue 783). */
private fun IngredientLine.isContainerCount(): Boolean = unitIsTheIngredient && BuyingUnit.of(unitWord)?.part == false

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
