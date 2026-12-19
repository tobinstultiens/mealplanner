package dev.tobins.mealplanner.app.tracking

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.app.recipes.PIECE
import dev.tobins.mealplanner.app.ui.FormatLocale
import dev.tobins.mealplanner.app.ui.formatAmount
import dev.tobins.mealplanner.nutrition.portionKey
import dev.tobins.mealplanner.nutrition.units
import dev.tobins.mealplanner.nutrition.values
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/**
 * What the amount sheet of `docs/design/log-ux/Search.dc.html` shows and changes (issue 521): the amount of one [food] in
 * one of its units, typed on the sheet's own number keys. It opens with the amount it is given, selected, so that the first
 * key replaces it and a later key adds to it. The units are grams (millilitres for a drink), the food's portion and its
 * piece; choosing one puts in that unit's usual amount, selected again. The kcal follow every key.
 *
 * The sheet is the same wherever an amount of a food is asked (Log food, an entry of the diary, a scanned product and a new
 * food); what its buttons do is the caller's, which reads [amount] and [unit].
 */
class AmountSheetState(place: Place, private val decimal: Char = FormatLocale.English.decimalSeparator) {
    /** What the sheet keeps for a re-created activity: the food, what it opened with, and what is typed now. */
    @Serializable
    data class Place(
        val food: Ingredient,
        /** The amount and unit the sheet opened with: the one of last time, or the one the food starts in. */
        val startAmount: Double,
        val startUnit: String,
        /** Whether [startAmount] is what was logged of it last time, which the sheet then says. */
        val lastTime: Boolean = false,
        /** What is typed, with a point as the decimal separator; null while it is still [startAmount]. */
        val typed: String? = null,
        val unit: String = startUnit,
        val selected: Boolean = true,
        /**
         * The scanner's short form of the sheet (issue 523, `Scan.dc.html`): every portion of the food is a unit, its first one
         * first and grams after it, and the amount goes by [less] and [more] instead of the keys.
         */
        val everyPortion: Boolean = false,
        /** The ISO date of the entry of the diary whose amount the sheet changes (issue 524), which the sheet then says; null for a new one. */
        val loggedOn: String? = null,
    )

    val food: Ingredient = place.food
    val startAmount: Double = place.startAmount
    val startUnit: String = place.startUnit
    val lastTime: Boolean = place.lastTime
    private val everyPortion: Boolean = place.everyPortion
    val loggedOn: String? = place.loggedOn

    /** What is typed, with a point as the decimal separator, as the keys made it. */
    private var typed: String by mutableStateOf(place.typed ?: plain(place.startAmount))

    /** The unit the amount is in: one of [units]. */
    var unit: String by mutableStateOf(place.unit)
        private set

    /** Whether the number is selected, so that the next key replaces it. */
    var selected: Boolean by mutableStateOf(place.selected)
        private set

    val place: Place get() = Place(food, startAmount, startUnit, lastTime, typed, unit, selected, everyPortion, loggedOn)

    /** The number as the sheet shows it, with the language's decimal separator; `0` while nothing is typed. */
    val text: String get() = typed.ifEmpty { "0" }.replace('.', decimal)

    /** The amount typed, or null while it is nothing (no number, or zero). */
    val amount: Double? get() = typed.toDoubleOrNull()?.takeIf { it > 0 }

    /**
     * The base unit of the food (millilitres for a drink counted per 100 ml, else grams), then its portion, then a piece
     * when a piece's weight is known (a pack of wraps saved with its piece, issue 755: logged as "2 pieces"), then the unit
     * it opened in when that is another one. In the scanner's form ([Place.everyPortion]) a food with portions has them all,
     * the first one before the base unit.
     */
    val units: List<String> = buildList {
        val portions = food.portions.map { it.name }
        if (everyPortion && portions.isNotEmpty()) {
            add(portions.first())
            add(baseUnit(food))
            addAll(portions.drop(1))
        } else {
            add(baseUnit(food))
            portionUnit(food)?.let(::add)
        }
        if (food.gramsPerPiece != null && PIECE !in this) add(PIECE)
        if (none { portionKey(it) == portionKey(startUnit) } && food.units.any { portionKey(it) == portionKey(startUnit) }) add(startUnit)
    }

    /** The base unit of [food]: grams, or millilitres for a drink. */
    val baseUnit: String get() = baseUnit(food)

    /** What the amount weighs in the [baseUnit], or null while it cannot be known. */
    val weight: Double? get() = weight(counted)

