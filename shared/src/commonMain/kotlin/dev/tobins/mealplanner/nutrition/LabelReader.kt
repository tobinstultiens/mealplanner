package dev.tobins.mealplanner.nutrition

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.roundToLong

/*
 * The values of a nutrition table, read from the text a text recogniser made of its photo (issue 470). The recogniser
 * gives text, not a table: a row may come as one line or as a line per cell, the columns of a row may come one after the
 * other, and characters are mistaken for each other. So the rules do not look for a table; they look for the names of the
 * nutrients (Dutch, English and the other languages a Dutch pack prints beside them), take the amounts near each name,
 * and say which of what they read they are not sure of. What they do not find stays unknown, never zero.
 */

/** A value a nutrition table gives, in the unit of [unit]: energy in kcal, the rest in grams. */
enum class LabelNutrient(val unit: String) {
    ENERGY("kcal"),
    FAT("g"),
    SATURATED_FAT("g"),
    CARBS("g"),
    SUGARS("g"),
    FIBRE("g"),
    PROTEIN("g"),
    SALT("g"),
}

/** One value that was read. [doubt] is true when the text left room for another reading: the person checks it. */
@Serializable
data class ReadAmount(val amount: Double, val doubt: Boolean = false)

/**
 * What was read from a table: the [values] it gives (a nutrient that is not in the map was not read), whether they are per
 * 100 ml ([perMl]; null when the text does not say) and the energy in kilojoules when the table gave it.
 */
@Serializable
data class LabelReading(
    val values: Map<LabelNutrient, ReadAmount> = emptyMap(),
    val perMl: Boolean? = null,
    val kilojoules: Double? = null,
) {
    /** The nutrients read with doubt. */
    val doubtful: Set<LabelNutrient> get() = values.filterValues { it.doubt }.keys
}

/** Reads the values of a nutrition table from recognised text. */
object LabelReader {
    private const val KJ_PER_KCAL = 4.184

    /** More than this per 100 g is no nutrient (fat is the most, and an oil is not 100 g of it); more kcal is no food. */
    private const val MOST_G = 100.0
    private const val MOST_KCAL = 900.0

    /**
     * The values per 100 g or 100 ml in [text]. Of a table with a column per portion beside the one per 100 g the column
     * per 100 g is read, wherever it stands; where it cannot be told which amount of a row is which, the row is left
     * unread. Text with no table gives an empty reading.
     */
    fun read(text: String): LabelReading = audit(readOne(text))

    /**
     * The values in several recognitions of the same photo, made with different settings and so with different mistakes:
     * a value that two of them agree on is the more certain for it, and one they give differently is read with doubt.
     */
    fun read(texts: List<String>): LabelReading = audit(merge(texts.map(::readOne)))

    private fun readOne(text: String): LabelReading {
        val lines = linesOf(text)
        val header = Header.of(lines)
        val rows = rowsOf(lines.flatMap(::piecesOf))
        // A table gives its units or none of its numbers has one: only then a bare number ending in 9 may be a number and a "g".
        val unitsAttached = rows.filterKeys { it != Nutrient.ENERGY }.values.flatten().any { it.measure == Measure.GRAM }
        val energy = Energy.of(rows[Nutrient.ENERGY].orEmpty(), header)
        val cells = Nutrient.entries.filter { it.reading != null && it.reading != LabelNutrient.ENERGY }.mapNotNull { nutrient ->
            val row = rows[nutrient].orEmpty().filter { it.measure == Measure.GRAM || it.measure == null }
            val amount = column(row, header) ?: return@mapNotNull null
            cell(amount, unitsAttached, guessed = header.columns == null && row.size > 1)?.let { nutrient.reading!! to it }
        }.toMap().let { read -> if (LabelNutrient.SALT in read) read else read + listOfNotNull(sodiumAsSalt(rows[Nutrient.SODIUM].orEmpty(), header)?.let { LabelNutrient.SALT to it }) }
        val (values, broken) = settle(cells, energy?.kcal?.amount)
        val kcal = energy?.let { kcalOf(it, values) }?.let { if (LabelNutrient.ENERGY in broken) it.copy(doubt = true) else it }
        return LabelReading(values + listOfNotNull(kcal?.let { LabelNutrient.ENERGY to it }), header.perMl, energy?.kilojoules)
    }

