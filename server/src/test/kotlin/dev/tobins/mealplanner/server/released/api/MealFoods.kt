// Frozen from v0.1.22 (32609dd76e1655c21f5d35d0d9816682e1a0e631) by scripts/freeze-api.sh. Do not edit: freeze again after a release.
package dev.tobins.mealplanner.released.api

import kotlinx.serialization.Serializable

/**
 * One food planned in a slot of the plan (issue 358): an ingredient or product of the account's catalogue in the [amount]
 * of the [unit] it was picked in ("2 bar"), kept so, so that the slot shows it that way and it is changed in it. A slot
 * holds foods alone ([PlannedMeal.foodsOnly]) or next to its recipe; [PlannedMeal.foods] lists them in the order they
 * were added.
 */
@Serializable
data class MealFood(
    /** The food's own id in its slot, for `PUT` and `DELETE /api/plans/{weekStart}/meals/{day}/{slot}/foods/{id}`. */
    val id: Long,
    val ingredientId: Long,
    val name: String,
    val amount: Double,
    /** `g`, `ml`, `piece` or the name of one of the ingredient's portions (`bar`). */
    val unit: String,
    /** What the amount weighs, a volume counted at its density or else as water; null when that is not known. */
    val grams: Double? = null,
    val kcal: Double = 0.0,
    val proteinG: Double = 0.0,
    val fibreG: Double = 0.0,
    /** False when it counts as nothing: the ingredient has no values, or its amount cannot be weighed. */
    val counted: Boolean = true,
)

/** A slot of the plan on one date ([date], ISO): where foods are planned, as a shopping row names them ([ShoppingItem.foodSlots]). */
@Serializable
data class PlannedSlot(val date: String, val slot: MealSlot)

/**
 * A food of the account, its ingredient [ingredientId] in [amount] of [unit], one of the units it has (`Ingredient.units`):
 * what the diary logs ([LogFoodsInput], [LogUsualInput]), what a combo holds ([ComboInput]), and the body of
 * `PUT /api/log/{id}/food` and `PUT /api/diary/entries/{id}/food`, which change an entry's food. Named after the foods of a
 * slot of the plan (issue 358), which it was made for and which issue 479 removed.
 */
@Serializable
data class MealFoodInput(val ingredientId: Long, val amount: Double, val unit: String) {
    companion object {
        /** The most a food may weigh, in grams: more is a typing mistake rather than an amount; the server refuses it, the app's amount sheet waits below it. */
        const val MAX_GRAMS = 5000.0
    }
}