    /** What one of [unit] weighs in the [baseUnit]: a portion's grams, a piece's; null when it cannot be known. */
    fun weightOfOne(unit: String): Double? = weight(amountOf(food, 1.0, unit))

    /** What the amount weighs and gives in [unit]; every number null while there is no amount. */
    internal val counted: FoodAmount get() = amount?.let { amountOf(food, it, unit) } ?: FoodAmount(null, null, null, null)

    /** Whether the amount weighs more than one food may ([MealFoodInput.MAX_GRAMS]), which the server refuses. */
    val tooMuch: Boolean get() = (counted.grams ?: 0.0) > MealFoodInput.MAX_GRAMS

    /** Whether the amount can be added or logged: there is one, and it is not [tooMuch]. */
    val ready: Boolean get() = amount != null && !tooMuch

    /** The kcal of the amount, whole, or null when they cannot be counted (no amount, no values). */
    val kcal: Int? get() = counted.kcal?.roundToInt()

    /** One more key: [key] is a digit or the decimal separator. A selected number is replaced; what is typed stays at [MAX_LENGTH] characters. */
    fun press(key: Char) {
        val before = if (selected) "" else typed
        selected = false
        val after = when {
            key.isDigit() -> if (before == "0") key.toString() else before + key
            key == '.' || key == ',' || key == decimal -> when {
                '.' in before -> before
                before.isEmpty() -> "0."
                else -> "$before."
            }
            else -> before
        }
        typed = if (after.length <= MAX_LENGTH) after else before
    }

    /**
     * One step less of the [unit] (issue 523): 5 of grams or millilitres, else one; nothing while that would leave nothing.
     * The number is no longer selected.
     */
    fun less() {
        val now = amount ?: return
        val after = now - step(unit)
        if (after > 0) set(after)
    }

    /** One step more of the [unit], as [less] goes down; nothing when that would weigh more than a food may ([MealFoodInput.MAX_GRAMS]). */
    fun more() {
        val after = (amount ?: 0.0) + step(unit)
        if ((amountOf(food, after, unit).grams ?: 0.0) <= MealFoodInput.MAX_GRAMS) set(after)
    }

    /** What [less] and [more] change the amount by in [unit]. */
    private fun step(unit: String): Double = if (unit == baseUnit(food)) BASE_STEP else 1.0

    private fun set(amount: Double) {
        typed = plain(amount)
        selected = false
    }

    /** Erases the last character, or the whole number while it is selected. */
    fun erase() {
        typed = if (selected) "" else typed.dropLast(1)
        selected = false
    }

    /**
     * The amount in [unit] instead, with that unit's usual amount selected: one of a portion or a piece; in grams or
     * millilitres what the amount weighs now (else what the sheet opened with, else 100); the amount it opened with in the unit it opened in.
     */
    fun choose(unit: String) {
        if (unit == this.unit || unit !in units) return
        val usual = when {
            portionKey(unit) == portionKey(startUnit) -> startAmount
            unit == baseUnit(food) -> (weight(counted) ?: weight(amountOf(food, startAmount, startUnit)))?.roundToInt()?.takeIf { it > 0 }?.toDouble() ?: 100.0
            else -> 1.0
        }
        this.unit = unit
        typed = plain(usual)
        selected = true
    }

    /** What [amount] weighs in the base unit: grams, or millilitres for a drink, which the server counts as grams of water when it has no density. */
    private fun weight(amount: FoodAmount): Double? {
        val grams = amount.grams ?: return null
        val perMl = food.gramsPerMl
        return if (baseUnit(food) == "ml" && perMl != null && perMl > 0) grams / perMl else grams
    }

    companion object {
        /** More characters than a food's amount needs: `1234` g, `2.25` portions. */
        const val MAX_LENGTH = 5

        /** What [less] and [more] change an amount in grams or millilitres by, as `Scan.dc.html` steps them. */
        const val BASE_STEP = 5.0

        /** The unit a food is weighed in: millilitres for a drink counted per 100 ml, else grams. */
        fun baseUnit(food: Ingredient): String = if (food.values?.basis == FoodBasis.PER_100_ML) "ml" else "g"

        /** The food's portion: the first one it has, else a piece when a piece's weight is known; null for none. */
        fun portionUnit(food: Ingredient): String? = food.portions.firstOrNull()?.name ?: PIECE.takeIf { food.gramsPerPiece != null }

        /** [amount] as the keys would have typed it, with a point. */
        private fun plain(amount: Double): String = formatAmount(amount, FormatLocale.English)
    }
}
