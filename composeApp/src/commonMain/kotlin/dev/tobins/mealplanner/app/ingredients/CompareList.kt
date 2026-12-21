package dev.tobins.mealplanner.app.ingredients

import dev.tobins.mealplanner.api.ComparedProduct
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.PackSize
import dev.tobins.mealplanner.api.ProductVerdict
import dev.tobins.mealplanner.app.Msg
import kotlin.math.roundToLong

/*
 * The comparison's list as plain functions (issue 680): which products show, in which order, with which values, which of
 * them are the best, and the side-by-side table, so that a test reads them without drawing. The values are per 100 g or
 * 100 ml as the label gives them; per piece only where the weight of one piece is known. A product the account said
 * "Not again" of (issue 681) is listed last, under its own heading, and counts for no rank and no best value. A product
 * whose name lacks a word of the search (issue 776) is listed after those that have every word and before those, under its
 * own heading, and counts for no rank and no best value either.
 */

/** The orders of the list, "Best mix" first: the standard. */
enum class CompareSort(val label: Msg, val order: Msg) {
    /** The highest [score], fewer calories first of two the same to one decimal; one that cannot be scored after the others. */
    MIX(IngredientsMsg.COMPARE_SORT_MIX, IngredientsMsg.COMPARE_ORDER_MIX),
    PROTEIN(IngredientsMsg.COMPARE_SORT_PROTEIN, IngredientsMsg.COMPARE_ORDER_PROTEIN),
    CALORIES(IngredientsMsg.COMPARE_SORT_CALORIES, IngredientsMsg.COMPARE_ORDER_CALORIES),
    FIBRE(IngredientsMsg.COMPARE_SORT_FIBRE, IngredientsMsg.COMPARE_ORDER_FIBRE),

    /** The [unitPrice], per kg or litre; a product without a pack size comes last, by its pack's price, one without a price after them. */
    PRICE(IngredientsMsg.COMPARE_SORT_PRICE, IngredientsMsg.COMPARE_ORDER_PRICE),
}

/** The store's product, told apart from every other of the list: the store and the store's own number. */
val ComparedProduct.key: String get() = "${store?.name}:$id"

/**
 * The address of the product's page at its store, made from the store and its own number; null for a store this app does not
 * know. Jumbo needs words before the sku and sends any words on to the product's own page (the sku alone answers a list).
 */
val ComparedProduct.pageUrl: String?
    get() = when (store) {
        Store.AH -> "https://www.ah.nl/producten/product/wi$id"
        Store.JUMBO -> "https://www.jumbo.com/producten/product-$id"
        else -> null
    }

/** Whether the account said "Not again" of the product: it is listed last, without a rank. */
val ComparedProduct.disliked: Boolean get() = verdict == ProductVerdict.NOT_AGAIN

/**
 * Whether the server says the product's name lacks a word of the search (issue 776). A product it says nothing of (an older
 * server) counts as named.
 */
val ComparedProduct.unnamed: Boolean get() = namesSearch == false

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

/**
 * What the pack the price buys weighs (or holds) in the unit of the values; null when not known. Where the pack is given in
 * the other unit than the values (a drink with its table per 100 g, a pack in litres) a millilitre counts as a gram, as for
 * a drink they are within a few per cent.
 */
val ComparedProduct.packAmount: Double?
    get() {
        val size = content ?: return null
        return (if (basis == FoodBasis.PER_100_ML) size.ml ?: size.grams else size.grams ?: size.ml)?.takeIf { basis != null && it > 0 }
    }

/**
 * The net content the price buys: the pack as the server gives it, else so many pieces of a known weight; null when neither
 * is known or it is 0.
 */
private val ComparedProduct.content: PackSize?
    get() {
        pack?.takeIf { (it.grams ?: it.ml ?: 0.0) > 0 }?.let { return it }
        val count = pieces?.takeIf { it > 0 } ?: return null
        val grams = piece?.grams?.takeIf { it > 0 }
        val ml = piece?.ml?.takeIf { it > 0 }
        return when {
            grams != null -> PackSize(grams = grams * count)
            ml != null -> PackSize(ml = ml * count)
            else -> null
        }
    }

/** A price per kilogram, or per litre when [perLitre] (a pack measured in millilitres). */
data class UnitPrice(val eur: Double, val perLitre: Boolean)

/**
 * What a kilogram of the product costs at the pack's price, or a litre for a pack measured in millilitres (issue 734), so that
 * packs of different sizes are compared; null without a price or a pack size.
 */
