package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.recipes.IngredientLine
import dev.tobins.mealplanner.recipes.parseAmount
import dev.tobins.mealplanner.units.Dimension

/*
 * Lines that say a food in other words ("juice of 1 lime", "1-inch knob of ginger"), read for the shopping list alone
 * (issue 785). The list is about what to buy, where the juice of a lime is a lime; nutrition and cost go on by the lines
 * as they resolve, as the white of an egg is not a whole egg. So this is no part of `Catalogue.resolver`.
 */

/** A part of a food a line takes. Different parts in one recipe come from the same ones. */
enum class FoodPart { JUICE, ZEST, WHITE, YOLK }

/** What a line in other words says of the food to buy. */
data class OtherWords(
    /** The food's words, to look up in the catalogue ("lime", "scallion"). */
    val food: String,
    val amount: Double?,
    /** What [amount] counts when it is no whole food: `knob`, `piece` or `bunch`; null for whole ones. */
    val measure: String? = null,
    /** The parts of the food the line takes; empty when it names none. */
    val parts: Set<FoodPart> = emptySet(),
    /** The words with the part's among them ("scallion whites"), which may be a food of their own and then go first. */
    val named: String? = null,
)

/**
 * What [line] says in other words; null when it says nothing in a way known here, or names more than one food. Read are
 * a part of a number of foods ("zest of 1 orange", "sap van 1 limoen"), a piece or bunch of a food ("4 cm piece
 * ginger") and the whites of a food ("egg whites", "scallion whites"). A weight or a volume is left alone: 2 tbsp of
 * juice is no number of limes. So is "orange juice", which names a drink rather than oranges.
 *
 * A line that starts with a number and has no unit is stored as that many `piece`s of the rest (`PlainLines`), so that
 * unit says no more than none: the words after it may name the measure ("1 | piece | thumb-sized piece of ginger").
 */
fun otherWords(line: IngredientLine): OtherWords? {
    if (line.dimension == Dimension.WEIGHT || line.dimension == Dimension.VOLUME) return null
    if (otherInANote.containsMatchIn(line.ingredientText.lowercase())) return null
    // The unit of the line's own field ("1 | bunch | scallion whites"); not one that names the food.
    val field = line.unit?.takeUnless { line.unitIsTheIngredient }?.lowercase()
    val unit = field?.takeUnless { it == PIECE }
    if (unit != null && unit !in measures) return null
    val core = IngredientLine.coreText(line.ingredientText)
    // "4 cm piece ginger" is stored as 4 pieces of "cm piece ginger": the number is the piece's length, not a count.
    val afterLength = if (field == PIECE) lengthBefore.matchEntire(core)?.groupValues?.get(1) else null
    val text = afterLength ?: core
    val counted = line.amount.takeIf { afterLength == null }
    val read = (if (unit == null) partOf(text) else null) ?: measured(text, unit)
    if (read == null || severalFoods.containsMatchIn(read.food)) return null
    // An amount both in the line's field and in its words ("2 | | juice of 1 lime") is not one to guess about.
    if (counted != null && read.amount != null) return null
    return read.copy(amount = counted ?: read.amount ?: 1.0.takeIf { read.measure != null })
}

/**
 * [lines] of one recipe, where each that resolved to no ingredient but says one of [find]'s foods in other words is a
 * line of that food in the amount it names. The parts of a food come from the same ones: the amounts of each part are
 * added up, and the part that needs most says how many to buy. A line [find] knows no food for stays as it is.
 */
fun withOtherWords(
    lines: List<Pair<IngredientLine, Ingredient?>>,
    find: (IngredientLine) -> Ingredient?,
): List<Pair<IngredientLine, Ingredient?>> {
    val others = mutableListOf<Pair<IngredientLine, Ingredient?>>()
    val parts = linkedMapOf<Pair<Long, String?>, PartsOfAFood>()
    for ((line, ingredient) in lines) {
        val read = if (ingredient == null) otherWords(line) else null
        val named = read?.named?.let { find(line.saying(it)) }
        val food = named ?: read?.let { find(line.saying(it.food)) }
        when {
            read == null || food == null -> others += line to ingredient
            named != null -> others += line.of(read.named, read.amount, read.measure) to named
            read.parts.isEmpty() -> others += line.of(read.food, read.amount, read.measure) to food
            else -> parts.getOrPut(food.id to read.measure) { PartsOfAFood(line, read, food) }.add(read)
        }
    }
    return others + parts.values.map { it.line() to it.food }
}

/** What one recipe takes of the parts of [food], counted in one measure. */
private class PartsOfAFood(private val first: IngredientLine, private val read: OtherWords, val food: Ingredient) {
    private val amounts = mutableMapOf<FoodPart, Double>()

    fun add(part: OtherWords) {
        val amount = part.amount ?: return
        part.parts.forEach { amounts.merge(it, amount, Double::plus) }
    }

    fun line() = first.of(read.food, amounts.values.maxOrNull(), read.measure)
}

/** A line of the words [food] alone, for the catalogue to look up. */
private fun IngredientLine.saying(food: String) = IngredientLine(null, null, null, null, food, group)

/**
 * The line that says [amount] of [food] as a line written so would: whole ones with the food as its unit, which the list
 * counts as pieces ("1 | lime |"), or a number of [measure]s of it.
 */
private fun IngredientLine.of(food: String, amount: Double?, measure: String?) =
    IngredientLine(amount, measure ?: food, Dimension.COUNT, null, if (measure == null) "" else food, group)

/** "juice of 1 lime", "zest and juice of 1/2 lemon", "eiwit van 1 ei". */
private fun partOf(text: String): OtherWords? {
    val match = partOfPattern.matchEntire(text) ?: return null
    val (first, second, amount, food) = match.destructured
    val parts = listOf(first, second).filter { it.isNotEmpty() }.mapTo(HashSet()) { partWords.getValue(it) }
    return OtherWords(food, amountOf(amount) ?: return null, parts = parts)
}

