// Frozen from v0.1.17 (00a6fdd20aed3f6f2a208998606a90b23c2eee2e) by scripts/freeze-api.sh. Do not edit: freeze again after a release.
package dev.tobins.mealplanner.released.api

import kotlinx.serialization.Serializable

/**
 * Response of `GET /api/diary/week/{date}` (issue 477): the seven days, Monday to Sunday, of the week that holds `date`,
 * with what each added up to, so that the Progress tab reads a week in one request.
 */
@Serializable
data class DiaryWeek(
    /** The week's Monday, ISO date. */
    val from: String,
    /** The targets as they are now (null until a profile exists), the same for every day. */
    val targets: DailyTargets?,
    /** Monday to Sunday, every day of the week, those without entries too. */
    val days: List<DiaryWeekDay>,
)

/** One day of a [DiaryWeek]: how many entries it has and what they add up to ([DiaryDay.eaten]). */
@Serializable
data class DiaryWeekDay(val date: String, val entries: Int, val eaten: DiaryTotals)