val ComparedProduct.unitPrice: UnitPrice?
    get() {
        val price = priceEur ?: return null
        val size = content ?: return null
        val grams = size.grams?.takeIf { it > 0 }
        val ml = size.ml?.takeIf { it > 0 }
        return when {
            grams != null -> UnitPrice(price / grams * 1000, perLitre = false)
            ml != null -> UnitPrice(price / ml * 1000, perLitre = true)
            else -> null
        }
    }

/** What the Best mix counts a product's protein and its fibre per 100 kcal against: 10 points at each of these marks (issue 734). */
const val GOOD_PROTEIN_PER_100_KCAL = 20.0
const val GOOD_FIBRE_PER_100_KCAL = 15.0

/**
 * What the product gives for its calories (issue 734): per 100 kcal, 10 points at 20 g of protein plus 10 points at 15 g of
 * fibre, without an upper limit; a protein or fibre the label does not give counts as none. A ratio of the label's values,
 * so the same per 100 g, per 100 ml or per piece. Null when the calories are not known or 0.
 */
val ComparedProduct.score: Double?
    get() {
        if (basis == null) return null
        val kcal = per100.kcal?.takeIf { it > 0 } ?: return null
        val protein = (per100.proteinG ?: 0.0) / kcal * 100
        val fibre = (per100.fibreG ?: 0.0) / kcal * 100
        return 10 * protein / GOOD_PROTEIN_PER_100_KCAL + 10 * fibre / GOOD_FIBRE_PER_100_KCAL
    }

/** The [score] as the row shows it, to one decimal: the order and the scan's differences count with this. */
val ComparedProduct.shownScore: Double? get() = score?.let { (it * 10).roundToLong() / 10.0 }

/** The protein the pack's price buys for one euro, in grams; null when the protein, the pack or the price is not known. */
val ComparedProduct.proteinPerEuro: Double?
    get() {
        val price = priceEur?.takeIf { it > 0 } ?: return null
        val protein = per100.proteinG ?: return null
        val amount = packAmount ?: return null
        return protein * amount / 100 / price
    }

/**
 * What the side-by-side table's header says the columns are per: per piece when the list shows its values per piece, per
 * 100 ml when every column with values is measured in millilitres, else per 100 g, as the list's label says it (a mix of
 * both has the other measure noted under its column).
 */
fun tableMeasure(columns: List<CompareRow>): Msg = when {
    columns.any { it.perPiece } -> IngredientsMsg.COMPARE_PER_PIECE
    columns.filter { it.values != null }.let { it.isNotEmpty() && it.all { c -> c.product.perMl } } -> IngredientsMsg.COMPARE_PER_100_ML
    else -> IngredientsMsg.COMPARE_PER_100_G
}

/** Whether the values are per 100 ml rather than per 100 g. */
val ComparedProduct.perMl: Boolean get() = basis == FoodBasis.PER_100_ML

/** The values of a product as a row shows them: of 100 g (or ml), or of one piece; fibre null when the label does not give it. */
data class ShownValues(val kcal: Double, val proteinG: Double?, val fibreG: Double?, val carbsG: Double?, val fatG: Double?)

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
 * said "Not again" of, and one that [apart]).
 * [apart] says the product's name lacks a word of the search while another's has every word (issue 776): it is listed
 * after those, under its own heading.
 */
data class CompareRow(
    val product: ComparedProduct,
    val values: ShownValues?,
    val perPiece: Boolean,
    val rank: Int?,
    val apart: Boolean = false,
)

/** The best values of the ranked rows of a list: the fewest calories, the most protein, the most fibre (null for none). */
data class Bests(val kcal: Double?, val proteinG: Double?, val fibreG: Double?) {
    fun kcal(row: CompareRow): Boolean = row.rank != null && row.values?.kcal == kcal
    fun protein(row: CompareRow): Boolean = row.rank != null && row.values?.proteinG != null && row.values.proteinG == proteinG
    fun fibre(row: CompareRow): Boolean = row.rank != null && row.values?.fibreG != null && row.values.fibreG == fibreG
}

/** How [values] rank in [sort], lower first; null comes last. */
private fun sortKey(sort: CompareSort, product: ComparedProduct, values: ShownValues?): Double? = when (sort) {
    // Scores are compared as the row shows them, to one decimal; fewer calories decides between two the same.
    CompareSort.MIX -> product.shownScore?.let { -it }
    CompareSort.PROTEIN -> values?.proteinG?.let { -it }
    CompareSort.CALORIES -> values?.kcal
    CompareSort.FIBRE -> values?.fibreG?.let { -it }
    CompareSort.PRICE -> product.unitPrice?.eur
}