/**
 * "1-inch knob of ginger", "1 bunch scallion whites", "2 egg whites"; [unit] is the measure when the line's own field
 * gave it. Null when [text] has neither a measure nor whites.
 */
private fun measured(text: String, unit: String?): OtherWords? {
    val match = measurePattern.matchEntire(text)?.takeIf { unit == null }
    val (amountText, rest) = match?.let { it.groupValues[1] to it.groupValues[3] }
        ?: amountPattern.matchEntire(text)?.let { it.groupValues[1] to it.groupValues[2] }
        ?: ("" to text)
    val measure = (match?.groupValues?.get(2) ?: unit)?.let(measures::getValue)
    val amount = if (amountText.isEmpty()) null else amountOf(amountText) ?: return null
    val whites = whitesPattern.matchEntire(rest)
    return when {
        whites != null -> OtherWords(whites.groupValues[1], amount, measure, setOf(FoodPart.WHITE), named = rest)
        match != null -> OtherWords(rest, amount, measure)
        else -> null
    }
}

/** The number an [AMOUNT] says; the "a" of "1/2 a lemon" adds nothing to it. */
private fun amountOf(text: String): Double? {
    wholeAndFraction.matchEntire(text)?.let { return it.groupValues[1].toDouble() + amountWords.getValue(it.groupValues[2]) }
    return amountWords[text] ?: text.removeSuffix(" an").removeSuffix(" a").let { amountWords[it] ?: parseAmount(it) }
}

/** "1½" and "1 ½". */
private val wholeAndFraction = Regex("(\\d+) ?([½¼¾])")

private val amountWords = mapOf(
    "a" to 1.0, "an" to 1.0, "one" to 1.0, "een" to 1.0,
    "half" to 0.5, "half a" to 0.5, "half an" to 0.5, "a half" to 0.5, "halve" to 0.5, "een halve" to 0.5,
    "½" to 0.5, "¼" to 0.25, "¾" to 0.75,
)

private val partWords = mapOf(
    "juice" to FoodPart.JUICE, "sap" to FoodPart.JUICE,
    "zest" to FoodPart.ZEST, "zeste" to FoodPart.ZEST, "rasp" to FoodPart.ZEST, "schil" to FoodPart.ZEST,
    "white" to FoodPart.WHITE, "whites" to FoodPart.WHITE, "egg white" to FoodPart.WHITE, "egg whites" to FoodPart.WHITE,
    "eiwit" to FoodPart.WHITE, "eiwitten" to FoodPart.WHITE, "wit" to FoodPart.WHITE,
    "yolk" to FoodPart.YOLK, "yolks" to FoodPart.YOLK, "egg yolk" to FoodPart.YOLK, "egg yolks" to FoodPart.YOLK,
    "eidooier" to FoodPart.YOLK, "eidooiers" to FoodPart.YOLK, "dooier" to FoodPart.YOLK, "dooiers" to FoodPart.YOLK,
    "eigeel" to FoodPart.YOLK,
)

/** The unit of a count, also of one written without a unit. */
private const val PIECE = "piece"

/** Each measure as written, and the unit its line gets. */
private val measures = mapOf(
    "knob" to "knob", "piece" to "piece", "pieces" to "piece", "stuk" to "piece", "stuks" to "piece", "stukje" to "piece",
    "stukjes" to "piece", "bunch" to "bunch", "bunches" to "bunch", "bos" to "bunch", "bosje" to "bunch", "bosjes" to "bunch",
)

private const val AMOUNT =
    "\\d+ \\d+/\\d+|\\d+ ?[½¼¾]|(?:\\d+/\\d+|[½¼¾])(?: an?(?= ))?|\\d+(?:[.,]\\d+)?|half an|half a|a half|een halve|halve|half|an|a|one|een"

/** How big a piece is ("1-inch", "4 cm", "thumb-size"), which says nothing about what to buy. */
private const val SIZE = "(?:\\d+(?:[.,]\\d+)?[- ]?(?:inch|cm)|thumb[- ]sized?|duimgrote?)"

private val measurePatternWords = measures.keys.sortedByDescending { it.length }.joinToString("|")

/** A unit of length left before a measure, its number taken as the line's amount: "cm piece ginger". */
private val lengthBefore = Regex("(?:inch|cm) ((?:$measurePatternWords) .+)")

private val partPattern = partWords.keys.sortedByDescending { it.length }.joinToString("|")

private val partOfPattern = Regex(
    "(?:(?:the|het|de) )?(?:(?:freshly squeezed|freshly grated|finely grated|fresh|grated|vers geperste?|geraspte) )?" +
        "($partPattern)(?: (?:and|en|&) (?:the )?(?:(?:grated|geraspte) )?($partPattern))? (?:of|from|van|uit) " +
        "($AMOUNT) (.+)",
)

private val measurePattern =
    Regex("(?:($AMOUNT) )?(?:$SIZE )?($measurePatternWords)(?: of| van)? (.+)")

private val amountPattern = Regex("($AMOUNT) (.+)")

/** "egg whites", "scallion whites": the white part of what stands before. */
private val whitesPattern = Regex("(.+) whites?")

/** "lime or lemon", "salt and pepper": words for more than one food. Dutch "of" is "or", and the English one joins two. */
private val severalFoods = Regex(" (?:or|of|and|en) |[&/+]")

/** A bracket or what follows a comma that names another food: "juice of 1 lime (or lemon)". */
private val otherInANote = Regex("[(,]\\s*(?:(?:or|of|and|en|plus)\\b|\\+)")
