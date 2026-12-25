package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.DiaryTotals
import dev.tobins.mealplanner.api.DiaryWeek
import dev.tobins.mealplanner.api.DiaryWeekDay
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.ui.mondayOf
import dev.tobins.mealplanner.app.ui.plusDays
import kotlinx.serialization.encodeToString

/* The Progress tab's part of [FakeBackend]: the week of the diary. */

/**
 * `GET /api/diary/week/{date}`: the fake week of the diary, whatever [date] is. Monday and Tuesday are logged in full and
 * Wednesday (the fake backend's [FakeBackend.TODAY]) is still going, as in the design's picture; the other days have no
 * entries. A test may set [FakeBackend.diaryWeekLogged] to the days it wants logged.
 */
internal fun FakeBackend.diaryWeekRoute(date: String): String {
    val monday = mondayOf(date)
    val days = (0..6).map { offset ->
        val logged = diaryWeekLogged.getOrNull(offset)
        DiaryWeekDay(plusDays(monday, offset), logged?.let { 3 } ?: 0, logged ?: DiaryTotals())
    }
    return json.encodeToString(DiaryWeek(monday, targets.copy(fibreG = 30).takeUnless { weights.profileMissing }, days))
}

/** What the fake diary holds for Monday to Sunday: kcal, protein and fibre of the days with entries, null for a day without. */
internal val sampleWeek = listOf(
    DiaryTotals(kcal = 1880.0, proteinG = 150.0, fibreG = 30.0),
    DiaryTotals(kcal = 1790.0, proteinG = 142.0, fibreG = 26.0),
    DiaryTotals(kcal = 980.0, proteinG = 60.0, fibreG = 12.0),
)
