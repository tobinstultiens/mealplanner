package dev.tobins.mealplanner.server.recipes

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.RankedRecipes
import dev.tobins.mealplanner.api.RecipeKind
import dev.tobins.mealplanner.api.RecipeOffer
import dev.tobins.mealplanner.api.RecipeOrder
import dev.tobins.mealplanner.api.RecipeServing
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.recipes.IngredientLine
import dev.tobins.mealplanner.server.ConflictException
import dev.tobins.mealplanner.server.db.Recipe
import dev.tobins.mealplanner.server.ingredients.Catalogue
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * What a serving of the account's recipes gives and costs in a week (issue 471): the five numbers of the recipe's nutrition
 * ([nutritionOf]), the cost with the week's offers at some of the account's stores ([costOf]) and what those offers take
 * off it, and the offers it uses ([WeekOffers.usedBy]); the same rules as the recipe's own page and the planning screen.
 * The week's picks ([Picks]) read it, my recipes are ranked with it, and the diary logs a serving eaten ([eaten]).
 */
class RecipeServings(
    private val store: RecipeStore,
    private val mine: MyRecipes,
    private val ingredients: Catalogue,
    /** Today as the household sees it: the week ranked when none is asked for. */
    private val today: () -> LocalDate,
    /** The stores the account shops at: only their offers count. */
    private val shops: () -> Set<Store>,
    /** The prices and best offers of the week starting on a date, at some stores ([WeekOffers.of]). */
    private val weekOffers: (LocalDate, Set<Store>) -> WeekOffers,
) {
    /** A serving of each of the account's recipes [ids] in the week starting [weekStart] at the account's stores, by id; one gone is left out. */
    fun inWeek(ids: Collection<Long>, weekStart: LocalDate): Map<Long, RecipeServing> {
        val week = weekOffers(weekStart, shops())
        val resolve = ingredients.resolver()
        return ids.distinct().mapNotNull { id -> store.byId(id)?.let { id to serving(it, resolve, week) } }.toMap()
    }

    /**
     * My recipes that are meals with a number of servings, a serving of each in the week starting [weekStart] (a Monday,
     * this week when null), ordered by [order], the most first, and then by title; a recipe that does not know the number
     * ordered by comes last. Only the offers of [stores] count, those of the account's stores (a store it does not shop at
     * is left out, and none left is a 400); all of the account's stores when null.
     */
    fun ranked(weekStart: String?, order: RecipeOrder, stores: Set<Store>?): RankedRecipes {
        val start = weekStart?.let(::parseWeek) ?: today().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val counted = stores?.let { asked -> shops().intersect(asked) } ?: shops()
        require(counted.isNotEmpty()) { "none of the stores asked for is one you shop at" }
        val week = weekOffers(start, counted)
        val resolve = ingredients.resolver()
        val meals = store.mine().filter { it.kind == RecipeKind.MEAL.name && it.servings != null }.map { serving(it, resolve, week) }
        val measure = order.measure()
        val ranked = meals.sortedWith(
            compareBy<RecipeServing, Double?>(nullsLast(reverseOrder())) { measure(it) }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
                .thenBy { it.recipeId },
        )
        return RankedRecipes(start.toString(), order, ranked)
    }

    /** A serving of one of my recipes [recipeId] eaten without a pick (another account's: 404, one only in the bank: 409). */
    fun eaten(recipeId: Long): ServingEaten = servingEaten(mine.requireMine(recipeId))

    /** A serving of [row] as the diary logs it; a recipe without a number of servings has none to log (409). */
    internal fun servingEaten(row: Recipe): ServingEaten {
        if (row.servings == null) throw ConflictException("\"${row.title}\" has no number of servings: give it one first")
        return ServingEaten(row.title, nutritionOf(row, store.linesOf(row.id), ingredients.resolver())?.perServing)
    }

    private fun serving(row: Recipe, resolve: (IngredientLine) -> Ingredient?, week: WeekOffers): RecipeServing {
        val lines = store.linesOf(row.id)
        val nutrition = nutritionOf(row, lines, resolve)
        val cost = costOf(row, lines, resolve, week.prices)
        val resolved = lines.map { it to resolve(it) }
        val names = resolved.mapNotNull { it.second }.associate { it.id to it.name }
        val offers = row.servings?.let { week.usedBy(RecipeLines(it.toInt(), resolved)) }.orEmpty()
        val perServing = nutrition?.perServing
        return RecipeServing(
            recipeId = row.id,
            title = row.title,
            imageUrl = imageUrlOf(row),
            kcal = perServing?.kcal,
            proteinG = perServing?.proteinG,
            carbsG = perServing?.carbsG,
            fatG = perServing?.fatG,
            fibreG = perServing?.fibreG,
            nutritionComplete = nutrition?.complete == true,
            costPerServing = cost?.perServingWithOffers,
            savingPerServing = cost?.let { it.perServing - it.perServingWithOffers },
            offers = offers.map { RecipeOffer(names[it.ingredientId].orEmpty(), it.offer.store, it.offer.title, it.offer.deal, it.savingPerServing) },
        )
    }

    private fun RecipeOrder.measure(): (RecipeServing) -> Double? = when (this) {
        RecipeOrder.SAVING -> { serving -> serving.savingPerServing }
        RecipeOrder.PROTEIN -> { serving -> serving.proteinG }
        RecipeOrder.FIBRE -> { serving -> serving.fibreG }
    }
}

/** A serving of a recipe as the diary logs it: its title and what it gives; null when the recipe has no amounts to count. */
class ServingEaten(val title: String, val perServing: Nutrition?)
