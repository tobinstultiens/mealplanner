package dev.tobins.mealplanner.server.plan

import dev.tobins.mealplanner.api.DinnerSuggestion
import dev.tobins.mealplanner.api.DinnerSuggestions
import dev.tobins.mealplanner.api.PackRestUse
import dev.tobins.mealplanner.api.SuggestionGround
import dev.tobins.mealplanner.api.SuggestionOffer
import dev.tobins.mealplanner.planner.DinnerPool
import dev.tobins.mealplanner.server.ingredients.StockKeeping
import dev.tobins.mealplanner.server.recipes.RecipeCandidates
import dev.tobins.mealplanner.server.recipes.RecipeLines
import dev.tobins.mealplanner.server.recipes.WeekOffers
import java.time.LocalDate

/**
 * The dinners the planning screen suggests for a week (issue 255), and what each card says of its grounds: offers, what
 * is on hand, the rests of packs, the rating and how long ago it was eaten. The week they are suggested for, with its
 * chosen and hidden recipes, is [Planning]'s.
 */
class SuggestedDinners(
    private val planning: Planning,
    private val costs: WeekCosts,
    private val stock: StockKeeping,
    private val recipes: RecipeCandidates,
) {
    /**
     * The next [count] suggestions for the week's dinners ([DinnerPool.Week.suggest]), leaving out the recipes [seen] on
     * the screen already, those chosen and those hidden. With a [query], the account's recipes that are meals and whose
     * title has each of its words, whatever their grounds, chosen and hidden ones too ("Something else",
     * [DinnerPool.Week.search]). The week and what the cards say of it are read in one snapshot ([Planning.week]): a week
     * planned with its chosen dinners in between is seen before or after, not its meals before and its choices after.
     */
    fun suggestions(weekStart: String, seen: Set<Long>, count: Int, query: String? = null): DinnerSuggestions {
        require(count in 1..MAX_SUGGESTIONS) { "count must be 1 to $MAX_SUGGESTIONS" }
        val start = parseWeekStart(weekStart)
        return planning.week(start) { week ->
            val page = if (query == null) {
                week.pool.suggest(week.hidden.mapTo(HashSet()) { it.recipeId }, seen, count)
            } else {
                val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
                week.pool.search(week.every.filter { recipe -> words.all { it in recipe.title.lowercase() } }, seen, count)
            }
            DinnerSuggestions(Details(start).of(page.suggestions), page.more)
        }
    }

    /**
     * What a suggestion card says of each ground, for the week starting [start]: the offers at the account's stores and
     * what each takes off a serving, what is on hand, the rests of packs, the rating and how long ago it was eaten.
     */
    private inner class Details(start: LocalDate) {
        private val costOf = costs.costsIn(start)
        private val offers = WeekOffers(costs.prices(start), costs.bestOffers(start))
        private val onHand = stock.onHandFor(start)
        private val names = recipes.ingredients.list().associate { it.id to it.name }

        fun of(rated: List<DinnerPool.Rated>): List<DinnerSuggestion> {
            val lines = recipes.linesWithIngredients(rated.map { it.candidate.recipeId })
            return rated.map { suggestion ->
                val candidate = suggestion.candidate
                val recipe = lines[candidate.recipeId]
                val ingredients = recipe?.lines.orEmpty().mapNotNull { it.second?.id }.distinct()
                val cost = costOf(candidate.recipeId)
                DinnerSuggestion(
                    recipeId = candidate.recipeId,
                    title = candidate.title,
                    grounds = suggestion.grounds,
                    portions = suggestion.meal.portions,
                    kcal = suggestion.meal.kcal,
                    proteinG = suggestion.meal.proteinG,
                    fibreG = candidate.fibreG * suggestion.meal.portions,
                    costPerServing = cost?.perServingWithOffers,
                    savingPerServing = cost?.let { it.perServing - it.perServingWithOffers },
                    offers = if (SuggestionGround.ON_OFFER !in suggestion.grounds || recipe == null) emptyList() else offersOf(recipe),
                    onHand = ingredients.filter { it in onHand }.mapNotNull { names[it] },
                    packRests = suggestion.packRests.mapNotNull { (id, pick) -> names[id]?.let { PackRestUse(it, pick.title) } },
                    rating = candidate.rating,
                    weeksSinceEaten = suggestion.weeksSinceEaten,
                )
            }
        }

        /** The offers [recipe] uses at the account's stores ([WeekOffers.usedBy]), as a card names them. */
        private fun offersOf(recipe: RecipeLines): List<SuggestionOffer> = offers.usedBy(recipe).map {
            SuggestionOffer(names[it.ingredientId].orEmpty(), it.offer.store, it.offer.title, it.offer.deal, it.savingPerServing)
        }
    }

    companion object {
        /** The most suggestions one page holds. */
        const val MAX_SUGGESTIONS = 50
    }
}