    /**
     * What the table's own sums say of the values once they are merged: the values that do not fit each other (see [broken])
     * are read with doubt, whichever text each came from.
     */
    private fun audit(reading: LabelReading): LabelReading {
        val broken = broken(reading.values.mapValues { it.value.amount }, reading.values[LabelNutrient.ENERGY]?.amount)
        if (broken.isEmpty()) return reading
        return reading.copy(values = reading.values.mapValues { (nutrient, read) -> if (nutrient in broken) read.copy(doubt = true) else read })
    }

    /**
     * The energy of a table that gives kilojoules and kilocalories that do not match: the one the other values fit is taken,
     * and marked, since one of the two numbers is misread and which is only known from the sum.
     */
    private fun kcalOf(energy: Energy, values: Map<LabelNutrient, ReadAmount>): ReadAmount? {
        val read = energy.kcal ?: return null
        val kilojoules = energy.kilojoules
        if (!energy.disagree || kilojoules == null) return read
        val derived = (kilojoules / KJ_PER_KCAL).roundToLong().toDouble()
        val amounts = values.mapValues { it.value.amount }
        val given = energyOf(amounts)
        val better = complete(amounts) && derived <= MOST_KCAL && abs(derived - given) < abs(read.amount - given)
        return ReadAmount(if (better) derived else read.amount, doubt = true)
    }

    private fun merge(readings: List<LabelReading>): LabelReading {
        if (readings.size == 1) return readings.single()
        val values = LabelNutrient.entries.mapNotNull { nutrient ->
            val found = readings.mapNotNull { it.values[nutrient] }
            // The amount most texts give, then one that is not in doubt, then the first.
            val groups = found.groupBy { it.amount }.values.sortedWith(compareBy({ -it.size }, { group -> if (group.any { !it.doubt }) 0 else 1 }))
            val same = groups.firstOrNull() ?: return@mapNotNull null
            val certain = if (same.size > 1) same.any { !it.doubt } else !same.single().doubt && groups.size == 1
            nutrient to ReadAmount(same.first().amount, doubt = !certain)
        }.toMap()
        val perMl = readings.mapNotNull { it.perMl }.groupBy { it }.maxByOrNull { it.value.size }?.key
        return LabelReading(values, perMl, readings.firstNotNullOfOrNull { it.kilojoules })
    }

    /** The cell of the column per 100 g among the cells of one row, or null when the row does not show which one it is. */
    private fun column(cells: List<Amount>, header: Header): Amount? {
        val columns = header.columns
        // Nothing says which column is which: the one per 100 g is the larger of the first two, unless a portion is more than 100 g.
        if (columns == null) return cells.take(2).maxByOrNull { it.number }
        if (columns > 1 && cells.size < columns) return null
        return cells.getOrNull(header.column)
    }

    /** What one number of a row in grams may be, the most likely first, and whether the recogniser's mistakes are in it. */
    private class Cell(val candidates: List<Double>, val doubt: Boolean)

    /** [guessed] when the row has several columns and nothing said which is the one per 100 g: the first was taken. */
    private fun cell(amount: Amount, unitsAttached: Boolean, guessed: Boolean): Cell? {
        val digits = amount.digits
        // A number without its g is one whose line was misread: the unit is lost or the number is a letter taken for a digit.
        var doubt = amount.fixed || amount.less || guessed || amount.measure == null
        val candidates = when {
            // "01 g": the point was lost, which a whole number does not start with a 0 for.
            !amount.decimal && digits.length >= 2 && digits.startsWith("0") -> listOf("0." + digits.drop(1)).also { doubt = true }
            amount.measure != null -> listOf(digits)
            digits.length >= 2 && digits.endsWith("9") && unitsAttached -> unstuck(digits).also { doubt = true }
            else -> listOf(digits)
        }
        val grams = candidates.mapNotNull { it.toDoubleOrNull() }.filter { it <= MOST_G }.distinct()
        return if (grams.isEmpty()) null else Cell(grams, doubt)
    }

