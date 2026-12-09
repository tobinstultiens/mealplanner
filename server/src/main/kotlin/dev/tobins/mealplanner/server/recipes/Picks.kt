package dev.tobins.mealplanner.server.recipes

import dev.tobins.mealplanner.api.PickInput
import dev.tobins.mealplanner.api.RecipePick
import dev.tobins.mealplanner.api.WeekPicks
import dev.tobins.mealplanner.server.ConflictException
import dev.tobins.mealplanner.server.NotFoundException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * The week's picks (issue 471): my recipes picked for a week with a number of servings and no day, which the day is
 * decided for when they are eaten. A recipe is picked once a week (picking it again changes its servings), for any week,
 * named by its Monday. A serving eaten is logged in the diary ([toEat] gives it), which counts it against the pick: removed
 * from the diary, it is to eat again. A pick goes with its recipe; what was logged of it stays in the diary.
 */
class Picks(
    private val store: PickStore,
    private val mine: MyRecipes,
    private val servings: RecipeServings,
) {
    /** The picks of the week starting [weekStart], with a serving's numbers, cost and offers at the account's stores. */
    fun week(weekStart: String): WeekPicks = weekOf(parseWeek(weekStart))

    /**
     * Picks one of my recipes [recipeId] (another account's: 404, one only in the bank: 409) for the week starting
     * [weekStart] with [input]'s servings, or changes the servings of its pick; what was eaten of it stays eaten. A recipe
     * without a number of servings has no serving to pick (409).
     */
    fun pick(weekStart: String, recipeId: Long, input: PickInput): WeekPicks {
        val start = parseWeek(weekStart)
        require(input.servings in 1..PickInput.MAX_SERVINGS) { "servings must be 1 to ${PickInput.MAX_SERVINGS}" }
        store.writing {
            val recipe = mine.requireMine(recipeId)
            if (recipe.servings == null) throw ConflictException("\"${recipe.title}\" has no number of servings: give it one first")
            val picked = store.pickOf(start, recipeId)
            if (picked == null) store.insert(start, recipeId, input.servings) else store.setServings(picked, input.servings)
        }
        return weekOf(start)
    }

    /** Takes recipe [recipeId]'s pick out of the week starting [weekStart] (not picked: 404); what was logged of it stays in the diary. */
    fun unpick(weekStart: String, recipeId: Long): WeekPicks {
        val start = parseWeek(weekStart)
        store.writing {
            val picked = store.pickOf(start, recipeId) ?: throw NotFoundException("Recipe $recipeId is not picked for the week of $start")
            store.delete(picked)
        }
        return weekOf(start)
    }

    /**
     * The recipes picked for the week starting [start], each with all its servings, those eaten too, in the order picked:
     * what the week's shopping list buys for. A serving eaten was bought with the rest, so eating does not change the list.
     */
    fun toShopFor(start: LocalDate): List<PickedRecipe> =
        store.week(start).map { PickedRecipe(it.recipeId, it.title, it.servings.toInt()) }

    /**
     * A serving of the account's pick [id] (another's is not there, 404), for the diary to log as eaten of it; every serving
     * eaten already is a 409. Inside the diary's transaction, so that two servings logged at once do not both take the last.
     */
    fun toEat(id: Long): ServingEaten {
        val pick = store.pick(id) ?: throw NotFoundException("No pick with id $id")
        val recipe = mine.ownRecipe(pick.recipeId)
        if (pick.eaten >= pick.servings) {
            throw ConflictException("Every serving of \"${recipe.title}\" picked for the week is eaten: pick more, or log it without the pick")
        }
        return servings.servingEaten(recipe)
    }

    private fun weekOf(start: LocalDate): WeekPicks {
        val rows = store.week(start)
        val recipes = servings.inWeek(rows.map { it.recipeId }, start)
        return WeekPicks(
            weekStart = start.toString(),
            picks = rows.mapNotNull { row ->
                recipes[row.recipeId]?.let { RecipePick(row.id, row.servings.toInt(), row.eaten.toInt(), maxOf(0L, row.servings - row.eaten).toInt(), it) }
            },
        )
    }
}

/** One of my recipes [recipeId] picked for a week with [servings], as the shopping list reads it. */
class PickedRecipe(val recipeId: Long, val title: String, val servings: Int)

/** A week of the picks and the ranking, as a request names it: the ISO date of its Monday; anything else is a 400. */
internal fun parseWeek(weekStart: String): LocalDate {
    val start = try {
        LocalDate.parse(weekStart)
    } catch (e: DateTimeParseException) {
        throw IllegalArgumentException("week must be an ISO date such as 2026-11-16")
    }
    require(start.dayOfWeek == DayOfWeek.MONDAY) { "a week is named by its Monday, and $start is a ${start.dayOfWeek.name.lowercase()}" }
    return start
}
