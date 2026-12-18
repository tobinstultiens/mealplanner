package dev.tobins.mealplanner.app.ingredients

import dev.tobins.mealplanner.api.ComparedProduct
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.PackSize
import dev.tobins.mealplanner.api.ProductVerdict
import dev.tobins.mealplanner.app.Msg
import kotlin.math.roundToLong

/*
 * The comparison's list as plain functions (issue 680): which products show, in which order, with which values, which of
 * them are the best, and the side-by-side table, so that a test reads them without drawing. The values are per 100 g or
 * 100 ml as the label gives them; per piece only where the weight of one piece is known. A product the account said
 * "Not again" of (issue 681) is listed last, under its own heading, and counts for no rank and no best value.
 */

/** The orders of the list, "Best mix" first: the standard. */
enum class CompareSort(val label: Msg, val order: Msg) {
    /** The most protein plus fibre in the measure shown, fewer calories first of two the same; fibre not known counts as none. */
    MIX(IngredientsMsg.COMPARE_SORT_MIX, IngredientsMsg.COMPARE_ORDER_MIX),
    PROTEIN(IngredientsMsg.COMPARE_SORT_PROTEIN, IngredientsMsg.COMPARE_ORDER_PROTEIN),
    CALORIES(IngredientsMsg.COMPARE_SORT_CALORIES, IngredientsMsg.COMPARE_ORDER_CALORIES),
    FIBRE(IngredientsMsg.COMPARE_SORT_FIBRE, IngredientsMsg.COMPARE_ORDER_FIBRE),

    /** The pack's price per 100 g or 100 ml; a product without a pack size or price comes last. */
    PRICE(IngredientsMsg.COMPARE_SORT_PRICE, IngredientsMsg.COMPARE_ORDER_PRICE),
}

/** The store's product, told apart from every other of the list: the store and the store's own number. */
val ComparedProduct.key: String get() = "${store?.name}:$id"

/** Whether the account said "Not again" of the product: it is listed last, without a rank. */
val ComparedProduct.disliked: Boolean get() = verdict == ProductVerdict.NOT_AGAIN

/** Whether there is anything to compare by: per what the values are, and the calories. */
val ComparedProduct.hasValues: Boolean get() = basis != null && per100.kcal != null

/** [size] in the unit the values are per: grams for per 100 g, millilitres for per 100 ml; null when it does not say or is 0. */
private fun ComparedProduct.inBasis(size: PackSize?): Double? = when (basis) {
    FoodBasis.PER_100_G -> size?.grams
    FoodBasis.PER_100_ML -> size?.ml
    null -> null
}?.takeIf { it > 0 }

/** What one piece weighs (or holds) in the unit of the values; null when not known. */
val ComparedProduct.pieceAmount: Double? get() = inBasis(piece)

/** What the pack the price buys weighs (or holds) in the unit of the values; null when not known. */
val ComparedProduct.packAmount: Double? get() = inBasis(pack)

/** The price of 100 g or 100 ml of the pack, null without a price or a pack size. */
val ComparedProduct.pricePer100: Double?
    get() {
        val price = priceEur ?: return null
        val amount = (pack?.grams ?: pack?.ml)?.takeIf { it > 0 } ?: return null
        return price / amount * 100
    }

/** The protein the pack's price buys for one euro, in grams; null when the protein, the pack or the price is not known. */
val ComparedProduct.proteinPerEuro: Double?
    get() {
        val price = priceEur?.takeIf { it > 0 } ?: return null
        val protein = per100.proteinG ?: return null
        val amount = packAmount ?: return null
        return protein * amount / 100 / price
    }

/** Whether the values are per 100 ml rather than per 100 g. */
val ComparedProduct.perMl: Boolean get() = basis == FoodBasis.PER_100_ML

/** The values of a product as a row shows them: of 100 g (or ml), or of one piece; fibre null when the label does not give it. */
data class ShownValues(val kcal: Double, val proteinG: Double?, val fibreG: Double?, val carbsG: Double?, val fatG: Double?) {
    /** Protein plus fibre; fibre not known counts as none. */
    val proteinAndFibre: Double get() = (proteinG ?: 0.0) + (fibreG ?: 0.0)
}

/** [this] product's values for [amount] g or ml of it (100 for per 100 g); null without values. */
fun ComparedProduct.values(amount: Double = 100.0): ShownValues? {
    if (!hasValues) return null
    val factor = amount / 100
    return ShownValues(
        kcal = per100.kcal!! * factor,
        proteinG = per100.proteinG?.times(factor),
        fibreG = per100.fibreG?.times(factor),
        carbsG = per100.carbsG?.times(factor),
        fatG = per100.fatG?.times(factor),
    )
}