    /**
     * The numbers a bare [digits] ending in 9 may be when that 9 is the "g" after it: "9,59" is 9,5 g, "29" is 29 g or 2 g
     * and "129" is 1,2 g or 12 g (the comma is lost as well), since no table gives 129 g.
     */
    private fun unstuck(digits: String): List<String> {
        val stripped = digits.dropLast(1)
        return when {
            '.' in digits -> if (stripped.endsWith(".")) listOf(digits) else listOf(stripped, digits)
            digits.length == 2 -> listOf(digits, stripped)
            else -> listOf(stripped.dropLast(1) + "." + stripped.last(), stripped, digits)
        }
    }

    /**
     * Picks one number of each cell so that the values fit together: the energy is about what the fat, carbohydrates,
     * protein and fibre give, a sugar is no more than its carbohydrates, saturated fat no more than its fat. The most
     * likely numbers that fit are taken; where none fit, the most likely, and the nutrients that do not fit are broken.
     */
    private fun settle(cells: Map<LabelNutrient, Cell>, kcal: Double?): Pair<Map<LabelNutrient, ReadAmount>, Set<LabelNutrient>> {
        val nutrients = cells.keys.toList()
        val combos = nutrients.fold(listOf(emptyList<Int>())) { sofar, nutrient -> sofar.flatMap { prefix -> cells.getValue(nutrient).candidates.indices.map { prefix + it } } }
        fun amounts(combo: List<Int>) = nutrients.indices.associate { nutrients[it] to cells.getValue(nutrients[it]).candidates[combo[it]] }
        val fitting = combos.sortedBy { it.sum() }.firstOrNull { broken(amounts(it), kcal).isEmpty() }
        val chosen = fitting ?: List(nutrients.size) { 0 }
        val values = amounts(chosen)
        val broken = if (fitting == null) broken(values, kcal) else emptySet()
        return nutrients.indices.associate { i ->
            val nutrient = nutrients[i]
            nutrient to ReadAmount(values.getValue(nutrient), cells.getValue(nutrient).doubt || chosen[i] > 0 || nutrient in broken)
        } to broken
    }

    /** The nutrients that do not fit the others in [values]: empty when they do. */
    private fun broken(values: Map<LabelNutrient, Double>, kcal: Double?): Set<LabelNutrient> {
        val broken = mutableSetOf<LabelNutrient>()
        fun v(n: LabelNutrient) = values[n]
        for ((part, whole) in listOf(LabelNutrient.SUGARS to LabelNutrient.CARBS, LabelNutrient.SATURATED_FAT to LabelNutrient.FAT)) {
            if (v(part) != null && v(whole) != null && v(part)!! > v(whole)!!) broken += listOf(part, whole)
        }
        if (kcal != null && !energyFits(kcal, values)) {
            broken += listOf(LabelNutrient.ENERGY, LabelNutrient.FAT, LabelNutrient.CARBS, LabelNutrient.PROTEIN, LabelNutrient.FIBRE).filter { it == LabelNutrient.ENERGY || it in values }
        }
        // Nothing weighs more than 100 g per 100 g: the parts of the table together do not either (a gram of slack for rounding).
        val weighed = listOf(LabelNutrient.PROTEIN, LabelNutrient.CARBS, LabelNutrient.FAT, LabelNutrient.FIBRE, LabelNutrient.SALT).filter { it in values }
        if (weighed.sumOf { v(it)!! } > MOST_G + 1) broken += weighed
        return broken
    }

