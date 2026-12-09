package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.api.DiaryWeek
import dev.tobins.mealplanner.api.DiaryWeekDay
import dev.tobins.mealplanner.server.accounts.Profiles
import java.time.DayOfWeek
import java.time.temporal.TemporalAdjusters

/**
 * A week of the diary as the Progress tab shows it (issue 477): what each of its days added up to, counted as
 * [Diary.day] counts it, and how many entries it has, so that a day without entries is told from a day of zero kcal.
 */
class DiaryWeeks(private val diary: Diary, private val profiles: Profiles) {
    /** The week, Monday to Sunday, that holds [date]. */
    fun week(date: String): DiaryWeek {
        val monday = parseDate(date).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val days = (0L..6L).map { offset ->
            val day = diary.day(monday.plusDays(offset).toString())
            DiaryWeekDay(day.date, day.untimed.size + day.groups.sumOf { it.entries.size }, day.eaten)
        }
        return DiaryWeek(monday.toString(), profiles.state().targets, days)
    }
}