/** Whether per piece is offered: when the weight of one piece is known for at least two of the [listed] products. */
fun pieceOffered(listed: List<ComparedProduct>): Boolean = listed.count { it.pieceAmount != null } >= 2

/**
 * One product as the list shows it. [values] are per piece when [perPiece], else per 100 g or ml; null for a product without
 * values. [rank] is its place among the products whose values are in the list's own measure, null for the others (one
 * without values, in the per-piece view one whose piece is not known, which shows its values per 100 g, and one the account
 * said "Not again" of).
 */
data class CompareRow(
    val product: ComparedProduct,
    val values: ShownValues?,
    val perPiece: Boolean,
    val rank: Int?,
)

/** The best values of the ranked rows of a list: the fewest calories, the most protein, the most fibre (null for none). */
data class Bests(val kcal: Double?, val proteinG: Double?, val fibreG: Double?) {
    fun kcal(row: CompareRow): Boolean = row.rank != null && row.values?.kcal == kcal
    fun protein(row: CompareRow): Boolean = row.rank != null && row.values?.proteinG != null && row.values.proteinG == proteinG
    fun fibre(row: CompareRow): Boolean = row.rank != null && row.values?.fibreG != null && row.values.fibreG == fibreG
}

/** How [values] rank in [sort], lower first; null comes last. */
private fun sortKey(sort: CompareSort, product: ComparedProduct, values: ShownValues?): Double? = when (sort) {
    // Sums are compared as the row shows them, to one decimal: 0.1 + 0.2 and 0.3 are the same number there.
    CompareSort.MIX -> values?.proteinAndFibre?.let { -(it * 10).roundToLong() / 10.0 }
    CompareSort.PROTEIN -> values?.proteinG?.let { -it }
    CompareSort.CALORIES -> values?.kcal
    CompareSort.FIBRE -> values?.fibreG?.let { -it }
    CompareSort.PRICE -> product.pricePer100
}

/**
 * The [listed] products in the order of [sort], per piece when [perPiece] (and [pieceOffered]): first those whose values
 * are in the list's measure, ranked; then, per piece, those whose piece is not known, with their values per 100 g; then
 * those without values; and last, in the same parts, those the account said "Not again" of, none of them ranked. Within
 * each part in the order of [sort], what it cannot rank by last, "Best mix" with the same sum by fewer calories, and otherwise as the stores listed them.
 */
fun compareRows(listed: List<ComparedProduct>, sort: CompareSort, perPiece: Boolean): List<CompareRow> {
    val piece = perPiece && pieceOffered(listed)
    val parts = listed.map { product ->
        val pieceAmount = product.pieceAmount
        when {
            !product.hasValues -> 2 to CompareRow(product, null, false, null)
            piece && pieceAmount != null -> 0 to CompareRow(product, product.values(pieceAmount), true, null)
            piece -> 1 to CompareRow(product, product.values(), false, null)
            else -> 0 to CompareRow(product, product.values(), false, null)
        }
    }
    val order = compareBy<Pair<Int, CompareRow>> { it.second.product.disliked }
        .thenBy { it.first }
        .thenBy(nullsLast()) { sortKey(sort, it.second.product, it.second.values) }
        .thenBy(nullsLast()) { if (sort == CompareSort.MIX) it.second.values?.kcal else null }
    var rank = 0
    return parts.sortedWith(order).map { (part, row) -> if (part == 0 && !row.product.disliked) row.copy(rank = ++rank) else row }
}

/**
 * Whether [product] with [values] comes before [other] with [otherValues] in the order of [sort], as [compareRows] orders
 * them: by the sort's value ("Best mix" by protein plus fibre as the row shows it, to one decimal, fewer calories first of
 * two the same). A value that is not known on either side decides nothing: then it does not come before (issue 709, "not
 * known" is never better).
 */
fun ranksAbove(sort: CompareSort, product: ComparedProduct, values: ShownValues?, other: ComparedProduct, otherValues: ShownValues?): Boolean {
    val mine = sortKey(sort, product, values) ?: return false
    val theirs = sortKey(sort, other, otherValues) ?: return false
    if (mine != theirs) return mine < theirs
    return sort == CompareSort.MIX && values != null && otherValues != null && values.kcal < otherValues.kcal
}

/** Which way a value differs from the one it is held against: more, less, the same, or not known on one side. */
enum class ValueChange { MORE, LESS, SAME, NOT_KNOWN }

/** How a value differs from another: [change], by [amount] (always positive; null unless more or less), and whether that is [better]. */
data class Difference(val change: ValueChange, val amount: Double?, val better: Boolean)

