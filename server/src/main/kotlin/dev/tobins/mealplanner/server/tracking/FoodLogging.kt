package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.api.DayView
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.LogEntry
import dev.tobins.mealplanner.api.LogFoodInput
import dev.tobins.mealplanner.api.LogTextInput
import dev.tobins.mealplanner.api.LoggedFood
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.MealStatus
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
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * What was actually eaten, next to what was planned: a day with its meals, the log and the totals against the targets.
 * Food eaten outside the plan is the log (README, "Food eaten outside the plan"): typed, or a food of the catalogue in an
 * amount, counted once and kept so. It is not on the shopping list and takes nothing from the stock: it was not planned.
 */
class FoodLogging(
    private val store: TrackingStore,
    private val weekMeals: WeekMeals,
    private val profiles: Profiles,
    private val ingredients: Catalogue,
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
            // A logged food counts its fibre as a planned meal does; a typed extra has none (issue 223 leaves it at none).
            eatenFibreG = eaten.sumOf { (it.fibreG ?: 0.0) + (it.side?.fibreG ?: 0.0) } + extras.sumOf { it.fibreG ?: 0.0 },
            expectedFibreG = expected.sumOf { (it.fibreG ?: 0.0) + (it.side?.fibreG ?: 0.0) } + extras.sumOf { it.fibreG ?: 0.0 },
        )
    }

    /** A typed entry, as the installed app sends it: a description and rough numbers. The food's fields are the server's. */
    fun log(entry: LogEntry): DayView {
        val day = parseDate(entry.date)
        require(entry.food == null && entry.fibreG == null) { "a food is logged with POST /api/log/foods, not typed" }
        val text = typed(LogTextInput(entry.description, entry.kcal, entry.proteinG))
        store.writing { store.insertTyped(day.toString(), text.description, text.kcal, text.proteinG) }
        return day(day.toString())
    }

    /**
     * Logs the account's food [LogFoodInput.ingredientId] (another's is not there, 404) in an amount of one of its units
     * ([foodLine]), with what it counts from its values now (issue 362).
     */
    fun logFood(input: LogFoodInput): DayView {
        val day = parseDate(input.date)
        store.writing {
            val food = counted(MealFoodInput(input.ingredientId, input.amount, input.unit))
            store.insertFood(
                day.toString(), food.description, food.count.kcal, food.count.proteinG, food.count.fibreG,
                food.ingredient.id, food.ingredient.name, food.line.amount, food.line.unit, food.count.counted, Instant.now().toString(),
            )
        }
        return day(day.toString())
    }

    /**
     * Entry [id] as [input]'s food in its amount, recounted from that food's values now. The same food, amount and unit
     * change nothing, so that a day keeps its numbers when a food's values changed since it was logged: saved again as it
     * was, by any client, the entry is not recounted. An entry not of the account is not there (404); a typed one, or one
     * whose food is gone, has nothing to recount from (409): it is typed over instead.
     */
    fun changeFood(id: Long, input: MealFoodInput): DayView {
        val date = store.writing {
            val entry = store.entry(id) ?: throw NotFoundException("No log entry with id $id")
            if (entry.ingredientId == null) {
                val gone = entry.foodName?.let { "$it is no longer among your foods: type its numbers over or remove it" }
                throw ConflictException(gone ?: "A typed entry has no food to recount: type its numbers over")
            }
            if (entry.isAsPicked(input)) return@writing entry.date
            val food = counted(input)
            store.updateFood(
                id, food.description, food.count.kcal, food.count.proteinG, food.count.fibreG, food.ingredient.id, food.ingredient.name,
                food.line.amount, food.line.unit, food.count.counted, Instant.now().toString(),
            )
            entry.date
        }
        return day(date)
    }

    /** Entry [id] typed over with [input]: a typed entry from then on, on its own date. Not the account's: 404. */
    fun retype(id: Long, input: LogTextInput): DayView {
        val text = typed(input)
        val date = store.writing {
            val entry = store.entry(id) ?: throw NotFoundException("No log entry with id $id")
            store.updateText(id, text.description, text.kcal, text.proteinG)
            entry.date
        }
        return day(date)
    }

    fun deleteLog(id: Long) = store.writing { store.deleteEntry(id) }

    /** [input] with its description trimmed, once it is a description and plausible numbers; else a 400. */
    private fun typed(input: LogTextInput): LogTextInput {
        require(input.description.isNotBlank()) { "description must not be blank" }
        require(input.kcal in 0.0..10000.0 && input.proteinG in 0.0..1000.0) { "kcal and proteinG must be plausible, non-negative numbers" }
        return input.copy(description = input.description.trim())
    }

    /** A food as the log keeps it: the ingredient, its line as picked, what it counts now, and its line in English. */
    private class CountedFood(val ingredient: Ingredient, val line: IngredientLine, val count: FoodCount) {
        val description = describe(ingredient.name, line.amount ?: 0.0, line.unit.orEmpty())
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

    private fun FoodLog.toEntry() = LogEntry(
        id = id,
        date = date,
        description = description,
        kcal = kcal,
        proteinG = proteinG,
        fibreG = fibreG,
        food = foodName?.let { name -> LoggedFood(ingredientId, name, amount ?: 0.0, unit.orEmpty(), counted != 0L) },
    )

    companion object {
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

/** A day of the log or of the weights, as a route names it; anything but an ISO date is a 400. */
internal fun parseDate(date: String): LocalDate = try {
    LocalDate.parse(date)
} catch (e: DateTimeParseException) {
    throw IllegalArgumentException("date must be an ISO date such as 2026-11-16")
}
