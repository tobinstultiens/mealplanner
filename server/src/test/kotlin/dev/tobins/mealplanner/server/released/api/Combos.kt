// Frozen from v0.1.23 (70c4086077d1b6e2299a6c18030971e0ec4d7052) by scripts/freeze-api.sh. Do not edit: freeze again after a release.
package dev.tobins.mealplanner.released.api

import kotlinx.serialization.Serializable

/**
 * A combo (issue 467): the account's own named set of foods eaten together, such as a snack of two or three foods, saved
 * once and logged in one go (`POST /api/diary/combos`). Logging it copies its foods into the day as one group with its
 * name ([DiaryGroup.name]), so that a combo changed or deleted later leaves what was logged as it was.
 */
@Serializable
data class Combo(val id: Long, val name: String, val foods: List<ComboFood>)

/**
 * A food of a combo in [amount] of [unit] (`g`, `ml`, `piece` or one of its portions' names). [ingredientId] is null once
 * the food is gone from the catalogue: [name] is then the name it had when it was put in the combo, and logging the combo
 * logs its other foods. While the food is there, [name] is its name now.
 */
@Serializable
data class ComboFood(val ingredientId: Long? = null, val name: String, val amount: Double, val unit: String)

/**
 * Body of `POST /api/combos` (a new combo) and of `PUT /api/combos/{id}` (a combo's name and foods replaced): its [name]
 * and the account's [foods], each in an amount of one of its units, in the order they are listed. A food gone from the
 * catalogue cannot be sent, so a combo changed so loses its gone foods.
 */
@Serializable
data class ComboInput(val name: String, val foods: List<MealFoodInput>)

/** Body of `PUT /api/combos/{id}/name`: the combo renamed, its foods as they are, gone ones too. */
@Serializable
data class ComboName(val name: String)

/**
 * Body of `POST /api/combos/from-group`: a new combo named [name] of the foods of the diary's group [groupId]
 * ([DiaryGroup.id]), in their amounts and units. Typed entries and foods gone from the catalogue are not foods it can
 * hold, and are left out.
 */
@Serializable
data class ComboFromGroupInput(val groupId: Long, val name: String)

/**
 * Body of `POST /api/diary/combos`: the account's combo [comboId] eaten on [date] (ISO) at [time] (`HH:mm`, or the time
 * it is logged when left out), each food counted from its values now. The answer is the day's [DiaryDay].
 */
@Serializable
data class LogComboInput(val date: String, val time: String? = null, val comboId: Long)

/**
 * A food the account logged, in the [amount] and [unit] it was picked in last, so that it is logged again with one tap and
 * its amount sheet starts there. [name] is the food's name now. `GET /api/diary/logged-foods` answers every food the account
 * logged (issue 764), newest first; `GET /api/diary/recent-foods`, which apps before it ask, the first [LISTED] of them.
 */
@Serializable
data class RecentFood(val ingredientId: Long, val name: String, val amount: Double, val unit: String) {
    companion object {
        /** How many foods the Recent list of Log food holds: about what a screen lists to pick from at a glance. */
        const val LISTED = 20
    }
}

/**
 * A food of the account used lately (`GET /api/foods/used-lately`, issue 639): put into one of its recipes or logged in its
 * diary. [name] is the food's name now.
 */
@Serializable
data class UsedFood(val ingredientId: Long, val name: String)
