package dev.tobins.mealplanner.app.shopping

import dev.tobins.mealplanner.api.ShoppingAlways
import dev.tobins.mealplanner.api.ShoppingPacks
import dev.tobins.mealplanner.api.ShoppingProduct
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.FormatLocale
import dev.tobins.mealplanner.app.ui.dealText
import dev.tobins.mealplanner.app.ui.formatAmount
import dev.tobins.mealplanner.app.ui.formatEuro
import dev.tobins.mealplanner.app.ui.shortName
import dev.tobins.mealplanner.pricing.PackSize
import dev.tobins.mealplanner.shopping.BuyingUnit
import dev.tobins.mealplanner.shopping.MILLILITRES
import dev.tobins.mealplanner.shopping.ShopSection
import dev.tobins.mealplanner.shopping.roundedUpGrams
import dev.tobins.mealplanner.shopping.saysPiecesAlone
import dev.tobins.mealplanner.shopping.wholePieces
import kotlin.math.roundToInt

// The words of a row of the shopping list: what to pick up (issue 783), and what the picks need. An amount never breaks
// between its number and its unit, so the spaces inside one are non-breaking.

private const val NBSP = '\u00A0'

private fun String.unbroken(): String = replace(' ', NBSP)

/** Between dots, a line breaking only after one. */
private fun List<String>.dotted(): String = joinToString("$NBSP· ")

/** `450 g`, `1.4 kg`: a weight the way the list writes it. */
fun weightText(grams: Double, locale: FormatLocale): String =
    if (grams >= 1000) "${formatAmount(grams / 1000, locale)}${NBSP}kg" else "${grams.roundToInt()}${NBSP}g"

/** `3`: a count of pieces, rounded up, as nobody buys 1.5 onions. */
private fun piecesText(pieces: Double): String = wholePieces(pieces).toString()

/** `80 ml`, `1.4 l`: a volume the way the list writes it. */
private fun volumeText(millilitres: Double, locale: FormatLocale): String = if (millilitres >= 1000) {
    "${formatAmount(millilitres / 1000, locale)}${NBSP}l"
} else {
    "${millilitres.roundToInt().coerceAtLeast(1)}${NBSP}ml"
}

/** The container or part the row's amounts are all counted in; null for none this app knows. */
private val ShoppingRow.buyingUnit: BuyingUnit? get() = measure?.takeUnless { it.asWritten }?.let { BuyingUnit.fromKey(it.unit) }

/** `5 cloves`, `1 can`, `2 handvol`: the row's count of its [buyingUnit] or of the recipes' own word, rounded up. */
private fun ShoppingRow.countedText(strings: Strings): String? {
    val measured = measure ?: return null
    val count = wholePieces(measured.amount)
    if (measured.asWritten) return "$count ${measured.unit}".unbroken()
    return buyingUnit?.let { strings.plural(wordsOf(it), count).unbroken() }
}

/**
 * The words for this row's [unit]. The sticks of a plant that grows in stalks have their own: Dutch says "stengels
 * bleekselderij", and keeps "stokjes" for a little stick such as cinnamon.
 */
private fun ShoppingRow.wordsOf(unit: BuyingUnit): ShoppingPlural {
    val stalks = unit == BuyingUnit.STICK && name.lowercase().split(notLetters).any { it in stalkedPlants }
    return if (stalks) ShoppingPlural.PLANT_STICKS else unit.words()
}

/** The plants whose sticks are stalks, in English and Dutch; "knolselderij" (celeriac) is none of them. */
private val stalkedPlants = setOf(
    "celery", "selderij", "selderie", "bleekselderij", "bleekselderie", "rhubarb", "rabarber", "lemongrass", "citroengras", "sereh",
)

private val notLetters = Regex("[^\\p{L}]+")

/**
 * The pieces a pack counted in pieces is held against: those of a row of bare counts, and of containers, which the server
 * counts such packs from too.
 */
private val ShoppingRow.piecesInPacks: Double? get() = pieces?.takeIf { allPieces || buyingUnit?.part == false }

