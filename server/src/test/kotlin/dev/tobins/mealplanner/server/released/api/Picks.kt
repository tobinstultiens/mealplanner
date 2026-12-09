// Frozen from v0.1.16 (5384c93e14e02fb6fd2c160348500946dc53643d) by scripts/freeze-api.sh. Do not edit: freeze again after a release.
package dev.tobins.mealplanner.released.api

import kotlinx.serialization.Serializable

/**
 * The week's picks (`GET /api/picks/{weekStart}`, issue 471): the recipes picked for the week starting on Monday
 * [weekStart] (ISO), each with a number of servings and no day, in the order they were picked.
 */
@Serializable
data class WeekPicks(val weekStart: String, val picks: List<RecipePick>)

/**
 * One of my recipes picked for a week: [servings] to eat that week, of which [servingsEaten] were logged as eaten
 * (`POST /api/diary/picks`) and [servingsLeft] are still to eat; a pick with none left stays in the week. A serving's
 * numbers, cost and offers are the week's at the account's stores ([recipe]).
 */
@Serializable
data class RecipePick(
    val id: Long,
    val servings: Int,
    val servingsEaten: Int,
    val servingsLeft: Int,
    val recipe: RecipeServing,
)

/**
 * What a serving of one of my recipes gives and costs in a week: its kcal, protein, carbs, fat and fibre (null when the
 * recipe has no amounts to count; [nutritionComplete] is false when some of its lines could not be counted, such as an
 * ingredient without nutrition, and the numbers are then too low), its cost with the week's offers ([costPerServing]),
 * what those offers take off it ([savingPerServing]; both null when nothing in it could be priced), and the [offers] it uses.
 */
@Serializable
data class RecipeServing(
    val recipeId: Long,
    val title: String,
    /** As [RecipeSummary.imageUrl]. */
    val imageUrl: String? = null,
    val kcal: Double? = null,
    val proteinG: Double? = null,
    val carbsG: Double? = null,
    val fatG: Double? = null,
    val fibreG: Double? = null,
    val nutritionComplete: Boolean = false,
    val costPerServing: Double? = null,
    val savingPerServing: Double? = null,
    val offers: List<RecipeOffer> = emptyList(),
)

/**
 * An offer a recipe uses in the week: the best one for its [ingredient] at the stores counted, its [product] and [deal]
 * as the [store] words them, and what it alone takes off a serving ([savingPerServing], null when it can't be worked out).
 * The largest saving comes first; one that saves less than a cent is left out.
 */
@Serializable
data class RecipeOffer(
    val ingredient: String,
    val store: Store,
    val product: String,
    val deal: String? = null,
    val savingPerServing: Double? = null,
)

/** Body of `PUT /api/picks/{weekStart}/{recipeId}`: the recipe picked for the week with [servings], 1 to [MAX_SERVINGS]. */
@Serializable
data class PickInput(val servings: Int) {
    companion object {
        /** More servings than a household eats of one recipe in a week: a mistake of the client. */
        const val MAX_SERVINGS = 50
    }
}

/**
 * Body of `POST /api/diary/picks`: a serving of the account's pick [pickId] eaten on [date] (ISO) at [time] (`HH:mm`, or
 * the time it is logged when left out). The answer is the day's [DiaryDay].
 */
@Serializable
data class LogPickInput(val date: String, val time: String? = null, val pickId: Long)

/** Body of `POST /api/diary/recipes`: a serving of one of my recipes [recipeId] eaten, without a pick; as [LogPickInput]. */
@Serializable
data class LogRecipeInput(val date: String, val time: String? = null, val recipeId: Long)

/** What `GET /api/recipes/ranked` orders my recipes by: the most first. */
enum class RecipeOrder {
    /** What the week's offers take off a serving. */
    SAVING,

    /** Grams of protein in a serving. */
    PROTEIN,

    /** Grams of fibre in a serving. */
    FIBRE,
}

/**
 * `GET /api/recipes/ranked`: my recipes that are meals with a number of servings, as a serving of each is in the week
 * starting on Monday [weekStart] with the offers of the stores asked for, ordered by [order], the most first.
 */
@Serializable
data class RankedRecipes(val weekStart: String, val order: RecipeOrder, val recipes: List<RecipeServing>)