    /**
     * Whether [kcal] is what the fat, carbohydrates, protein and fibre in [values] give (9, 4, 4 and 2 kcal a gram). The true
     * values of the sixteen tables of the tests give 0,88 to 1,00 of the table's energy (polyols and alcohol give energy the
     * figures leave out, rounding the rest), so more than 3 % over is wrong and, when all three of fat, carbohydrates and
     * protein are there, less than 85 % is likely wrong; a few kcal of slack keep a small value from failing on rounding.
     */
    private fun energyFits(kcal: Double, values: Map<LabelNutrient, Double>): Boolean {
        val given = energyOf(values)
        // Too much energy from what is there is wrong whatever is missing; too little only shows when all three are there.
        return given <= kcal * 1.03 + 5 && (!complete(values) || given >= kcal * 0.85 - 5)
    }

    private fun complete(values: Map<LabelNutrient, Double>) = listOf(LabelNutrient.FAT, LabelNutrient.CARBS, LabelNutrient.PROTEIN).all { it in values }

    /** The kcal the fat, carbohydrates, protein and fibre of [values] give (those there are). */
    private fun energyOf(values: Map<LabelNutrient, Double>): Double {
        fun v(n: LabelNutrient) = values[n] ?: 0.0
        return 9 * v(LabelNutrient.FAT) + 4 * v(LabelNutrient.CARBS) + 4 * v(LabelNutrient.PROTEIN) + 2 * v(LabelNutrient.FIBRE)
    }

    /** Salt from sodium when the table gives only that: a gram of sodium is 2,5 g of salt ([Salt]). */
    private fun sodiumAsSalt(found: List<Amount>, header: Header): Cell? {
        val cell = column(found.filter { it.measure == Measure.MILLIGRAM || it.measure == Measure.GRAM }, header) ?: return null
        val mg = if (cell.measure == Measure.MILLIGRAM) cell.number else cell.number * 1000
        return Cell(listOf(Salt.saltG(mg)), doubt = true)
    }

    /** The energy a row of the table gives, as kcal and as kJ, each the column per 100 g's. */
    private class Energy(val kcal: ReadAmount?, val kilojoules: Double?, val disagree: Boolean = false) {
        companion object {
            fun of(found: List<Amount>, header: Header): Energy? {
                val kcals = found.filter { it.measure == Measure.KCAL }
                var kcal = column(kcals, header)
                var kj = column(found.filter { it.measure == Measure.KJ }, header)?.number
                if (kcal == null && kj == null) {
                    // "2135 / 510" with no units: the larger of a pair that is 4,184 times the smaller is the kJ.
                    val pair = found.filter { it.measure == null }.drop(header.column * 2).take(2)
                    if (pair.size == 2 && pair[0].number / pair[1].number in 3.9..4.4) {
                        kj = pair[0].number
                        kcal = pair[1]
                    }
                }
                val read = kcal?.takeIf { it.number <= MOST_KCAL }
                if (read != null) {
                    // The two are one amount in two units, so they agree to the rounding of each (a kcal of slack for a small one).
                    val off = kj != null && abs(kj / KJ_PER_KCAL - read.number) > read.number * 0.03 + 1
                    val guessed = header.columns == null && kcals.size > 1
                    return Energy(ReadAmount(read.number, read.fixed || read.less || off || guessed), kj, disagree = off)
                }
                if (kj == null) return null
                // Only the kilojoules are given: kcal is worked out from them, and that is something to look at.
                val derived = (kj / KJ_PER_KCAL).roundToLong().toDouble()
                return if (derived <= MOST_KCAL) Energy(ReadAmount(derived, doubt = true), kj) else null
            }
        }
    }
}


/** What an amount in the text is measured in. */
private enum class Measure { KCAL, KJ, GRAM, MILLIGRAM, MILLILITRE, PERCENT }

/**
 * An amount as the text has it: [digits] is its number with a point for the comma and the letters that stand for digits
 * replaced. [fixed] when such a letter was taken for a digit ("O" for 0, "l" for 1), [less] for "<0,5".
 */
private class Amount(val digits: String, val measure: Measure?, val less: Boolean, val fixed: Boolean) {
    val number: Double = digits.toDouble()
    val decimal: Boolean get() = '.' in digits
}

