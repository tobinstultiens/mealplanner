package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.DailyTargets
import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.DiaryEntry
import dev.tobins.mealplanner.api.DiaryGroup
import dev.tobins.mealplanner.api.DiaryTotals
import dev.tobins.mealplanner.api.EntryTimeInput
import dev.tobins.mealplanner.api.LogUsualInput
import dev.tobins.mealplanner.api.LoggedFood
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.UsualAround
import dev.tobins.mealplanner.api.UsualFood
import dev.tobins.mealplanner.api.UsualItem
import dev.tobins.mealplanner.api.UsualLogged
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.FakeBackend.Refusal
import dev.tobins.mealplanner.app.ui.daysBetween
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/* The diary's part of [FakeBackend] (issue 466): a day by time of day and the changes of its entries, as the server answers them. */

/** The targets of the diary: those of the plan's day, with carbs and fat set. */
internal fun FakeBackend.diaryTargets() = targets.copy(carbsG = 230, fatG = 70)

private fun entry(id: Long, date: String, time: String, name: String, amount: Double, unit: String, kcal: Double, p: Double, c: Double, f: Double, fibre: Double, ingredientId: Long) =
    DiaryEntry(id, date, time, "$amount $unit $name", kcal, p, c, f, fibre, LoggedFood(ingredientId, name, amount, unit))

/**
 * What the day [date] holds: with [FakeBackend.diary], the three groups of the design on [FakeBackend.TODAY] and the two days
 * before it (breakfast at 07:30, lunch at 12:30, a snack at 15:30), and nothing later; otherwise nothing. What was changed
 * since is kept.
 */
internal fun FakeBackend.diaryEntriesOf(date: String): List<DiaryEntry> = diaryEntries.getOrPut(date) {
    if (!diary || daysBetween(date, FakeBackend.TODAY) !in 0..2) return@getOrPut emptyList()
    val first = java.time.LocalDate.parse(date).toEpochDay() * 100
    listOf(
        entry(first + 1, date, "07:30", "Skyr, plain", 300.0, "g", 189.0, 33.0, 12.0, 1.0, 0.0, 301),
        entry(first + 2, date, "07:30", "Rolled oats", 40.0, "g", 148.0, 5.0, 24.0, 3.0, 4.0, 302),
        entry(first + 3, date, "07:30", "Blueberries", 100.0, "g", 57.0, 1.0, 12.0, 0.3, 2.4, 303),
        entry(first + 4, date, "12:30", "Wholegrain bread", 70.0, "g", 168.0, 6.0, 30.0, 2.0, 5.0, 304),
        entry(first + 5, date, "12:30", "Chicken breast slices", 60.0, "g", 62.0, 12.0, 0.5, 1.0, 0.0, 305),
        entry(first + 6, date, "12:30", "Hummus", 30.0, "g", 80.0, 2.0, 3.0, 6.0, 1.0, 306),
        entry(first + 7, date, "15:30", "Apple", 1.0, "piece", 78.0, 0.4, 20.0, 0.2, 3.0, 307),
        entry(first + 8, date, "15:30", "Protein bar chocolate", 1.0, "bar", 171.0, 14.0, 15.0, 6.0, 3.0, proteinBar.id),
    )
}

/** The day as `GET /api/diary/{date}` answers it: the entries by time, and what they add up to. */
internal fun FakeBackend.diaryDay(date: String): DiaryDay {
    val entries = diaryEntriesOf(date)
    val timed = entries.filter { it.time != null }.groupBy { it.time!! }.toSortedMap()
    return DiaryDay(
        date = date,
        targets = diaryTargets(),
        untimed = entries.filter { it.time == null },
        groups = timed.map { (time, group) -> DiaryGroup(time.filter(Char::isDigit).toLong(), time, group, groupNames["$date $time"]) },
        eaten = DiaryTotals(
            entries.sumOf { it.kcal ?: 0.0 }, entries.sumOf { it.proteinG ?: 0.0 }, entries.sumOf { it.carbsG ?: 0.0 },
            entries.sumOf { it.fatG ?: 0.0 }, entries.sumOf { it.fibreG ?: 0.0 },
        ),
    )
}