/**
 * The [listed] products in the order of [sort], per piece when [perPiece] (and [pieceOffered]): first those whose values
 * are in the list's measure, ranked; then, per piece, those whose piece is not known, with their values per 100 g; then
 * those without values; then, when [namedFirst] and some product's name holds every word of the search while another's does
 * not (issue 776), in the same parts, the products whose name lacks a word, none of them ranked; and last, in the same
 * parts, those the account said "Not again" of, none of them ranked. Within each part in the order of [sort], what it
 * cannot rank by last, "Best mix" with the same score by fewer calories, and otherwise as the stores listed them.
 * The scan's alternatives are listed without [namedFirst]: their order is the sort's alone.
 */
fun compareRows(listed: List<ComparedProduct>, sort: CompareSort, perPiece: Boolean, namedFirst: Boolean = false): List<CompareRow> {
    val candidates = listed.filter { !it.disliked }
    val split = namedFirst && candidates.any { it.namesSearch == true } && candidates.any { it.unnamed }
    val piece = perPiece && pieceOffered(listed)
    val parts = listed.map { product ->
        val pieceAmount = product.pieceAmount
        val apart = split && product.unnamed
        when {
            !product.hasValues -> 2 to CompareRow(product, null, false, null, apart)
            piece && pieceAmount != null -> 0 to CompareRow(product, product.values(pieceAmount), true, null, apart)
            piece -> 1 to CompareRow(product, product.values(), false, null, apart)
            else -> 0 to CompareRow(product, product.values(), false, null, apart)
        }
    }
    val order = compareBy<Pair<Int, CompareRow>> { it.second.product.disliked }
        .thenBy { it.second.apart }
        .thenBy { it.first }
        .thenBy(nullsLast()) { sortKey(sort, it.second.product, it.second.values) }
        .thenBy(nullsLast()) { if (sort == CompareSort.MIX) it.second.values?.kcal else null }
        // Under Price, the products without a pack size are in the order of their pack's price.
        .thenBy(nullsLast()) { if (sort == CompareSort.PRICE && it.second.product.unitPrice == null) it.second.product.priceEur else null }
    var rank = 0
    return parts.sortedWith(order).map { (part, row) -> if (part == 0 && !row.product.disliked && !row.apart) row.copy(rank = ++rank) else row }
}

/**
 * Whether [product] with [values] comes before [other] with [otherValues] in the order of [sort], as [compareRows] orders
 * them: by the sort's value ("Best mix" by the score as the row shows it, to one decimal, fewer calories first of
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

/** How [product]'s score differs from [base]'s, as both rows show them (to one decimal); more is better. */
fun scoreDifference(product: ComparedProduct, base: ComparedProduct?): Difference =
    difference(product.shownScore, base?.shownScore, lowerIsBetter = false, whole = false)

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
    SCORE(IngredientsMsg.COMPARE_LINE_SCORE),
}

/** One line of the side-by-side table: a number for each column (null: not known), and which columns hold the best of it. */
data class TableRow(val line: TableLine, val numbers: List<Double?>, val best: Set<Int>)

/**
 * The side-by-side table of [columns], as the list shows them: calories, protein, fibre, carbs and fat in the list's measure,
 * the pack's price and the protein one euro buys. The best of each is marked where there is a best: the fewest calories,
 * the most protein and fibre, the lowest price per kg or litre, the most protein for a euro, the highest score (as the rows show it, to one decimal, so two the same
 * are both marked); the values only among the columns in the
 * list's measure (a product without its piece's weight in the per-piece view is not).
 */
fun sideBySide(columns: List<CompareRow>): List<TableRow> {
    val measure = columns.any { it.perPiece }
    val comparable = columns.map { it.values != null && it.perPiece == measure }
    fun line(line: TableLine, lowest: Boolean?, onlyComparable: Boolean, by: ((CompareRow) -> Double?)? = null, number: (CompareRow) -> Double?): TableRow {
        val numbers = columns.map(number)
        val measured = by?.let(columns::map) ?: numbers
        val candidates = measured.withIndex().filter { (i, n) -> n != null && (!onlyComparable || comparable[i]) }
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
        // The pack's price is shown, with its price per kg or litre under it; the lowest of that is the best (issue 734).
        line(TableLine.PACK, lowest = true, onlyComparable = false, by = { it.product.unitPrice?.eur }) { it.product.priceEur },
        line(TableLine.PROTEIN_PER_EURO, lowest = false, onlyComparable = false) { it.product.proteinPerEuro },
        line(TableLine.SCORE, lowest = false, onlyComparable = false) { it.product.shownScore },
    )
}