/** The nutrients a table lists, with the names they have on a pack (lower case, without accents). */
private enum class Nutrient(private val names: Regex, val reading: LabelNutrient?) {
    SATURATED(Regex("""verzadig|saturate|saturee|gesattigt|gesaettigt|saturat|mattat fett"""), LabelNutrient.SATURATED_FAT),
    SUGARS(Regex("""suiker|sugar|sucre|zucker|socker|zuccher|azucar|sukker|sokeri|cukr"""), LabelNutrient.SUGARS),
    CARBS(Regex("""koolhydra|carbohydr|\bcarbs\b|glucide|kohlenhydrat|hidratos|carboidrat|kolhydrat|hiilihydr|sacharid"""), LabelNutrient.CARBS),
    FIBRE(Regex("""vezel|fibre|fiber|ballast|fibra|vlakn|kuitu"""), LabelNutrient.FIBRE),
    PROTEIN(Regex("""eiwit|protein|eiwei|bialko|bjelan"""), LabelNutrient.PROTEIN),
    SODIUM(Regex("""sodium|natrium"""), null),
    SALT(Regex("""zout|\bsalt\b|salz|\bsel\b|\bsale\b"""), LabelNutrient.SALT),
    FAT(Regex("""\bvet\b|vetten|\bfats?\b|\bfat,|fett|matieres grasses|grassi|lipid|\btuky\b"""), LabelNutrient.FAT),
    ENERGY(Regex("""energ|brennwert|calorie|kcal"""), LabelNutrient.ENERGY),
    ;

    companion object {
        /** Other fats than the two of the form: their rows would pass for the fat or the saturated fat. */
        private val OTHER_FATS = Regex("""onverzadig|ungesattigt|unsaturated|insatur|mono|poly|meervoudig|enkelvoudig|einfach|mehrfach|trans|omega""")

        /** The words of a fatty acid's line: it names the fat the acids are of, but is no row of its own. */
        private val ACID = Regex("""sauren|saeuren|zuren|acid|mastn|kyselin""")

        /** What a footnote about the recommended intake says: its amounts are not the product's. */
        private val INTAKE = Regex("""referen|adult|volwassen|erwachsen|apport|\bri\b|\bgda\b""")

        /** A name of [nutrient] at [start] until [end] in a folded text. */
        class Hit(val start: Int, val end: Int, val nutrient: Nutrient)

        /** The names of nutrients in [folded] in order, none inside another and none of a fatty acid; none at all in a line of other fats or of the recommended intake. */
        fun hits(folded: String): List<Hit> {
            if (OTHER_FATS.containsMatchIn(folded) || INTAKE.containsMatchIn(folded)) return emptyList()
            val all = entries.flatMap { n -> n.names.findAll(folded).map { Hit(it.range.first, it.range.last + 1, n) }.toList() }
                .filterNot { it.nutrient == FAT && ACID.containsMatchIn(wordAround(folded, it)) }
                .sortedWith(compareBy({ it.start }, { it.start - it.end }))
            return all.fold(emptyList()) { kept, hit -> if (kept.isNotEmpty() && hit.start < kept.last().end) kept else kept + hit }
        }

        private fun wordAround(text: String, hit: Hit): String {
            var start = hit.start
            var end = hit.end
            while (start > 0 && text[start - 1].isLetter()) start--
            while (end < text.length && text[end].isLetter()) end++
            return text.substring(start, end)
        }
    }
}

/** A piece of the text: one nutrient's name with what follows it up to the next name, or the amounts alone. */
private class Line(val text: String, named: Nutrient?) {
    val amounts: List<Amount> = findAmounts(text)

    /** Nothing but amounts and their units: a cell of the table on a line of its own, which no name belongs to (the "kcal" in it is a unit). */
    val onlyAmounts: Boolean = amounts.isNotEmpty() && AMOUNT.replace(text, " ").none { it.isLetterOrDigit() && it.lowercaseChar() !in "gmlkjcal" }

