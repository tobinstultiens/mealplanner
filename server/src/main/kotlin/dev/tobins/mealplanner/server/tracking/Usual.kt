package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.api.UsualAround
import dev.tobins.mealplanner.api.UsualFood
import dev.tobins.mealplanner.api.UsualItem
import dev.tobins.mealplanner.server.db.SelectUsualCandidates
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.min

/**
 * What the account usually eats around an hour (issue 522), for the diary to log in one press. A food, or a combo, is
 * usual around an hour when it was logged within [WINDOW_MINUTES] of that hour (round the clock: 23:00 is two hours from
 * 01:00) on at least [MIN_DAYS] different days of the last [DAYS] (the day asked for included). The one logged on most
 * days comes first, the one logged latest decides a tie; at most [LIMIT] are offered.
 *
 * A combo is the foods of one group that carries its name: they count as that combo and not as their foods, and it is
 * known by its name, whatever the combo has become since. Typed entries, servings of recipes and foods gone from the
 * catalogue are no food to log again and count for nothing. What is offered is the last time: the food in the amount and
 * unit of its last entry, the combo as its last group had it.
 */
class Usual(private val store: TrackingStore) {
    fun around(date: String, time: String): UsualAround {
        val day = parseDate(date)
        val asked = LocalTime.parse(parseTime(time))
        val hour = asked.hour * 60
        val rows = store.usualCandidates(day.minusDays(DAYS - 1L).toString(), day.toString())
        val usual = occurrences(rows).filter { distanceMinutes(it.minute, hour) <= WINDOW_MINUTES }
            .groupBy { it.key }.values
            .filter { times -> times.map { it.date }.toSet().size >= MIN_DAYS }
            .sortedWith(compareByDescending<List<Occurrence>> { times -> times.map { it.date }.toSet().size }.thenByDescending { times -> times.maxOf { it.at } })
            .take(LIMIT)
            .map { times -> times.maxBy { it.at }.toUsualFood() }
        return UsualAround("%02d:00".format(asked.hour), usual)
    }

    /** One time a food was logged, or a combo (its group): when, and the entries it was. */
    private class Occurrence(val key: String, val date: String, val time: String, val rows: List<SelectUsualCandidates>) {
        val minute: Int = LocalTime.parse(time).let { it.hour * 60 + it.minute }

        /** When it was, to the last entry: a later moment sorts higher. */
        val at: String = "$date $time ${rows.maxOf { it.id }.toString().padStart(19, '0')}"

        fun toUsualFood(): UsualFood {
            val combo = rows.first().groupName != null
            val items = rows.map { UsualItem(it.ingredientId!!, it.foodName, it.amount!!, it.unit!!) }
            return UsualFood(if (combo) rows.first().groupName!! else items.single().name, combo, items, rows.sumOf { it.kcal ?: 0.0 })
        }
    }

    /** The entries as the times something was logged: one for each entry of a food, one for each group of a combo, at its first entry's time. */
    private fun occurrences(rows: List<SelectUsualCandidates>): List<Occurrence> {
        val (combos, foods) = rows.partition { it.groupName != null }
        val ofCombos = combos.groupBy { it.groupId }.values.map { group ->
            Occurrence("combo:${group.first().groupName!!.lowercase()}", group.first().date, group.minOf { it.time!! }, group)
        }
        return ofCombos + foods.map { Occurrence("food:${it.ingredientId}", it.date, it.time!!, listOf(it)) }
    }

    /** How far apart two times of day are, in minutes, going round midnight the short way. */
    private fun distanceMinutes(a: Int, b: Int): Int = abs(a - b).let { min(it, MINUTES_A_DAY - it) }

    private companion object {
        const val WINDOW_MINUTES = 120
        const val MIN_DAYS = 3
        const val DAYS = 30
        const val LIMIT = 3
        const val MINUTES_A_DAY = 24 * 60
    }
}
