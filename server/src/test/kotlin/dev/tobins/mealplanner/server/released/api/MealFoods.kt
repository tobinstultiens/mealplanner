// Frozen from v0.1.24 (014f9d1c37f5196c83cd4a401bea6f3fc9e55769) by scripts/freeze-api.sh. Do not edit: freeze again after a release.
package dev.tobins.mealplanner.released.api

import kotlinx.serialization.Serializable

/** A slot of the plan on one date ([date], ISO): where foods are planned, as a shopping row names them ([ShoppingItem.foodSlots]). */
@Serializable
data class PlannedSlot(val date: String, val slot: MealSlot)

/**
 * A food of the account, its ingredient [ingredientId] in [amount] of [unit], one of the units it has (`Ingredient.units`):
 * what the diary logs ([LogFoodsInput], [LogUsualInput]), what a combo holds ([ComboInput]), and the body of
 * `PUT /api/diary/entries/{id}/food`, which changes an entry's food. Named after the foods of a slot of the plan (issue
 * 358), which it was made for and which issue 479 removed.
 */
@Serializable
data class MealFoodInput(val ingredientId: Long, val amount: Double, val unit: String) {
    companion object {
        /** The most a food may weigh, in grams: more is a typing mistake rather than an amount; the server refuses it, the app's amount sheet waits below it. */
        const val MAX_GRAMS = 5000.0
    }
}