/**
 * How [value] differs from [base]: to a whole number when [whole] (calories), else to one decimal, as the values are shown;
 * what rounds to nothing is the same. [lowerIsBetter] says which way is better: fewer calories, more protein and fibre.
 */
fun difference(value: Double?, base: Double?, lowerIsBetter: Boolean, whole: Boolean): Difference {
    if (value == null || base == null) return Difference(ValueChange.NOT_KNOWN, null, better = false)
    val by = if (whole) (value - base).roundToLong().toDouble() else ((value - base) * 10).roundToLong() / 10.0
    return when {
        by == 0.0 -> Difference(ValueChange.SAME, null, better = false)
        by > 0 -> Difference(ValueChange.MORE, by, better = !lowerIsBetter)
        else -> Difference(ValueChange.LESS, -by, better = lowerIsBetter)
    }
}

/** The calories, protein and fibre of [values] against those of [base], in that order. */
fun differences(values: ShownValues?, base: ShownValues?): List<Difference> = listOf(
    difference(values?.kcal, base?.kcal, lowerIsBetter = true, whole = true),
    difference(values?.proteinG, base?.proteinG, lowerIsBetter = false, whole = false),
    difference(values?.fibreG, base?.fibreG, lowerIsBetter = false, whole = false),
)

/** The best values among the ranked [rows]. */
fun bests(rows: List<CompareRow>): Bests {
    val ranked = rows.filter { it.rank != null }.mapNotNull { it.values }
    return Bests(
        kcal = ranked.minOfOrNull { it.kcal },
        proteinG = ranked.mapNotNull { it.proteinG }.maxOrNull(),
        fibreG = ranked.mapNotNull { it.fibreG }.maxOrNull(),
    )
}

/** The lines of the side-by-side table, in its order. */
enum class TableLine(val label: Msg) {
    KCAL(IngredientsMsg.COMPARE_KCAL),
    PROTEIN(IngredientsMsg.COMPARE_LINE_PROTEIN),
    FIBRE(IngredientsMsg.COMPARE_LINE_FIBRE),
    CARBS(IngredientsMsg.COMPARE_LINE_CARBS),
    FAT(IngredientsMsg.COMPARE_LINE_FAT),
    PACK(IngredientsMsg.COMPARE_LINE_PACK),
    PROTEIN_PER_EURO(IngredientsMsg.COMPARE_LINE_PROTEIN_PER_EURO),
}

/** One line of the side-by-side table: a number for each column (null: not known), and which columns hold the best of it. */
data class TableRow(val line: TableLine, val numbers: List<Double?>, val best: Set<Int>)

/**
 * The side-by-side table of [columns], as the list shows them: calories, protein, fibre, carbs and fat in the list's measure,
 * the pack's price and the protein one euro buys. The best of each is marked where there is a best: the fewest calories,
 * the most protein and fibre, the lowest price, the most protein for a euro; the values only among the columns in the
 * list's measure (a product without its piece's weight in the per-piece view is not).
 */
fun sideBySide(columns: List<CompareRow>): List<TableRow> {
    val measure = columns.any { it.perPiece }
    val comparable = columns.map { it.values != null && it.perPiece == measure }
    fun line(line: TableLine, lowest: Boolean?, onlyComparable: Boolean, number: (CompareRow) -> Double?): TableRow {
        val numbers = columns.map(number)
        val candidates = numbers.withIndex().filter { (i, n) -> n != null && (!onlyComparable || comparable[i]) }
        val best = when (lowest) {
            null -> null
            true -> candidates.minOfOrNull { it.value!! }
            false -> candidates.maxOfOrNull { it.value!! }
        }
        val marked = if (best == null) emptySet() else candidates.filter { it.value == best }.map { it.index }.toSet()
        return TableRow(line, numbers, marked)
    }
    return listOf(
        line(TableLine.KCAL, lowest = true, onlyComparable = true) { it.values?.kcal },
        line(TableLine.PROTEIN, lowest = false, onlyComparable = true) { it.values?.proteinG },
        line(TableLine.FIBRE, lowest = false, onlyComparable = true) { it.values?.fibreG },
        line(TableLine.CARBS, lowest = null, onlyComparable = true) { it.values?.carbsG },
        line(TableLine.FAT, lowest = null, onlyComparable = true) { it.values?.fatG },
        line(TableLine.PACK, lowest = true, onlyComparable = false) { it.product.priceEur },
        line(TableLine.PROTEIN_PER_EURO, lowest = false, onlyComparable = false) { it.product.proteinPerEuro },
    )
}