    val nutrient: Nutrient? = named.takeUnless { onlyAmounts }
}

/** [text] as the lines the recogniser made of it, without empty ones; each is named for its first nutrient. */
private fun linesOf(text: String): List<Line> =
    text.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { Line(it, Nutrient.hits(fold(it)).firstOrNull()?.nutrient) }

/**
 * [line] cut where another nutrient's name begins: a sentence "energie 1395 kJ / 333 kcal, vetten 0,9 g, ..." holds a row
 * for each. A line of one nutrient is left whole, however many languages name it, and what comes before the first name is a piece of its own.
 */
private fun piecesOf(line: Line): List<Line> {
    val hits = Nutrient.hits(fold(line.text))
    val starts = hits.filterIndexed { i, hit -> i == 0 || hit.nutrient != hits[i - 1].nutrient }
    if (starts.size < 2) return listOf(line)
    val cuts = (listOf(0) + starts.map { it.start } + line.text.length).distinct()
    return cuts.zipWithNext { from, to -> line.text.substring(from, to).let { piece -> Line(piece, starts.firstOrNull { it.start == from }?.nutrient) } }
}

/** Letters the recogniser has for digits, and the digit they stand for. */
private fun digitFor(c: Char): Char? = when (c) {
    'O', 'o' -> '0'
    'l', 'I', '|', 'i' -> '1'
    else -> null
}

private val AMOUNT = Regex(
    """(?:(kcal|kj|kd|g|ml)\s?)?([<≤]\s?)?([0-9OolI|i]+(?:[.,][0-9OolI|i]+)?|[.,][0-9]+)(?:(\s?)(kcal|kj|kd|kl|mg|µg|ug|ml|g|q|%))?""",
    RegexOption.IGNORE_CASE,
)

private fun measureOf(unit: String): Measure = when (unit.lowercase()) {
    "kcal" -> Measure.KCAL
    "kj", "kd", "kl" -> Measure.KJ
    "mg", "µg", "ug" -> Measure.MILLIGRAM
    "ml" -> Measure.MILLILITRE
    "%" -> Measure.PERCENT
    else -> Measure.GRAM
}

/** The amounts in [text] in order, without those of percentages: they are shares of the recommended intake. */
private fun findAmounts(text: String): List<Amount> = AMOUNT.findAll(text).mapNotNull { match ->
    val (leading, less, number, space, trailing) = match.destructured
    fun joined(index: Int) = text.getOrNull(index)?.isLetterOrDigit() == true
    // A unit that ends or starts a word ("Tg 2,8 g") is not this amount's.
    val unitBefore = leading.isNotEmpty() && !joined(match.range.first - 1)
    val unitAfter = trailing.isNotEmpty() && !joined(match.range.last + 1)
    val numberRange = match.groups[3]!!.range
    val start = if (unitBefore) match.range.first else numberRange.first
    val end = if (unitAfter) match.range.last else numberRange.last
    if (joined(start - 1) || joined(end + 1)) return@mapNotNull null
    // Letters alone are no number, but "Og" is 0 g and "lig" is 11 g: a unit right after the letters makes them one.
    if (number.none { it in '0'..'9' } && (!unitAfter || space.isNotEmpty() || number.length > 3)) return@mapNotNull null
    val digits = number.map { digitFor(it) ?: it }.joinToString("").replace(',', '.').let { if (it.startsWith(".")) "0$it" else it }
    val unit = if (unitAfter) trailing else if (unitBefore) leading else ""
    val measure = unit.takeIf { it.isNotEmpty() }?.let(::measureOf)
    if (measure == Measure.PERCENT || digits.toDoubleOrNull() == null) null
    else Amount(digits, measure, less.isNotEmpty(), fixed = number.any { digitFor(it) != null })
}.toList()

