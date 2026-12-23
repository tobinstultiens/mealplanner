package dev.tobins.mealplanner.app.shopping

import dev.tobins.mealplanner.api.ShoppingPacks
import dev.tobins.mealplanner.api.ShoppingProduct
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.FormatLocale
import dev.tobins.mealplanner.app.ui.formatAmount
import dev.tobins.mealplanner.app.ui.formatEuro
import dev.tobins.mealplanner.app.ui.shortName
import dev.tobins.mealplanner.pricing.PackSize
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
 * The amount of a row without packs, the weight rounded up to one that can be asked for. A row counted in whole ones says
 * its count alone, as the weight would say the same again; a count of only part of a row (cloves, or partly by weight) is
 * left out beside its weight.
 */
private fun ShoppingRow.roundedAmount(locale: FormatLocale): String {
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
 * What to pick up for the row: its pieces alone for loose fruit and vegetables, else its packs, else the amount rounded up;
 * empty when the recipes give no quantity. A bought row no pick needs any more says what was bought.
 */
internal fun ShoppingRow.amountText(locale: FormatLocale): String {
    val count = pieces
    val packs = pickUp
    return when {
        noLongerNeeded -> exactAmount(locale)
        count != null && saysPiecesAlone() -> piecesText(count)
        packs != null -> packsText(packs.count, packs.size)
        else -> roundedAmount(locale)
    }
}

/**
 * Whether these packs hold just what the row needs, so that saying the need too would add nothing: in pieces for a row
 * counted in whole ones and a pack that counts them, else by weight. A pack by volume never does: the app does not know the
 * food's density.
 */
private fun ShoppingPacks.holdExactly(row: ShoppingRow): Boolean {
    val whole = row.pieces?.takeIf { row.allPieces }
    val packPieces = PackSize.pieces(size)
    if (whole != null && packPieces != null) return wholePieces(whole) == count * packPieces
    val grams = row.grams ?: return false
    val packGrams = PackSize.grams(size)?.takeUnless { PackSize.isVolume(size) } ?: return false
    return (count * packGrams).roundToInt() == grams.roundToInt()
}

/**
 * What the picks need, to hold against packs of [size]: in pieces where the pack counts them and the row is counted in whole
 * ones, else the exact weight, or the pieces when there is none.
 */
private fun ShoppingRow.needAgainst(size: String, locale: FormatLocale): String {
    val whole = pieces?.takeIf { allPieces }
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
private fun ShoppingRow.needOfProduct(product: ShoppingProduct, locale: FormatLocale): String? {
    val count = pieces
    if (count != null && saysPiecesAlone()) return piecesText(count)
    val packs = product.packs ?: return roundedAmount(locale)
    val size = product.packSize.orEmpty()
    return if (ShoppingPacks(packs, size).holdExactly(this)) null else needAgainst(size, locale)
}

/**
 * The need of a row whose amount the title leaves open: one in packs, or one with a taken product. Null for a row whose
 * title is the need already, rounded up or in pieces, and when the packs are just what is needed.
 */
internal fun ShoppingRow.need(locale: FormatLocale): String? {
    if (noLongerNeeded) return null
    val chosen = product
    val amount = if (chosen != null) {
        needOfProduct(chosen, locale)
    } else {
        val packs = pickUp?.takeUnless { saysPiecesAlone() || it.holdExactly(this) }
        packs?.let { needAgainst(it.size, locale) }
    }
    return amount?.ifEmpty { null }
}

/** The row as the list names it: `Butter, 1 × 250 g`, or the name alone when no amount is known. */
internal fun ShoppingRow.nameWithAmount(locale: FormatLocale): String =
    amountText(locale).let { if (it.isEmpty()) name else "$name, $it" }

/**
 * For a food under "Probably at home": the small exact amount (`2 g`), which helps to judge whether what is in the cupboard
 * is enough, on one line beside the button.
 */
internal fun ShoppingRow.nameWithLittle(locale: FormatLocale): String =
    exactAmount(locale).let { if (it.isEmpty()) name else "$name, ${it.unbroken()}" }

/**
 * The line under the row's name: what the picks need when the row says packs, then the picks that use it, or that it was
 * bought and no pick needs it now; empty for an own item.
 */
internal fun ShoppingRow.forWhat(strings: Strings): String {
    if (noLongerNeeded) return strings(ShoppingMsg.NO_LONGER_NEEDED)
    val needed = need(strings.locale)?.let { strings(ShoppingMsg.NEEDED, it) }
    return listOfNotNull(needed, recipes.joinToString(", ").ifEmpty { null }).dotted()
}

/**
 * `AH · 2 × 6 stuks · €4.98`: the store of the row's product, how many of its packs the row takes, also when that is one,
 * and what the row costs by it as the server counts it; what is not known is left out.
 */
internal fun ShoppingProduct.line(locale: FormatLocale): String {
    val count = packs
    val size = packSize?.takeIf { it.isNotBlank() }
    val pack = when {
        size == null -> count?.takeIf { it > 1 }?.let { "$it ×" }
        count != null -> packsText(count, size)
        else -> size.takeUnless { onePiece.containsMatchIn(it) }
    }
    return listOfNotNull(store?.shortName(), pack, price?.let { formatEuro(it, locale) }).map { it.trim().unbroken() }.dotted()
}
