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

    /** A rib of celery is 40 to 60 g. The ribs of meat are no part of one ([countedPart]). */
    RIB(BuyingUnit.RIB, 60.0),

    /** A floret of broccoli or cauliflower is 10 to 30 g. */
    FLORET(BuyingUnit.FLORET, 30.0),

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
 * The part of [food] this line counts: its unit (`3 | sticks | celery`), or else the one its text counts ([partCountedIn]:
 * "3 sticks celery" and "3 celery sticks", which a line without a unit keeps in its text). Null when it counts whole ones,
 * something else ("1 bag") or nothing; and when the food's own name has the part: "2 bay leaves" are whole ones of Bay leaf.
 * A rib of meat is what is sold, so of meat none is a part.
 */
fun IngredientLine.countedPart(food: Ingredient): CountedPart? {
    if (dimension != Dimension.COUNT) return null
    val written = unit?.takeIf { PartOfFood.of(it) != null }
        ?: when {
            unitWord in wholeUnits -> partCountedIn(item)
            unitIsTheIngredient -> partCountedIn(ingredientText)
            else -> null
        }
        ?: return null
    val part = partIn(written)!!
    if (part == PartOfFood.RIB && food.food?.groupEn in meat) return null
    return CountedPart(part, written).takeIf { food.name.split(notLetters).none { partIn(it) == part } }
}

/**
 * The word for the part that the number before [text] counts; null when it counts something else. That is the first word
 * for a part, wherever it stands among the food and what describes either ("thin slices cucumber", "thick cut ham slices"),
 * as long as nothing before it ends what is counted ([endsTheCount]): of "cucumber in thin slices" the cucumber is counted,
 * and the slices are what becomes of it. A container before it is counted itself ("bottle of lemon slices").
 */
private fun partCountedIn(text: String): String? {
    val words = countedPhrase(text).split(' ')
    for ((at, word) in words.withIndex()) {
        if (endsTheCount(words, at)) return null
        if (partIn(word) != null && !isSomethingElse(words, at)) return word
        if (BuyingUnit.of(word)?.part == false) return null
    }
    return null
}

/** [text] up to the note after it, past a comma that only parts what describes ("long, thin sticks celery"). */
private fun countedPhrase(text: String): String {
    val notes = text.lowercase().replace(brackets, " ").replace(slash, " or ").split(noteMarks).map { it.trim().replace(spaces, " ") }
    val counted = notes.indexOfFirst { note -> note.split(' ').any { it !in describing } }
    return notes.take(counted + 1).joinToString(" ")
}

/** Whether what the number counts ends at the word [at]: what follows says what it is made into, for or with, or is a second amount. */
private fun endsTheCount(words: List<String>, at: Int): Boolean {
    val word = words[at]
    val before = words.getOrNull(at - 1)
    val next = words.getOrNull(at + 1).orEmpty()
    return when (word) {
        // "1 in thick slices" are inches, and "2 to 3 cm sticks" a length.
        in madeInto -> before == null || !before.first().isDigit()
        // "2 extra thin slices" are slices, "1 lemon plus extra slices" and "1 cucumber about 10 slices" a whole one.
        in andMore -> before != null
        // "1 cucumber or 10 slices", "1 celery and leaves"; but "lemon and lime wedges" are wedges.
        in joining -> before != null && (next.firstOrNull()?.isDigit() == true || partIn(next) != null)
        else -> false
    }
}

/** "1 green leaf lettuce" and "flat leaf parsley" are kinds of the food, not leaves of it. */
private fun namesAKindOfLeaf(words: List<String>, at: Int): Boolean =
    words[at] == "leaf" && words.getOrNull(at - 1) in kindsOfLeaf && words.getOrNull(at + 1).let { it != null && it != "of" }

/** Whether the part's word at [at] is here no part that the number counts. */
private fun isSomethingElse(words: List<String>, at: Int): Boolean =
    namesAKindOfLeaf(words, at) || namesACutOfMeat(words, at) || countsTheHead(words, at)

/** "spare ribs", "rib eye" and "rib of beef" are cuts of meat, also where the food does not say that it is meat. */
private fun namesACutOfMeat(words: List<String>, at: Int): Boolean =
    partIn(words[at]) == PartOfFood.RIB &&
        (words.getOrNull(at - 1) in cutBefore || words.getOrNull(at + 1) in cutAfter ||
            (words.getOrNull(at + 1) == "of" && words.getOrNull(at + 2) in animals))

/** "1 head broccoli florets" counts the head, which its florets are. */
private fun countsTheHead(words: List<String>, at: Int): Boolean =
    partIn(words[at]) == PartOfFood.FLORET && words.take(at).any { it in heads }

/** The part [word] writes, also as the end of a Dutch compound ("komkommerplakjes", "selderijstengels"); null for none. */
private fun partIn(word: String): PartOfFood? =
    PartOfFood.of(word) ?: compoundEnds.firstOrNull { word.lowercase().endsWith(it) }?.let(PartOfFood::of)

/** Dutch words for parts that end a compound with the food; only those that end no other word for something to eat. */
private val compoundEnds = listOf(
    "plakje", "plakjes", "plakken", "schijfje", "schijfjes", "schijven", "sneetje", "sneetjes", "partje", "partjes",
    "teentje", "teentjes", "stengel", "stengels", "blad", "blaadje", "blaadjes", "bladeren", "takje", "takjes", "stokje", "stokjes",
    "roosje", "roosjes",
)

private val madeInto = setOf(
    "in", "into", "to", "tot", "for", "voor", "as", "als", "with", "met", "without", "zonder", "from", "uit", "on", "op", "per",
    "including", "inclusief", "incl",
)
private val andMore = setOf("plus", "extra", "about", "approx", "approximately", "ca", "circa", "ongeveer", "makes", "=")
private val joining = setOf("and", "en", "or", "of", "&", "+")
private val kindsOfLeaf = setOf("loose", "oak", "green", "red", "flat", "curly", "baby", "broad", "young")

/** NEVO's groups whose ribs are the thing that is sold. */
private val meat = setOf("Meat and poultry", "Cold meat cuts")
private val animals = setOf("beef", "pork", "lamb", "veal")
private val cutBefore = animals + setOf("spare", "short", "back", "prime")
private val cutAfter = setOf("eye", "chop", "chops", "steak", "steaks", "roast")
private val heads = setOf("head", "heads", "crown", "crowns")

/** Words that only describe, so that a comma after them is not the start of a note. */
private val describing = setOf(
    "thin", "thick", "long", "short", "wide", "large", "big", "medium", "small", "fresh", "ripe", "nice",
    "dun", "dunne", "dik", "dikke", "lang", "lange", "kort", "korte", "brede", "groot", "grote", "klein", "kleine", "vers", "verse", "rijpe", "mooie",
)

private val brackets = Regex("\\(.*?\\)")
private val noteMarks = Regex("[,;:]| [-–—] ")
private val spaces = Regex("\\s+")

/** A slash between words, not the one of a fraction. */
private val slash = Regex("(?<!\\d)/|/(?!\\d)")

private val notLetters = Regex("[^\\p{L}]+")

/** The portion of [this] that names [part], in any of its words and both languages; null for none. */
internal fun Ingredient.portionOf(part: PartOfFood): Portion? = portions.firstOrNull { PartOfFood.of(it.name) == part }

/** True when a line of [part] of [this] weighs its weight per piece: a piece is that part, and no portion of that name was removed. */
internal fun Ingredient.pieceIs(part: PartOfFood): Boolean =
    removedPortions.none { PartOfFood.of(it) == part } && part.isPieceOf(this)