private fun BuyingUnit.words(): ShoppingPlural = when (this) {
    BuyingUnit.CAN -> ShoppingPlural.CANS
    BuyingUnit.JAR -> ShoppingPlural.JARS
    BuyingUnit.BOTTLE -> ShoppingPlural.BOTTLES
    BuyingUnit.PACK -> ShoppingPlural.PACKS
    BuyingUnit.BAG -> ShoppingPlural.BAGS
    BuyingUnit.CLOVE -> ShoppingPlural.CLOVES
    BuyingUnit.SLICE -> ShoppingPlural.SLICES
    BuyingUnit.SPRIG -> ShoppingPlural.SPRIGS
    BuyingUnit.SHEET -> ShoppingPlural.SHEETS
    BuyingUnit.BUNCH -> ShoppingPlural.BUNCHES
    BuyingUnit.STALK -> ShoppingPlural.STALKS
    BuyingUnit.HANDFUL -> ShoppingPlural.HANDFULS
    BuyingUnit.PINCH -> ShoppingPlural.PINCHES
    BuyingUnit.STICK -> ShoppingPlural.STICKS
    BuyingUnit.KNOB -> ShoppingPlural.KNOBS
    BuyingUnit.LEAF -> ShoppingPlural.LEAVES
    BuyingUnit.RIB -> ShoppingPlural.RIBS
    BuyingUnit.FLORET -> ShoppingPlural.FLORETS
    BuyingUnit.TUB -> ShoppingPlural.TUBS
    BuyingUnit.BOX -> ShoppingPlural.BOXES
    BuyingUnit.CARTON -> ShoppingPlural.CARTONS
    BuyingUnit.TUBE -> ShoppingPlural.TUBES
}

/** The row's volume in millilitres, when all its amounts are one: what a drink without a pack says. */
private val ShoppingRow.millilitres: Double? get() = measure?.takeIf { it.unit == MILLILITRES && !it.asWritten }?.amount

/** The known weight, the count and [ShoppingRow.otherAmounts], which could not be weighed, as one sum. */
private fun ShoppingRow.sumText(weight: String?): String =
    (listOfNotNull(weight, ownPieces?.let(::piecesText)) + otherAmounts.map { it.unbroken() }).joinToString("$NBSP+ ")

/**
 * The amount as the recipes have it: `3 · 330 g`, `450 g`, `2`, `200 g + 2 + 1 bag`, `250 ml`, or empty when they give no
 * quantity. What could not be weighed ([ShoppingRow.otherAmounts]) follows the known weight, with the count of the
 * ingredient itself between ([ShoppingRow.ownPieces]); the piece count is left out then, as it would count those amounts a
 * second time. A bought row no pick needs any more says what was bought.
 */
private fun ShoppingRow.exactAmount(locale: FormatLocale): String {
    if (noLongerNeeded) {
        return listOfNotNull(boughtPieces?.let(::piecesText), boughtGrams?.let { weightText(it, locale) }).dotted()
    }
    val weight = (grams ?: knownGrams)?.let { weightText(it, locale) }
    if (otherAmounts.isNotEmpty()) return sumText(weight)
    return listOfNotNull(pieces?.let(::piecesText), weight).dotted()
}

/** Whether one asks for this food by its weight, also when the recipes count it: what the butcher and fishmonger sell. */
private val ShoppingRow.soldByWeight: Boolean get() = category == ShopSection.MEAT.title || category == ShopSection.FISH.title

/**
 * The amount of a row without packs: its containers or parts, the volume of a drink, else [roundedSum]. A volume is rounded
 * up by the steps of a weight.
 */
private fun ShoppingRow.roundedAmount(strings: Strings): String =
    countedText(strings)
        ?: millilitres?.takeIf { measure?.drink == true }?.let { volumeText(roundedUpGrams(it), strings.locale) }
        ?: roundedSum(strings.locale)

/**
 * The weight rounded up to one that can be asked for. A row counted in whole ones says
 * its count alone, as the weight would say the same again; a count of only part of a row (cloves, or partly by weight) is
 * left out beside its weight.
 */
private fun ShoppingRow.roundedSum(locale: FormatLocale): String {
    val weight = (grams ?: knownGrams)?.let { weightText(roundedUpGrams(it), locale) }
    val count = pieces?.takeIf { allPieces }?.let(::piecesText)
    return when {
        count != null -> listOfNotNull(count, weight.takeIf { soldByWeight }).dotted()
        otherAmounts.isNotEmpty() -> sumText(weight)
        else -> weight ?: pieces?.let(::piecesText).orEmpty()
    }
}

/** A pack of one piece, which is no size to say: "per stuk", "per piece", "1 stuk". */
private val onePiece = Regex("""\bper\s+(stuk|st|piece)\b|^\s*1\s*(stuk|st|piece)\.?\s*$""", RegexOption.IGNORE_CASE)

/** A size that counts several itself: "3 x 7 g", "4-pack à 1 liter". */
private val severalInOne = Regex("""\d\s*[x×]\s*\d|-pack|\sà\s""", RegexOption.IGNORE_CASE)

/** `2 × 350 g`, `2 × (3 x 7 g)`, or `3` alone for a food sold by the piece. */
private fun packsText(count: Int, size: String): String = when {
    onePiece.containsMatchIn(size) -> count.toString()
    severalInOne.containsMatchIn(size) -> "$count × ($size)"
    else -> "$count × $size"
}.unbroken()

