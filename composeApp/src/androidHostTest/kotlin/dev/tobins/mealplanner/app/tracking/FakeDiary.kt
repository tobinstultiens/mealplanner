package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.Combo
import dev.tobins.mealplanner.api.ComboFromGroupInput
import dev.tobins.mealplanner.api.DailyTargets
import dev.tobins.mealplanner.api.DiaryCopied
import dev.tobins.mealplanner.api.DiaryCopyInput
import dev.tobins.mealplanner.api.DiaryRemoveInput
import dev.tobins.mealplanner.api.DiaryRemoved
import dev.tobins.mealplanner.api.DiaryRestoreInput
import dev.tobins.mealplanner.api.EntryPlaceInput
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.Portion
import dev.tobins.mealplanner.api.RemovedEntry
import dev.tobins.mealplanner.app.ingredients.nevo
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

/** The id of the fake's group at [time] of [date]: one group a time of a day, its id of both, so that no two days share one. */
private fun groupId(date: String, time: String) = java.time.LocalDate.parse(date).toEpochDay() * 10_000 + time.filter(Char::isDigit).toLong()

/**
 * The account's foods of the diary's entries (issue 524), each with a portion, so that an entry opens the amount sheet:
 * counted by NEVO, so none offers "Edit food". The protein bar is the account's own (see [FakeBackend.proteinBar]).
 */
internal val FakeBackend.diaryFoods: List<Ingredient> get() = listOf(
    Ingredient(301, "Skyr, plain", nevo(9301, "Skyr plain", "Skyr naturel", 63.0, 11.0), null, null, null, null, false, portions = listOf(Portion("pot", 450.0))),
    Ingredient(302, "Rolled oats", nevo(9302, "Oats rolled", "Havervlokken", 370.0, 12.5), null, null, null, null, false, portions = listOf(Portion("scoop", 40.0))),
    Ingredient(303, "Blueberries", nevo(9303, "Blueberries", "Blauwe bessen", 57.0, 0.7), null, null, null, null, false, portions = listOf(Portion("handful", 50.0))),
    Ingredient(304, "Wholegrain bread", nevo(9304, "Bread wholegrain", "Volkorenbrood", 240.0, 8.6), null, null, null, null, false, portions = listOf(Portion("slice", 35.0))),
    Ingredient(305, "Chicken breast slices", nevo(9305, "Chicken breast slices", "Kipfilet beleg", 103.0, 20.0), null, null, null, null, false, portions = listOf(Portion("slice", 15.0))),
    Ingredient(306, "Hummus", nevo(9306, "Hummus", "Hummus", 267.0, 7.0), null, null, null, null, false, portions = listOf(Portion("spoon", 15.0))),
    Ingredient(307, "Apple", nevo(9307, "Apple", "Appel", 60.0, 0.3), 130.0, null, null, null, false),
)

