package dev.tobins.mealplanner.shopping

/**
 * What the picks need so little of, and that keeps so long, that it is probably at home (issue 782): nobody shops for 2 g
 * of sugar. Only a guess from the amount: nothing is kept about what is at home, so the list names such a food apart, to
 * be put on it again when it has run out. The sections and the limits were proposed with the issue, not chosen by the owner.
 */
object ProbablyAtHome {
    /** From this many grams on a food is one to buy, however large its pack: 100 g of rice is part of a meal, not a pinch. */
    const val TOO_MUCH_GRAMS = 100.0

    /** The largest part of a pack that is a little: an opened pack may well have less left than more than this. */
    const val PART_OF_PACK = 0.25

    /** The most that is a little of a food whose pack is not known. */
    const val WITHOUT_PACK_GRAMS = 50.0

    /** This much is always a little, also of a small pack: 10 g of a jar of 35 g of paprika. */
    const val ALWAYS_LITTLE_GRAMS = 10.0

    /** The sections whose foods keep for months, also once opened. */
    private val keeping = setOf(ShopSection.SAUCES, ShopSection.WORLD, ShopSection.BREAKFAST, ShopSection.BAKING, ShopSection.SNACKS)

    /** Whether a food of [section] keeps, so that a pinch of it without an amount ("pepper to taste") is probably at home. */
    fun keeps(section: ShopSection): Boolean = section in keeping

    /** Whether [grams] of a food of [section] are probably at home; [packGrams] is the weight of the pack it is sold in, null when not known. */
    fun isLittle(section: ShopSection, grams: Double, packGrams: Double?): Boolean {
        if (!keeps(section) || grams >= TOO_MUCH_GRAMS) return false
        val most = packGrams?.let { it * PART_OF_PACK } ?: WITHOUT_PACK_GRAMS
        return grams <= maxOf(most, ALWAYS_LITTLE_GRAMS)
    }

    /** Salt is at home whatever its amount: a recipe's 60 g for a brine is no reason to shop either. */
    fun isSalt(name: String): Boolean = name.trim().equals("Salt", ignoreCase = true)

    /** Water comes from the tap: it is never to buy, nor worth naming as at home. */
    fun isWater(name: String): Boolean = name.trim().equals("Water", ignoreCase = true)
}