/**
 * What to pick up for the row: its pieces alone for loose fruit and vegetables, else its packs, else the amount rounded up
 * ([roundedAmount]); empty when the recipes give no quantity. A bought row no pick needs any more says what was bought.
 */
internal fun ShoppingRow.amountText(strings: Strings): String {
    val locale = strings.locale
    val count = pieces
    val packs = pickUp
    return when {
        noLongerNeeded -> exactAmount(locale)
        count != null && saysPiecesAlone() -> piecesText(count)
        packs != null -> packsText(packs.count, packs.size)
        else -> roundedAmount(strings)
    }
}

/**
 * Whether these packs hold just what the row needs, so that saying the need too would add nothing: in pieces for a row
 * counted in whole ones and a pack that counts them, in volume for a pack sold so of which the server says what the row
 * takes ([ShoppingRow.neededMillilitres]), else by weight. A pack by volume never holds exactly a weight: the app does not
 * know the food's density.
 */
private fun ShoppingPacks.holdExactly(row: ShoppingRow): Boolean {
    val whole = row.piecesInPacks
    val packPieces = PackSize.pieces(size)
    if (whole != null && packPieces != null) return wholePieces(whole) == count * packPieces
    val volume = row.neededMillilitres
    if (volume != null) {
        val packVolume = PackSize.millilitres(size) ?: return false
        return (count * packVolume).roundToInt() == volume.roundToInt()
    }
    val grams = row.grams ?: return false
    val packGrams = PackSize.grams(size)?.takeUnless { PackSize.isVolume(size) } ?: return false
    return (count * packGrams).roundToInt() == grams.roundToInt()
}

/**
 * What the picks need, to hold against packs of [size]: in parts where the row counts them, in volume for a pack sold by
 * it ([ShoppingRow.neededMillilitres]), in pieces where the pack counts them and the row is counted in whole ones, else the exact weight, or the
 * pieces when there is none.
 */
private fun ShoppingRow.needAgainst(size: String, strings: Strings): String {
    if (buyingUnit?.part == true) countedText(strings)?.let { return it }
    val locale = strings.locale
    neededMillilitres?.let { return volumeText(it, locale) }
    val whole = piecesInPacks
    val weight = grams ?: knownGrams
    return when {
        whole != null && PackSize.pieces(size) != null -> piecesText(whole)
        otherAmounts.isNotEmpty() && !allPieces -> exactAmount(locale)
        weight != null -> weightText(weight, locale)
        else -> pieces?.let(::piecesText).orEmpty()
    }
}

/**
 * The need under a row with a product taken for its food, whose title says no amount. Loose fruit and vegetables say their
 * pieces, also when the pack holds just those, so that the row always says how many to take; packs that could not be counted
 * leave the amount of a row without a pack.
 */
private fun ShoppingRow.needOfProduct(product: ShoppingProduct, strings: Strings): String? {
    val count = pieces
    if (count != null && saysPiecesAlone()) return piecesText(count)
    val packs = product.packs ?: return roundedAmount(strings)
    val size = product.packSize.orEmpty()
    return if (ShoppingPacks(packs, size).holdExactly(this)) null else needAgainst(size, strings)
}

/**
 * The need of a row whose amount the title leaves open: one in packs, or one with a taken product. Null for a row whose
 * title is the need already, rounded up or in pieces, and when the packs are just what is needed.
 */
internal fun ShoppingRow.need(strings: Strings): String? {
    if (noLongerNeeded) return null
    val chosen = product
    val amount = if (chosen != null) {
        needOfProduct(chosen, strings)
    } else {
        val packs = pickUp?.takeUnless { saysPiecesAlone() || it.holdExactly(this) }
        packs?.let { needAgainst(it.size, strings) }
    }
    return amount?.ifEmpty { null }
}

/**
 * What is still to buy of a ticked row (issue 816), in the words of a row of just that: `0.8 kg more`, `1 × 1 l more`. Null
 * when nothing is, or when how much can't be told.
 */
internal fun ShoppingRow.restText(strings: Strings): String? {
    val rest = stillToBuy ?: return null
    val alone = copy(
        pickUp = rest.pickUp, measure = rest.measure, pieces = rest.pieces, grams = rest.grams,
        knownGrams = null, ownPieces = null, otherAmounts = emptyList(), product = null,
    )
    return alone.amountText(strings).ifEmpty { null }?.let { strings(ShoppingMsg.MORE, it).unbroken() }
}

/** The whole need of a row of which [restText] says what is still to buy, as its line under the title says it. */
private fun ShoppingRow.wholeNeed(strings: Strings): String {
    val count = pieces
    val size = product?.let { chosen -> chosen.packSize?.takeIf { chosen.packs != null } } ?: pickUp?.size
    return when {
        count != null && saysPiecesAlone() -> piecesText(count)
        size != null -> needAgainst(size, strings)
        else -> roundedAmount(strings)
    }
}

