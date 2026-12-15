package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.api.DayView
import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.EntryTimeInput
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.LogComboInput
import dev.tobins.mealplanner.api.LogEntry
import dev.tobins.mealplanner.api.LogFoodInput
import dev.tobins.mealplanner.api.LogFoodsInput
import dev.tobins.mealplanner.api.LogTextInput
import dev.tobins.mealplanner.api.LogTypedInput
import dev.tobins.mealplanner.api.LogUsualInput
import dev.tobins.mealplanner.api.LoggedFood
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.MealStatus
import dev.tobins.mealplanner.api.TypedEntry
import dev.tobins.mealplanner.api.UsualLogged
import dev.tobins.mealplanner.nutrition.PIECE_UNIT
import dev.tobins.mealplanner.nutrition.portionKey
import dev.tobins.mealplanner.recipes.IngredientLine
import dev.tobins.mealplanner.server.ConflictException
import dev.tobins.mealplanner.server.FoodCount
import dev.tobins.mealplanner.server.NotFoundException
import dev.tobins.mealplanner.server.accounts.Profiles
import dev.tobins.mealplanner.server.countOf
import dev.tobins.mealplanner.server.db.FoodLog
import dev.tobins.mealplanner.server.foodLine
import dev.tobins.mealplanner.server.ingredients.Catalogue
import dev.tobins.mealplanner.server.plan.WeekMeals
import dev.tobins.mealplanner.server.serverTime
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/**
 * What was actually eaten, next to what was planned: a day with its meals, the log and the totals against the targets.
 * Food eaten outside the plan is the log (README, "Food eaten outside the plan"): typed, or a food of the catalogue in an
 * amount, counted once and kept so. It is not on the shopping list and takes nothing from the stock: it was not planned.
 *
 * Every entry is logged at a time of day, the one asked or else the one it is logged at ([now]), in a group with what was
 * logged in the same request (issue 465); a combo logged is one group carrying its name ([combos], issue 467). The routes
 * of the installed app answer its [DayView]; those of the diary its [DiaryDay] ([diary]).
 */
