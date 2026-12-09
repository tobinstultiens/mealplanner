package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.DiaryEntry
import dev.tobins.mealplanner.api.DiaryGroup
import dev.tobins.mealplanner.api.DiaryTotals
import dev.tobins.mealplanner.server.accounts.Profiles
import dev.tobins.mealplanner.server.db.FoodLog

/**
 * A day of the diary (issue 465): the log by time of day, in the groups it was logged in, with the five numbers eaten
 * against the targets. It reads the log alone; the plan's meals stay on the installed app's day ([FoodLogging.day]).
 */
class Diary(private val store: TrackingStore, private val profiles: Profiles) {
    fun day(date: String): DiaryDay {
        val day = parseDate(date).toString()
        val entries = store.entriesOn(day)
        // Only an entry from before times has none; it was logged with no group either.
        val (untimed, timed) = entries.partition { it.time == null || it.groupId == null }
        val groups = timed.groupBy { it.groupId!! }.map { (id, rows) ->
            DiaryGroup(id, rows.minOf { it.time!! }, rows.map { it.toDiaryEntry() })
        }
        return DiaryDay(
            date = day,
            targets = profiles.state().targets,
            untimed = untimed.map { it.toDiaryEntry() },
            groups = groups.sortedWith(compareBy({ it.time }, { it.id })),
            eaten = totalOf(entries),
        )
    }

    /** What [entries] add up to: each number of the entries that know it. */
    private fun totalOf(entries: List<FoodLog>) = DiaryTotals(
        kcal = entries.sumOf { it.kcal ?: 0.0 },
        proteinG = entries.sumOf { it.proteinG ?: 0.0 },
        carbsG = entries.sumOf { it.carbsG ?: 0.0 },
        fatG = entries.sumOf { it.fatG ?: 0.0 },
        fibreG = entries.sumOf { it.fibreG ?: 0.0 },
    )

    private fun FoodLog.toDiaryEntry() = DiaryEntry(
        id = id,
        date = date,
        time = time,
        description = description,
        kcal = kcal,
        proteinG = proteinG,
        carbsG = carbsG,
        fatG = fatG,
        fibreG = fibreG,
        food = loggedFood(),
    )
}