/**
 * `PUT /api/diary/entries/{id}/time` and `/food`, `DELETE /api/diary/entries/{id}`: the entry changed (a food in another
 * amount counts in proportion), and the day it is on, as the server answers.
 */
internal fun FakeBackend.diaryEntryRoute(method: String, path: String, parts: List<String>, sent: String): String {
    changes += "$method $path $sent".trim()
    val id = parts[3].toLong()
    val date = diaryEntries.entries.firstOrNull { (_, entries) -> entries.any { it.id == id } }?.key ?: throw Refusal(404, "No log entry with id $id")
    diaryEntries[date] = diaryEntriesOf(date).let { entries ->
        when {
            method == "DELETE" -> entries.filterNot { it.id == id }
            parts.getOrNull(4) == "time" -> entries.map { if (it.id == id) it.copy(time = json.decodeFromString<EntryTimeInput>(sent).time) else it }
            else -> entries.map { if (it.id == id) recounted(it, json.decodeFromString<MealFoodInput>(sent)) else it }
        }
    }
    return json.encodeToString(diaryDay(date))
}

private fun recounted(entry: DiaryEntry, input: MealFoodInput): DiaryEntry {
    val food = entry.food ?: throw Refusal(409, "Not a food")
    val scale = input.amount / food.amount
    return entry.copy(
        food = food.copy(amount = input.amount),
        kcal = entry.kcal?.times(scale), proteinG = entry.proteinG?.times(scale), carbsG = entry.carbsG?.times(scale),
        fatG = entry.fatG?.times(scale), fibreG = entry.fibreG?.times(scale),
    )
}

/** What the fake account usually eats in the morning (issue 522): a food in a portion, a food in grams and a combo of two. */
internal val sampleUsual = listOf(
    UsualFood("Skyr, plain", false, listOf(UsualItem(301, "Skyr, plain", 300.0, "g")), 189.0),
    UsualFood("Apple", false, listOf(UsualItem(307, "Apple", 1.0, "piece")), 78.0),
    UsualFood("Morning bowl", true, listOf(UsualItem(302, "Rolled oats", 40.0, "g"), UsualItem(303, "Blueberries", 100.0, "g")), 205.0),
)

/** `GET /api/diary/usual?date&time`: [FakeBackend.usual] around the hour of the time, as the server answers. */
internal fun FakeBackend.diaryUsual(time: String): UsualAround = UsualAround("${time.substringBefore(':')}:00", usual)

/**
 * `POST /api/diary/usual`: the foods logged as one group at the time sent, each with its share of the kcal of the usual food
 * it came from (the fake has no catalogue to count from); the day as the server answers.
 */
internal fun FakeBackend.logUsual(sent: String): String {
    changes += "POST /api/diary/usual $sent"
    val input = json.decodeFromString<LogUsualInput>(sent)
    val time = input.time ?: "12:00"
    val day = diaryEntriesOf(input.date)
    val next = day.maxOfOrNull { it.id } ?: 0L
    val kcalOf = usual.flatMap { u -> u.items.map { it.ingredientId to u.kcal / u.items.size } }.toMap()
    diaryEntries[input.date] = day + input.foods.mapIndexed { index, f ->
        val kcal = kcalOf[f.ingredientId] ?: 100.0
        DiaryEntry(next + 1 + index, input.date, time, "${f.amount} ${f.unit}", kcal, 0.0, 0.0, 0.0, 0.0, LoggedFood(f.ingredientId, usual.flatMap { it.items }.firstOrNull { it.ingredientId == f.ingredientId }?.name ?: "Food", f.amount, f.unit))
    }
    input.name?.let { groupNames["${input.date} $time"] = it }
    return json.encodeToString(UsualLogged(diaryDay(input.date), diaryEntries.getValue(input.date).filter { it.id > next }.map { it.id }))
}