/**
 * The row as the list names it: `Butter, 1 × 250 g`, or the name alone when no amount is known; what is still to buy of a
 * ticked row that needs more ([restText]).
 */
internal fun ShoppingRow.nameWithAmount(strings: Strings): String =
    (restText(strings) ?: amountText(strings)).let { if (it.isEmpty()) name else "$name, $it" }

/**
 * The small exact amount of a food under "Probably at home", in what the row says it in once it is on the list to buy:
 * its parts, its containers when no pack stands for them, or its volume (a pack sold by it, or a drink); else as the
 * recipes have it.
 */
private fun ShoppingRow.littleAmount(strings: Strings): String {
    val unpacked = pickUp == null && product == null
    val counted = countedText(strings).takeIf { unpacked || buyingUnit?.part == true }
    val poured = neededMillilitres ?: millilitres?.takeIf { unpacked && measure?.drink == true }
    return counted ?: poured?.let { volumeText(it, strings.locale) } ?: exactAmount(strings.locale)
}

/**
 * For a food under "Probably at home": the small exact amount (`2 g`), which helps to judge whether what is in the cupboard
 * is enough, on one line beside the button.
 */
internal fun ShoppingRow.nameWithLittle(strings: Strings): String =
    littleAmount(strings).let { if (it.isEmpty()) name else "$name, ${it.unbroken()}" }

/**
 * The line under the row's name: what the picks need when the row says packs, then the picks that use it, or that it was
 * bought and no pick needs it now; empty for an own item. A row of which more is needed than was bought says so first.
 */
internal fun ShoppingRow.forWhat(strings: Strings): String {
    if (noLongerNeeded) return strings(ShoppingMsg.NO_LONGER_NEEDED)
    val whole = if (restText(strings) != null) wholeNeed(strings).ifEmpty { null } else need(strings)
    val needed = whole?.let { strings(ShoppingMsg.NEEDED, it) }
    val partly = if (stillToBuy != null) strings(ShoppingMsg.PARTLY_BOUGHT) else null
    return listOfNotNull(partly, needed, recipes.joinToString(", ").ifEmpty { null }).dotted()
}

/**
 * `AH · 2 × 6 stuks · €4.98`: the store of the row's product, how many of its packs the row takes, also when that is one,
 * and what the row costs by it as the server counts it, unless the row says that itself ([withPrice] false); what is not known
 * is left out.
 */
internal fun ShoppingProduct.line(locale: FormatLocale, withPrice: Boolean = true): String {
    val count = packs
    val size = packSize?.takeIf { it.isNotBlank() }
    val pack = when {
        size == null -> count?.takeIf { it > 1 }?.let { "$it ×" }
        count != null -> packsText(count, size)
        else -> size.takeUnless { onePiece.containsMatchIn(it) }
    }
    return listOfNotNull(store?.shortName(), pack, price?.takeIf { withPrice }?.let { formatEuro(it, locale) }).map { it.trim().unbroken() }.dotted()
}

/**
 * [ShoppingProduct.line] of the row's product, null without one, without its price where the row says one ([priceText]); of a row of which more is needed than was bought, what is
 * still to buy (`AH · 1 × 6 stuks more · €2.49`), with what that costs when it is in packs.
 */
internal fun ShoppingRow.productLine(strings: Strings): String? {
    val chosen = product ?: return null
    val rest = restText(strings) ?: return chosen.line(strings.locale, withPrice = price == null)
    val restPrice = stillToBuy?.pickUp?.let { packs -> chosen.packPrice?.times(packs.count) }
    return listOfNotNull(chosen.store?.shortName(), rest, restPrice?.let { formatEuro(it, strings.locale) }).dotted()
}

/**
 * `At Jumbo: 25% korting, €2.24`: the offer of a row whose offers are all at stores that are no stop (issue 786), with the
 * store first, as the row is under "Any store". Null for any other row.
 */
internal fun ShoppingRow.elsewhereText(strings: Strings): String? =
    offerElsewhere?.let { strings(ShoppingMsg.OFFER_ELSEWHERE, it.store.shortName(), it.dealText(strings)) }

/** What is set for the row's food for every week, and that it is to buy this week all the same; null when the app judges, or it cannot be set. */
internal fun ShoppingRow.alwaysText(strings: Strings): String? = when (always.takeIf { canSetAlways }) {
    ShoppingAlways.AT_HOME -> strings(if (addedToBuy && !checked) ShoppingMsg.ALWAYS_AT_HOME_ADDED else ShoppingMsg.ALWAYS_AT_HOME)
    ShoppingAlways.BUY -> strings(ShoppingMsg.ALWAYS_BUY)
    null -> null
}
