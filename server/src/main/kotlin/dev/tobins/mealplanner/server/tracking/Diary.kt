package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.DiaryEntry
import dev.tobins.mealplanner.api.DiaryGroup
import dev.tobins.mealplanner.api.DiaryTotals
import dev.tobins.mealplanner.api.RecentFood
import dev.tobins.mealplanner.server.accounts.Profiles
import dev.tobins.mealplanner.server.db.FoodLog
import java.time.LocalDate

/**
 * A day of the diary (issue 465): the log by time of day, in the groups it was logged in, with the five numbers eaten
 * against the targets. It reads the log alone, as the day of apps before it does ([FoodLogging.day]). And
 * the foods logged lately, to log one again (issue 467), and on how many days each food was logged (issue 475).
 */
class Diary(private val store: TrackingStore, private val profiles: Profiles) {
    fun day(date: String): DiaryDay {
        val day = parseDate(date).toString()
        val entries = store.entriesOn(day)
        // Only an entry from before times has none; it was logged with no group either.
        val (untimed, timed) = entries.partition { it.time == null || it.groupId == null }
        val names = store.groupNamesOn(day)
        val groups = timed.groupBy { it.groupId!! }.map { (id, rows) ->
            DiaryGroup(id, rows.minOf { it.time!! }, rows.map { it.toDiaryEntry() }, names[id])
        }
        return DiaryDay(
            date = day,
            targets = profiles.state().targets,
            untimed = untimed.map { it.toDiaryEntry() },
            groups = groups.sortedWith(compareBy({ it.time }, { it.id })),
            eaten = totalOf(entries),
        )
    }

    /**
     * The account's [RecentFood.LISTED] foods logged most recently, the first of [loggedFoods]: the Recent list of apps
     * before issue 764, and the diary's part of the foods used lately ([UsedLately]).
     */
    fun recentFoods(): List<RecentFood> = loggedFoods().take(RecentFood.LISTED)

    /**
     * Every food the account logged, newest first, each once, in the amount and unit it was picked in last (logged, or its
     * amount changed), however long ago (issue 764): Log food starts a food's amount sheet there, and lists the first
     * [RecentFood.LISTED] as Recent. A food gone from the catalogue cannot be logged again and is not among them.
     */
    fun loggedFoods(): List<RecentFood> =
        store.loggedFoods().map { RecentFood(it.ingredientId!!, it.name, it.amount, it.unit) }

    /**
     * On how many days from [from] to [until] (both included) each food of the account was logged, by ingredient id; a
     * food logged twice on a day counts that day once. Only an entry of a food counts: one logged on its own or through a
     * combo, whose foods are entries of their own. A typed entry, a serving of a recipe (one entry without its
     * ingredients) and an entry whose food is gone name no food. For the shopping list's suggestions to stock up (issue 475).
     */
    fun daysLogged(from: LocalDate, until: LocalDate): Map<Long, Int> =
        store.daysLoggedByFood(from.toString(), until.toString()).associate { it.ingredientId to it.days.toInt() }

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