class FoodLogging(
    private val store: TrackingStore,
    private val weekMeals: WeekMeals,
    private val profiles: Profiles,
    private val ingredients: Catalogue,
    private val diary: Diary,
    private val combos: Combos,
    private val now: () -> LocalTime = { serverTime() },
) {
    fun day(date: String): DayView {
        val day = parseDate(date)
        val (weekStart, index, meals) = weekMeals.mealsOn(day)
        val extras = store.entriesOn(day.toString()).map { it.toEntry() }
        val eaten = meals.filter { it.status == MealStatus.EATEN }
        val expected = meals.filter { it.status != MealStatus.SKIPPED }
        return DayView(
            date = day.toString(),
            weekStart = weekStart.toString(),
            dayIndex = index,
            targets = profiles.state().targets,
            meals = meals,
            extras = extras,
            // A meal counts with its side (issue 234), which is eaten or skipped with it.
            eatenKcal = eaten.sumOf { it.totalKcal } + extras.sumOf { it.kcal },
            eatenProteinG = eaten.sumOf { it.totalProteinG } + extras.sumOf { it.proteinG },
            expectedKcal = expected.sumOf { it.totalKcal } + extras.sumOf { it.kcal },
            expectedProteinG = expected.sumOf { it.totalProteinG } + extras.sumOf { it.proteinG },
            // An entry counts its fibre as a planned meal does: a logged food's, or what was typed in the diary (issue 465).
            // One typed in the installed app has none, as it types kcal and protein only.
            eatenFibreG = eaten.sumOf { (it.fibreG ?: 0.0) + (it.side?.fibreG ?: 0.0) } + extras.sumOf { it.fibreG ?: 0.0 },
            expectedFibreG = expected.sumOf { (it.fibreG ?: 0.0) + (it.side?.fibreG ?: 0.0) } + extras.sumOf { it.fibreG ?: 0.0 },
        )
    }

    /** A typed entry, as the installed app sends it: a description and rough numbers. The food's fields are the server's. */
    fun log(entry: LogEntry): DayView {
        require(entry.food == null && entry.fibreG == null) { "a food is logged with POST /api/log/foods, not typed" }
        return day(insertTyped(entry.date, null, TypedEntry(entry.description, entry.kcal, entry.proteinG)))
    }

    /** [input]'s entry typed on its date, at its time or now: a group of its own. */
    fun logTyped(input: LogTypedInput): DiaryDay = diary.day(insertTyped(input.date, input.time, input.entry))

    /**
     * Logs the account's food [LogFoodInput.ingredientId] (another's is not there, 404) in an amount of one of its units
     * ([foodLine]), with what it counts from its values now (issue 362), as the installed app sends it.
     */
    fun logFood(input: LogFoodInput): DayView =
        day(insertFoods(input.date, null, listOf(MealFoodInput(input.ingredientId, input.amount, input.unit))).date)

    /** [input]'s foods eaten together: one group of the day, each counted as [logFood] counts one. Nothing is logged if one fails. */
    fun logFoods(input: LogFoodsInput): DiaryDay = diary.day(insertFoods(input.date, input.time, input.foods).date)

    /**
     * Logs the account's combo [LogComboInput.comboId] (another's is not there, 404): its foods as one group of the day that
     * carries the combo's name, each counted as [logFoods] counts one, from its values now. The group copies the foods, so
     * it stays as logged when the combo changes or is deleted. A food gone from the catalogue is left out; with none left
     * there is nothing to log (409).
     */
    fun logCombo(input: LogComboInput): DiaryDay {
        val date = store.writing {
            val combo = combos.find(input.comboId)
            val foods = combo.foods.mapNotNull { food -> food.ingredientId?.let { MealFoodInput(it, food.amount, food.unit) } }
            if (foods.isEmpty()) throw ConflictException("None of the foods of ${combo.name} is among your foods any more")
            insertFoods(input.date, input.time, foods, combo.name).date
        }
        return diary.day(date)
    }

    /**
     * What was usual, logged again (issue 522): [input]'s foods as one group of the day, each counted as [logFoods] counts
     * one, the group carrying [LogUsualInput.name] when it is a combo's. A name that is blank is none. It answers the day
     * and the ids of the entries it created, so that "Undo" removes those and no other.
     */
    fun logUsual(input: LogUsualInput): UsualLogged {
        val logged = insertFoods(input.date, input.time, input.foods, input.name?.trim()?.ifEmpty { null })
        return UsualLogged(diary.day(logged.date), store.groupEntries(logged.groupId).map { it.id })
    }

    /**
     * Entry [id] as [input]'s food in its amount, recounted from that food's values now. The same food, amount and unit
     * change nothing, so that a day keeps its numbers when a food's values changed since it was logged: saved again as it
     * was, by any client, the entry is not recounted. An entry not of the account is not there (404); a typed one, or one
     * whose food is gone, has nothing to recount from (409): it is typed over instead.
     */
    fun changeFood(id: Long, input: MealFoodInput): DayView = day(recount(id, input))

    /** [changeFood], answering the diary's day. */
    fun changeEntryFood(id: Long, input: MealFoodInput): DiaryDay = diary.day(recount(id, input))

    /** Entry [id] typed over with [input]: a typed entry from then on, on its own date, without carbs, fat or fibre. Not the account's: 404. */
    fun retype(id: Long, input: LogTextInput): DayView = day(typeOver(id, TypedEntry(input.description, input.kcal, input.proteinG)))

    /** Entry [id] typed over with [input]'s numbers, those left out unknown: a typed entry from then on. */
    fun retypeEntry(id: Long, input: TypedEntry): DiaryDay = diary.day(typeOver(id, input))

    /**
     * Entry [id] at [input]'s time of its date. It leaves the group it was logged with for one of its own, so that a group
     * stays at one time; alone in its group, it moves with it. Not the account's: 404.
     */
    fun changeTime(id: Long, input: EntryTimeInput): DiaryDay {
        val time = parseTime(input.time)
        val date = store.writing {
            val entry = store.entry(id) ?: throw NotFoundException("No log entry with id $id")
            if (entry.time != time) {
                val group = entry.groupId?.takeIf { store.entriesInGroup(it) == 1L } ?: store.newGroup()
                store.updateTime(id, time, group)
            }
            entry.date
        }
        return diary.day(date)
    }

    /** Removes entry [id], as the installed app does: nothing happens for an entry the account does not have. */
    fun deleteLog(id: Long) = store.writing { store.entry(id)?.let(::remove) }

    /** Removes entry [id] and answers its day; not the account's: 404. */
    fun deleteEntry(id: Long): DiaryDay {
        val date = store.writing {
            val entry = store.entry(id) ?: throw NotFoundException("No log entry with id $id")
            remove(entry)
            entry.date
        }
        return diary.day(date)
    }

    /** [entry] removed, and its group with it once the group has no entry left: a group is what was logged together. */
    private fun remove(entry: FoodLog) {
        store.deleteEntry(entry.id)
        entry.groupId?.let { if (store.entriesInGroup(it) == 0L) store.deleteGroup(it) }
    }

    /** Writes [typed] on [date] at [time] or now, in a group of its own; its date. */
    private fun insertTyped(date: String, time: String?, typed: TypedEntry): String {
        val day = parseDate(date).toString()
        val at = time?.let(::parseTime) ?: nowText()
        val entry = checked(typed)
        store.writing { store.insertTyped(day, at, store.newGroup(), entry.description, entry.numbers()) }
        return day
    }

    /**
     * Writes [foods] on [date] at [time] or now, all in one new group, named [groupName] when they are a combo's, once every
     * one of them is counted; their date and group.
     */
    private fun insertFoods(date: String, time: String?, foods: List<MealFoodInput>, groupName: String? = null): Inserted {
        val day = parseDate(date).toString()
        val at = time?.let(::parseTime) ?: nowText()
        require(foods.size in 1..MAX_FOODS) { "between 1 and $MAX_FOODS foods are logged at once" }
        val group = store.writing {
            val counted = foods.map(::counted)
            val group = store.newGroup(groupName)
            val pickedAt = Instant.now().toString()
            counted.forEach { store.insertFood(day, at, group, it.entry(), pickedAt) }
            group
        }
        return Inserted(day, group)
    }

    /** Foods written on [date] as the group [groupId]. */
    private class Inserted(val date: String, val groupId: Long)

    /** [changeFood]'s recount; the entry's date. */
    private fun recount(id: Long, input: MealFoodInput): String = store.writing {
        val entry = store.entry(id) ?: throw NotFoundException("No log entry with id $id")
        if (entry.ingredientId == null) {
            val gone = entry.foodName?.let { "$it is no longer among your foods: type its numbers over or remove it" }
            throw ConflictException(gone ?: "A typed entry has no food to recount: type its numbers over")
        }
        if (!entry.isAsPicked(input)) store.updateFood(id, counted(input).entry(), Instant.now().toString())
        entry.date
    }

    /** Entry [id] typed over with [typed]; its date. */
    private fun typeOver(id: Long, typed: TypedEntry): String {
        val entry = checked(typed)
        return store.writing {
            val stored = store.entry(id) ?: throw NotFoundException("No log entry with id $id")
            store.updateText(id, entry.description, entry.numbers())
            stored.date
        }
    }

    private fun nowText(): String = now().format(TIME)

    /** [typed] with its description trimmed, once it is a description and plausible numbers; else a 400. */
    private fun checked(typed: TypedEntry): TypedEntry {
        require(typed.description.isNotBlank()) { "description must not be blank" }
        require(typed.kcal in 0.0..MAX_KCAL) { "kcal must be a plausible, non-negative number" }
        val grams = listOf("proteinG" to typed.proteinG, "carbsG" to typed.carbsG, "fatG" to typed.fatG, "fibreG" to typed.fibreG)
        for ((name, value) in grams) require(value == null || value in 0.0..MAX_GRAMS) { "$name must be a plausible, non-negative number" }
        return typed.copy(description = typed.description.trim())
    }

    private fun TypedEntry.numbers() = Numbers(kcal, proteinG, carbsG, fatG, fibreG)

    /** A food as the log keeps it: the ingredient, its line as picked, what it counts now, and its line in English. */
    private class CountedFood(val ingredient: Ingredient, val line: IngredientLine, val count: FoodCount) {
        fun entry() = PickedEntry(
            description = describe(ingredient.name, line.amount ?: 0.0, line.unit.orEmpty()),
            numbers = Numbers(count.kcal, count.proteinG, count.carbsG, count.fatG, count.fibreG),
            ingredientId = ingredient.id,
            foodName = ingredient.name,
            amount = line.amount,
            unit = line.unit,
            counted = count.counted,
        )
    }

    /** [input] counted from the values of the account's ingredient it names (404 for another's); a 400 for an amount it cannot be in. */
    private fun counted(input: MealFoodInput): CountedFood {
        val ingredient = ingredients.find(input.ingredientId) ?: throw NotFoundException("No ingredient with id ${input.ingredientId}")
        val line = foodLine(ingredient, input)
        return CountedFood(ingredient, line, countOf(line, ingredient))
    }

    /** True when [input] is this entry's food in the amount and unit it has (a portion's name in any case). */
    private fun FoodLog.isAsPicked(input: MealFoodInput): Boolean {
        val unit = unit ?: return false
        return ingredientId == input.ingredientId && amount == input.amount && portionKey(unit) == portionKey(input.unit)
    }

    /**
     * The entry as the installed app reads it, which knows no time, carbs or fat, and no unknown kcal or protein: those
     * count as nothing, as they add nothing to the day.
     */
    private fun FoodLog.toEntry() = LogEntry(
        id = id,
        date = date,
        description = description,
        kcal = kcal ?: 0.0,
        proteinG = proteinG ?: 0.0,
        fibreG = fibreG,
        food = loggedFood(),
    )

    companion object {
        /** More foods than one sits down to: a mistake of the client rather than a meal. */
        const val MAX_FOODS = 50

        /** The most a typed entry may say it has, as for the installed app's typed entries. */
        private const val MAX_KCAL = 10000.0
        private const val MAX_GRAMS = 1000.0

        /**
         * A logged food's line in English, its [LogEntry.description] for an app that does not know foods and shows that
         * alone: the amount in its unit, then the food ("2 bar Protein bar", "1 piece Banana", "150 g Rice"). The app that
         * knows foods words it itself, in its language.
         */
        fun describe(name: String, amount: Double, unit: String): String {
            val shown = BigDecimal.valueOf(amount).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
            val unitWord = if (unit == PIECE_UNIT && amount != 1.0) "pieces" else unit
            return "$shown $unitWord $name"
        }
    }
}

/** The food of an entry, as picked; null for a typed one. */
internal fun FoodLog.loggedFood(): LoggedFood? =
    foodName?.let { name -> LoggedFood(ingredientId, name, amount ?: 0.0, unit.orEmpty(), counted != 0L) }

/** A day of the log or of the weights, as a route names it; anything but an ISO date is a 400. */
internal fun parseDate(date: String): LocalDate = try {
    LocalDate.parse(date)
} catch (e: DateTimeParseException) {
    throw IllegalArgumentException("date must be an ISO date such as 2026-11-16")
}

/** How a time of day is stored and given: hours and minutes, `15:30`. */
internal val TIME = DateTimeFormatter.ofPattern("HH:mm")

/** A time of day as a request gives it (`15:30`, seconds are dropped), as stored; anything else is a 400. */
internal fun parseTime(time: String): String = try {
    LocalTime.parse(time).format(TIME)
} catch (e: DateTimeParseException) {
    throw IllegalArgumentException("time must be a time of day such as 15:30")
}