private val ACCENTS = mapOf(
    'à' to 'a', 'á' to 'a', 'â' to 'a', 'ã' to 'a', 'ä' to 'a', 'å' to 'a', 'ç' to 'c', 'è' to 'e', 'é' to 'e', 'ê' to 'e', 'ë' to 'e',
    'ì' to 'i', 'í' to 'i', 'î' to 'i', 'ï' to 'i', 'ñ' to 'n', 'ò' to 'o', 'ó' to 'o', 'ô' to 'o', 'õ' to 'o', 'ö' to 'o',
    'ù' to 'u', 'ú' to 'u', 'û' to 'u', 'ü' to 'u', 'ý' to 'y', 'ÿ' to 'y',
)

/** [text] in lower case without accents, each character one character, so that a place in it is a place in [text]: names are compared in this form. */
private fun fold(text: String): String = text.lowercase().map { if (it == 'ß') 's' else ACCENTS[it] ?: it }.joinToString("")

/**
 * What the lines above the first row say: whether the table is per 100 ml, and which of its columns is the one per 100 g
 * ([column], from the left) of how many ([columns], null when no line says). Without such a line the first is read.
 */
private class Header(val perMl: Boolean?, val column: Int, val columns: Int?) {
    companion object {
        private val PER_100 = Regex("""100\s?(g|9|ml)|\b(g|ml)\s?100\b""", RegexOption.IGNORE_CASE)
        private val COLUMN = Regex(
            """100\s?(?:g|9|ml)|(?:per |pro |par |na )?(?:portie|portion|serving|porcion)(?:\s?\(?\d{1,3}\s?(?:g|ml)\)?)?|\d{1,3}\s?(?:g|ml)\b""",
            RegexOption.IGNORE_CASE,
        )

        fun of(lines: List<Line>): Header {
            val per = lines.firstNotNullOfOrNull { PER_100.find(it.text) }
            val perMl = per?.let { (it.groupValues[1] + it.groupValues[2]).equals("ml", ignoreCase = true) }
            val firstRow = lines.indexOfFirst { it.nutrient != null && it.amounts.isNotEmpty() }
            val above = if (firstRow < 0) lines else lines.take(firstRow)
            val line = above.lastOrNull { PER_100.containsMatchIn(it.text) } ?: return Header(perMl, 0, null)
            val columns = COLUMN.findAll(line.text).map { it.value }.toList()
            return Header(perMl, columns.indexOfFirst { PER_100.containsMatchIn(it) }.coerceAtLeast(0), columns.size)
        }
    }
}

/**
 * The amounts next to each nutrient's name. They are on its line, or on the lines of their own after it ("Energy", then
 * "2528 kJ / 610 kcal"), or, when several names come first and the amounts after them, one run of lines for as many names.
 */
private fun rowsOf(lines: List<Line>): Map<Nutrient, List<Amount>> {
    val found = mutableMapOf<Nutrient, MutableList<Amount>>()
    fun add(nutrient: Nutrient, amounts: List<Amount>) = found.getOrPut(nutrient) { mutableListOf() }.addAll(amounts)
    // Names with no amounts yet, in the order they were met.
    val waiting = mutableListOf<Nutrient>()
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val nutrient = line.nutrient
        if (nutrient != null && line.amounts.isNotEmpty()) {
            add(nutrient, line.amounts)
            waiting.clear()
            i += 1
            // The other cells of the row, on lines of their own.
            while (i < lines.size && lines[i].onlyAmounts && lines[i].nutrient == null) add(nutrient, lines[i++].amounts)
        } else if (nutrient != null) {
            if (waiting.lastOrNull() != nutrient) waiting.add(nutrient)
            i += 1
        } else if (line.onlyAmounts && waiting.isNotEmpty()) {
            val run = lines.drop(i).takeWhile { it.onlyAmounts && it.nutrient == null }
            if (waiting.size == 1) run.forEach { add(waiting.first(), it.amounts) }
            else if (waiting.size == run.size) waiting.zip(run).forEach { (n, l) -> add(n, l.amounts) }
            waiting.clear()
            i += run.size
        } else {
            i += 1
        }
    }
    return found
}
