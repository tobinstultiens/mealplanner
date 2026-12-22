package dev.tobins.mealplanner.shopping

import dev.tobins.mealplanner.api.ShoppingRow
import kotlin.math.ceil

// How a row of the shopping list says what to pick up when it says no packs (issue 783): nobody asks for 124 g of onion.
// Only for the words of a row: what a tick keeps and what an offer saves go by the exact amounts.

/** Under this many grams a weight is rounded up to [LIGHT_STEP_GRAMS]. */
const val LIGHT_BELOW_GRAMS = 100.0
const val LIGHT_STEP_GRAMS = 10.0

/** Under this many grams, from [LIGHT_BELOW_GRAMS] on, a weight is rounded up to [MIDDLE_STEP_GRAMS]. */
const val MIDDLE_BELOW_GRAMS = 1000.0
const val MIDDLE_STEP_GRAMS = 50.0

/** From [MIDDLE_BELOW_GRAMS] on a weight is rounded up to this. */
const val HEAVY_STEP_GRAMS = 100.0

/** A hair over a step or a whole piece (rounding in the sums) does not call for the next one. */
private const val HAIR = 1e-9

/** [grams] rounded up to an amount one can ask for; one already on a step stays. */
fun roundedUpGrams(grams: Double): Double {
    val step = when {
        grams < LIGHT_BELOW_GRAMS -> LIGHT_STEP_GRAMS
        grams < MIDDLE_BELOW_GRAMS -> MIDDLE_STEP_GRAMS
        else -> HEAVY_STEP_GRAMS
    }
    return ceil(grams / step - HAIR) * step
}

/** The whole ones to take for [pieces]: half an onion is one onion. */
fun wholePieces(pieces: Double): Int = ceil(pieces - HAIR).toInt().coerceAtLeast(1)

/**
 * Whether the row says its pieces alone ("Onion, 2", [wholePieces]), and neither packs nor a weight: loose fruit and
 * vegetables, by the shop section, counted in whole ones only ([ShoppingRow.allPieces], which also holds for a count
 * written with a unit, listed in [ShoppingRow.otherAmounts] when the food has no weight per piece).
 */
fun ShoppingRow.saysPiecesAlone(): Boolean =
    category == ShopSection.FRUIT_VEG.title && allPieces && pieces != null