/** The day as `GET /api/diary/{date}` answers it: the entries by time, and what they add up to. */
internal fun FakeBackend.diaryDay(date: String): DiaryDay {
    val entries = diaryEntriesOf(date)
    val timed = entries.filter { it.time != null }.groupBy { it.time!! }.toSortedMap()
    return DiaryDay(
        date = date,
        targets = diaryTargets(),
        untimed = entries.filter { it.time == null },
        groups = timed.map { (time, group) -> DiaryGroup(groupId(date, time), time, group, groupNames["$date $time"]) },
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

/** Where entry [id] is: its date; a 404 as the server's when there is none such. */
private fun FakeBackend.dateOf(id: Long): String =
    diaryEntries.entries.firstOrNull { (_, entries) -> entries.any { it.id == id } }?.key ?: throw Refusal(404, "No log entry with id $id")

/**
 * The routes of an entry or a meal changed as a whole (issue 524), as the server answers them: a meal or an entry copied,
 * an entry moved, entries removed with what they were and put back, a combo made of a meal and deleted. Null for any other.
 */
internal fun FakeBackend.diaryChangeRoute(method: String, parts: List<String>, sent: String): String? {
    val path = "/" + parts.joinToString("/")
    val copy = method == "POST" && parts.getOrNull(1) == "diary" && parts.getOrNull(4) == "copy"
    return when {
        copy && parts[2] == "groups" -> {
            changes += "POST $path $sent"
            val id = parts[3].toLong()
            val (date, entries) = diaryEntries.entries.map { it.key to it.value }
                .firstNotNullOfOrNull { (date, entries) -> entries.filter { it.time != null && groupId(date, it.time!!) == id }.takeIf { it.isNotEmpty() }?.let { date to it } }
                ?: throw Refusal(404, "No group with id $id")
            val input = json.decodeFromString<DiaryCopyInput>(sent)
            groupNames["$date ${entries.first().time}"]?.let { groupNames["${input.date} ${input.time}"] = it }
            copied(input, entries)
        }
        copy && parts[2] == "entries" -> {
            changes += "POST $path $sent"
            val id = parts[3].toLong()
            copied(json.decodeFromString(sent), diaryEntriesOf(dateOf(id)).filter { it.id == id })
        }
        method == "PUT" && parts.getOrNull(2) == "entries" && parts.getOrNull(4) == "place" -> {
            changes += "PUT $path $sent"
            val id = parts[3].toLong()
            val input = json.decodeFromString<EntryPlaceInput>(sent)
            val from = dateOf(id)
            val entry = diaryEntriesOf(from).single { it.id == id }
            diaryEntries[from] = diaryEntriesOf(from).filterNot { it.id == id }
            diaryEntries[input.date] = diaryEntriesOf(input.date) + entry.copy(date = input.date, time = input.time)
            json.encodeToString(diaryDay(input.date))
        }
        method == "POST" && path == "/api/diary/remove" -> {
            changes += "POST $path $sent"
            val input = json.decodeFromString<DiaryRemoveInput>(sent)
            val removed = input.entryIds.mapNotNull { id ->
                val date = diaryEntries.entries.firstOrNull { (_, entries) -> entries.any { it.id == id } }?.key ?: return@mapNotNull null
                val entry = diaryEntriesOf(date).single { it.id == id }
                diaryEntries[date] = diaryEntriesOf(date).filterNot { it.id == id }
                RemovedEntry(
                    entry.id, entry.date, entry.time, null, entry.time?.let { groupNames["$date $it"] }, entry.description,
                    entry.kcal, entry.proteinG, entry.carbsG, entry.fatG, entry.fibreG,
                    entry.food?.ingredientId, entry.food?.name, entry.food?.amount, entry.food?.unit, entry.food?.counted ?: true,
                )
            }
            json.encodeToString(DiaryRemoved(diaryDay(input.date), removed))
        }
        method == "POST" && path == "/api/diary/restore" -> {
            changes += "POST $path $sent"
            val input = json.decodeFromString<DiaryRestoreInput>(sent)
            input.entries.forEach { e ->
                if (diaryEntriesOf(e.date).none { it.id == e.id }) {
                    val food = e.foodName?.let { LoggedFood(e.ingredientId, it, e.amount ?: 0.0, e.unit.orEmpty(), e.counted) }
                    diaryEntries[e.date] = diaryEntriesOf(e.date) + DiaryEntry(e.id, e.date, e.time, e.description, e.kcal, e.proteinG, e.carbsG, e.fatG, e.fibreG, food)
                }
            }
            diaryEntries[input.date] = diaryEntriesOf(input.date).sortedBy { it.id }
            json.encodeToString(DiaryCopied(diaryDay(input.date), input.entries.map { it.id }))
        }
        method == "POST" && path == "/api/combos/from-group" -> {
            changes += "POST $path $sent"
            val input = json.decodeFromString<ComboFromGroupInput>(sent)
            val made = Combo((combos.maxOfOrNull { it.id } ?: 0) + 1, input.name, emptyList())
            combos += made
            json.encodeToString(made)
        }
        method == "DELETE" && parts.getOrNull(1) == "combos" && parts.size == 3 -> {
            changes += "DELETE $path"
            combos.removeAll { it.id == parts[2].toLong() }
            ""
        }
        else -> null
    }
}

/** [entries] copied to [input]'s day and time with new ids; the answer of a copy. */
private fun FakeBackend.copied(input: DiaryCopyInput, entries: List<DiaryEntry>): String {
    val made = entries.map { it.copy(id = nextLogId.incrementAndGet(), date = input.date, time = input.time) }
    diaryEntries[input.date] = diaryEntriesOf(input.date) + made
    return json.encodeToString(DiaryCopied(diaryDay(input.date), made.map { it.id }))
}
