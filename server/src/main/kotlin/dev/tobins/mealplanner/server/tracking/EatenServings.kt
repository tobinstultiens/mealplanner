package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.LogPickInput
import dev.tobins.mealplanner.api.LogRecipeInput
import dev.tobins.mealplanner.server.recipes.Picks
import dev.tobins.mealplanner.server.recipes.RecipeServings
import dev.tobins.mealplanner.server.recipes.ServingEaten
import dev.tobins.mealplanner.server.serverTime
import java.time.LocalTime

/**
 * A serving of a recipe eaten (issue 471), of a pick of the week ([Picks]) or of one of my recipes without a pick: one entry
 * at a time of day, in a group of its own that carries the recipe's title, as a combo's group carries the combo's name. The
 * entry is typed, with the five numbers a serving of the recipe has now ([RecipeServings]), which it keeps whatever the
 * recipe does later. One of a pick counts against the pick, so the pick has a serving fewer still to eat until the entry is
 * removed from the diary.
 */
class EatenServings(
    private val store: TrackingStore,
    private val diary: Diary,
    private val servings: RecipeServings,
    private val picks: Picks,
    private val now: () -> LocalTime = { serverTime() },
) {
    /** A serving of the account's pick [LogPickInput.pickId] eaten (another's: 404, none left to eat: 409). */
    fun logPick(input: LogPickInput): DiaryDay = log(input.date, input.time, input.pickId) { picks.toEat(input.pickId) }

    /** A serving of one of my recipes [LogRecipeInput.recipeId] eaten without a pick (another account's: 404). */
    fun logRecipe(input: LogRecipeInput): DiaryDay = log(input.date, input.time, pickId = null) { servings.eaten(input.recipeId) }

    /**
     * Writes the [serving] on [date] at [time] or now, of [pickId] when it is a pick's, and answers its day with the id of the entry it added. The serving is
     * read in the transaction that writes it: the last serving of a pick is taken once.
     */
    private fun log(date: String, time: String?, pickId: Long?, serving: () -> ServingEaten): DiaryDay {
        val day = parseDate(date).toString()
        val at = time?.let(::parseTime) ?: now().format(TIME)
        val group = store.writing {
            val eaten = serving()
            val numbers = eaten.perServing.let { Numbers(it?.kcal, it?.proteinG, it?.carbsG, it?.fatG, it?.fibreG) }
            store.newGroup(eaten.title).also { store.insertServing(day, at, it, "1 serving ${eaten.title}", numbers, pickId) }
        }
        // The group is new with this call, so its entry is the one inserted and no other.
        return diary.day(day).copy(addedEntryIds = store.groupEntries(group).map { it.id })
    }
}
