package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.DiaryWeek
import kotlin.math.roundToInt

/** How a day of the week's chart is drawn, and whether it counts. */
internal enum class DayKind {
    /** A day that is over and has entries: a bar in the main colour, counted in the averages. */
    FULL,

    /** A day that has entries and is not over (today): a grey bar, not counted. */
    GOING,

    /** A day without entries, or one still to come: a thin line, not counted. */
    EMPTY,
}

/** One day of the week's chart: its [date], the [kcal] it added up to and how it is [kind]. */
internal class DayBar(val date: String, val kcal: Int, val kind: DayKind)

/** The averages over the week's full days, each rounded to whole units; [days] is how many days they are of. */
internal class WeekAverages(val days: Int, val kcal: Int, val proteinG: Int, val fibreG: Int)

/**
 * What the Progress tab shows of a week (issue 477): a bar per day and the averages of the full days. A day counts
 * once it is over, so today is left out as a day without entries is: an unlogged day is not a day of zero kcal.
 */
internal class WeekProgress(val days: List<DayBar>, val averages: WeekAverages?, val kcalTarget: Int?, val proteinTarget: Int?, val fibreTarget: Int?) {
    companion object {
        /** The week as it stands on [today] (ISO date). */
        fun of(week: DiaryWeek, today: String): WeekProgress {
            val bars = week.days.map { day ->
                val kind = when {
                    day.entries == 0 -> DayKind.EMPTY
                    day.date < today -> DayKind.FULL
                    else -> DayKind.GOING
                }
                DayBar(day.date, day.eaten.kcal.roundToInt(), kind)
            }
            val full = week.days.filterIndexed { index, _ -> bars[index].kind == DayKind.FULL }.map { it.eaten }
            val averages = full.takeIf { it.isNotEmpty() }?.let { eaten ->
                WeekAverages(
                    days = eaten.size,
                    kcal = eaten.map { it.kcal }.average().roundToInt(),
                    proteinG = eaten.map { it.proteinG }.average().roundToInt(),
                    fibreG = eaten.map { it.fibreG }.average().roundToInt(),
                )
            }
            return WeekProgress(bars, averages, week.targets?.kcal, week.targets?.proteinG, week.targets?.fibreG)
        }
    }
}
