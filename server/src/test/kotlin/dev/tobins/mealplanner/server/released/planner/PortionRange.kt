// Frozen from v0.1.21 (76b6d43a87810f677f38e1a1e5a3c3c4b67a3c85) by scripts/freeze-api.sh. Do not edit: freeze again after a release.
package dev.tobins.mealplanner.released.planner

import dev.tobins.mealplanner.released.api.Profile
import kotlin.math.roundToInt

/**
 * How large one meal may be, in servings of its recipe: the profile's "portion per meal" (issue 227).
 * Meals are sized in quarter servings within it; the profile is saved only when the range is one ([problems]).
 */
data class PortionRange(val min: Double = DEFAULT_MIN, val max: Double = DEFAULT_MAX) {
    /** Why this range cannot be saved, worded like the rest of the profile's problems; empty when it can. */
    fun problems(): List<String> = buildList {
        if (min !in LOWEST..HIGHEST) add("minPortions must be between 0.25 and 3")
        if (max !in LOWEST..HIGHEST) add("maxPortions must be between 0.25 and 3")
        if (!isQuarter(min)) add("minPortions must be in quarter servings")
        if (!isQuarter(max)) add("maxPortions must be in quarter servings")
        if (min > max) add("minPortions must not be more than maxPortions")
    }

    companion object {
        /** Portions go up and down by a quarter serving. */
        const val STEP = 0.25
        const val DEFAULT_MIN = 0.75
        const val DEFAULT_MAX = 1.5

        /** The smallest [min] and the largest [max] a profile may set. */
        const val LOWEST = 0.25
        const val HIGHEST = 3.0

        /** The range of [profile], or the defaults without one. */
        fun of(profile: Profile?): PortionRange =
            profile?.let { PortionRange(it.minPortions, it.maxPortions) } ?: PortionRange()

        private fun quarters(servings: Double): Int = (servings / STEP).roundToInt()

        private fun isQuarter(servings: Double): Boolean = servings.isFinite() && quarters(servings) * STEP == servings
    }
}
