// Frozen from v0.1.23 (70c4086077d1b6e2299a6c18030971e0ec4d7052) by scripts/freeze-api.sh. Do not edit: freeze again after a release.
package dev.tobins.mealplanner.released.api

import kotlinx.serialization.Serializable

/**
 * What the account usually eats around an hour (`GET /api/diary/usual?date=…&time=…`, issue 522): at most three foods or
 * combos, the one logged on most days first. [hour] is the hour asked for, rounded down (`16:00`), which the diary names
 * the section after. Empty when nothing is usual around it.
 */
@Serializable
data class UsualAround(val hour: String, val usual: List<UsualFood>)

/**
 * A food, or a combo, as it was logged last time around the hour: its [name] and the [items] in their amounts, which
 * [LogUsualInput] logs again, and their [kcal] as they were counted then. A food has one item; a combo ([combo]) has the
 * foods of its last group, and counts as one however many they are.
 */
@Serializable
data class UsualFood(val name: String, val combo: Boolean, val items: List<UsualItem>, val kcal: Double)

/** A food of the account in an amount of one of its units, with its [name] now. */
@Serializable
data class UsualItem(val ingredientId: Long, val name: String, val amount: Double, val unit: String)

/**
 * Body of `POST /api/diary/usual`: the [foods] eaten on [date] (ISO) at [time] (`HH:mm`, or the time it is logged when left
 * out), each counted from its values now, in one group of the day. With a [name] the group carries it, as a combo's does.
 * The answer is a [UsualLogged].
 */
@Serializable
data class LogUsualInput(val date: String, val time: String? = null, val name: String? = null, val foods: List<MealFoodInput>)

/** The answer of `POST /api/diary/usual`: the [day] as it is then, and the ids of exactly the [entryIds] this request created, which "Undo" removes. */
@Serializable
data class UsualLogged(val day: DiaryDay, val entryIds: List<Long>)
