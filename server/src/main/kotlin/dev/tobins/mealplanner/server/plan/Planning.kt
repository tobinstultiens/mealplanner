package dev.tobins.mealplanner.server.plan

import dev.tobins.mealplanner.api.DinnerPick
import dev.tobins.mealplanner.api.HiddenRecipe
import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.MealStatus
import dev.tobins.mealplanner.api.PlannedMeal
import dev.tobins.mealplanner.api.PlanningTotals
import dev.tobins.mealplanner.api.RecipeKind
import dev.tobins.mealplanner.api.WeekPlan
import dev.tobins.mealplanner.api.WeekPlanning
import dev.tobins.mealplanner.planner.DinnerPool
import dev.tobins.mealplanner.planner.PlanCandidate
import dev.tobins.mealplanner.planner.PlanRequest
import dev.tobins.mealplanner.server.ConflictException
import dev.tobins.mealplanner.server.db.SelectPicks
import dev.tobins.mealplanner.server.recipes.MyRecipes
import dev.tobins.mealplanner.server.recipes.RecipeCandidates
import dev.tobins.mealplanner.server.serverToday
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.random.Random

/**
 * Plans a week on the planning screen (issue 255): the dinners chosen for a week from the suggestions ([SuggestedDinners])
 * before they are put on days, the recipes hidden for a week ("Not this week"), and planning the week with the chosen
 * dinners ([done]). The choices are stored as they are made (`planPick`), so leaving the screen or the app loses nothing;
 * the hidden recipes change nothing in the rotation. Both are forgotten once their week is over.
 */
class Planning(
    private val store: PlanStore,
    private val keptMeals: KeptMeals,
    private val weeks: WeekPlans,
    private val costs: WeekCosts,
    private val view: WeekView,
    private val recipes: RecipeCandidates,
    private val myRecipes: MyRecipes,
    /** Today as the household sees it: which weeks are over. */
    private val today: () -> LocalDate = ::serverToday,
) {
    fun get(weekStart: String): WeekPlanning = planning(parseWeekStart(weekStart))

    /**
     * Chooses one of my recipes for the week's dinners, in place of hiding it; choosing it again changes nothing. Any of
     * my recipes that is a meal with amounts, as for a meal chosen by hand ([MealChanges.choose]), whatever its
     * calories: nothing is refused for those. A [ConflictException] when every day still to choose for has a dinner
     * chosen already. The recipe is checked again in the transaction that stores the choice, so one deleted in between is
     * not found (404), as when it was deleted first.
     */
    fun pick(weekStart: String, recipeId: Long): WeekPlanning {
        val start = parseWeekStart(weekStart)
        val recipe = myRecipes.requireMine(recipeId)
        if (recipe.kind == RecipeKind.COMPONENT.name) throw ConflictException("This recipe is a building block, not a meal")
        recipes.candidate(recipeId) ?: throw ConflictException("This recipe has no amounts to plan with")
        store.writing {
            // Its amounts are worked out before, outside the turn every writer waits for; that it is still mine, here.
            myRecipes.requireMine(recipeId)
            forgetEndedWeeks()
            val picked = rows(start).filter { it.refused == 0L }
            if (picked.none { it.recipeId == recipeId }) {
                val open = openDays(start, keptMeals.kept(start)).size
                if (picked.size >= open) throw ConflictException(noDayLeft(open))
                store.upsertPick(start, recipeId, refused = false)
            }
        }
        return planning(start)
    }

    /** Takes a dinner out of the week's chosen ones; nothing when it is not one of them. */
    fun unpick(weekStart: String, recipeId: Long): WeekPlanning {
        val start = parseWeekStart(weekStart)
        store.writing { store.deletePick(start, recipeId, refused = false) }
        return planning(start)
    }

    /**
     * Hides one of my recipes from the week's suggestions ("Not this week"), for that week only: its rotation and rating
     * stay as they are. A chosen dinner hidden is no longer chosen. The recipe is checked in the transaction that hides it,
     * so one deleted in between is not found, as for [pick].
     */
    fun hide(weekStart: String, recipeId: Long): WeekPlanning {
        val start = parseWeekStart(weekStart)
        store.writing {
            myRecipes.requireMine(recipeId)
            forgetEndedWeeks()
            store.upsertPick(start, recipeId, refused = true)
        }
        return planning(start)
    }

    /** Shows a hidden recipe in the week's suggestions again; nothing when it is not hidden. */
    fun unhide(weekStart: String, recipeId: Long): WeekPlanning {
        val start = parseWeekStart(weekStart)
        store.writing { store.deletePick(start, recipeId, refused = true) }
        return planning(start)
    }

    /**
     * Plans the week with the dinners chosen for it ("Done", or "Fill the rest"): each goes on a day of its own
     * ([DinnerPool.place]), locked as a recipe chosen by hand, with its leftover lunch, and the planner fills everything
     * else as [WeekPlans.generate] does, keeping what that keeps, with none of the recipes hidden for the week: "Not
     * this week" says the user does not want it this week. Then the dinners are no longer chosen; the hidden recipes stay
     * hidden for the week. With nothing chosen nor hidden it is [WeekPlans.generate]. A [ConflictException] when more
     * dinners are chosen than there are days to put them on, or one can no longer be planned; nothing changes then.
     */
    fun done(weekStart: String, seed: Long = Random.nextLong()): WeekPlan {
        val start = parseWeekStart(weekStart)
        store.writing {
            forgetEndedWeeks()
            val (picked, hidden) = rows(start).partition { it.refused == 0L }
            weeks.fillWeek(start, seed, hidden = hidden.mapTo(HashSet()) { it.recipeId }) { kept ->
                if (picked.isEmpty()) return@fillWeek emptyList()
                val every = weeks.candidates(start, everyMeal = true).associateBy { it.recipeId }
                val dinners = picked.map { row -> candidateOf(row.recipeId, every) ?: throw ConflictException("\"${row.title}\" has no amounts to plan with: take it out first") }
                val days = openDays(start, kept)
                if (dinners.size > days.size) throw ConflictException(noDayLeft(days.size, chosen = dinners.size))
                DinnerPool.place(dinners, days, kept, every, weeks.request(start, locked = kept, seed = seed))
            }
            store.deletePicksPlaced(start)
        }
        return view.of(start)
    }

    /**
     * The week starting [start] as the planning screen shows it: the days still to choose a dinner for, the dinners chosen,
     * the hidden recipes and the strip's totals. The totals are of the week's meals that stay and the chosen dinners on the
     * days [DinnerPool.place] gives them now, with their leftover lunches: the meals [done] would store for them, with the
     * numbers the Plan gives them ([WeekCosts.withNumbers], [WeekCosts.costOfWeek], [WeekCosts.sums]).
     * Chosen dinners beyond the days left count in no total until one is taken out. All of it is read in one snapshot
     * ([PlanStore.reading]): the week planned with its chosen dinners in between ([done]) is seen before or after, never
     * with the dinners neither chosen nor on a day.
     */
    private fun planning(start: LocalDate): WeekPlanning = store.reading {
        val week = Week(start)
        val costOf = costs.costsIn(start)
        val days = openDays(start, week.kept)
        val placed = DinnerPool.place(week.picked.take(days.size), days, week.kept, week.byId, week.request)
        val counted = costs.withNumbers(start, week.kept, placed, costOf)
        val (cost, costWithoutOffers) = costs.costOfWeek(counted, costOf)
        val sums = costs.sums(counted)
        val eaten = counted.filter { it.status != MealStatus.SKIPPED }
        val targets = week.request.targets
        WeekPlanning(
            weekStart = start.toString(),
            targets = targets,
            openDays = days,
            picks = week.chosen.map { row ->
                val candidate = week.picked.firstOrNull { it.recipeId == row.recipeId }
                    ?: return@map DinnerPick(row.recipeId, row.title, 0.0, 0.0, 0.0, plannable = false)
                val dinner = week.pool.dinnerOf(candidate)
                val price = costOf(candidate.recipeId)
                DinnerPick(
                    candidate.recipeId, candidate.title, dinner.portions, dinner.kcal, dinner.proteinG, candidate.fibreG * dinner.portions,
                    price?.let { it.perServingWithOffers * dinner.portions }, price?.let { it.perServing * dinner.portions },
                )
            },
            notThisWeek = week.hidden.map { HiddenRecipe(it.recipeId, it.title) },
            totals = PlanningTotals(
                meals = eaten.size,
                cost = cost,
                costWithoutOffers = costWithoutOffers,
                kcal = sums.kcal,
                proteinG = sums.proteinG,
                fibreG = sums.fibreG,
                targetKcal = eaten.sumOf { targets.kcal * it.slot.share },
                targetProteinG = eaten.sumOf { targets.proteinG * it.slot.share },
                targetFibreG = targets.fibreG?.let { fibre -> eaten.sumOf { fibre * it.slot.share } },
            ),
        )
    }

    /**
     * What the week starting [start] is planned around: its meals that stay ([KeptMeals.kept]), the planner's
     * [request] with its candidates, [every] meal of mine as a candidate, the dinners [picked] and the recipes [hidden],
     * and the [pool] they make.
     */
    internal inner class Week(start: LocalDate) {
        val kept: List<PlannedMeal> = keptMeals.kept(start)
        val request: PlanRequest = weeks.request(start, locked = kept, seed = 0)
        val every: List<PlanCandidate> = weeks.candidates(start, everyMeal = true)
        val byId: Map<Long, PlanCandidate> = every.associateBy { it.recipeId }
        private val rows = rows(start)
        val hidden = rows.filter { it.refused != 0L }
        /** The rows of the dinners chosen, also one whose recipe can no longer be planned, which the screen lists to take out. */
        val chosen = rows.filter { it.refused == 0L }
        /** The dinners chosen that can be planned, as the planner sees them. */
        val picked: List<PlanCandidate> = chosen.mapNotNull { candidateOf(it.recipeId, byId) }
        val pool = DinnerPool.Week(request, kept, picked, weeksSinceEaten(start))
    }

    /**
     * What the week starting [start] is planned around ([Week]), for its suggestions too ([SuggestedDinners]), with [body]
     * reading whatever else it needs of it in the same snapshot ([PlanStore.reading]), as [planning] does.
     */
    internal fun <T> week(start: LocalDate, body: (Week) -> T): T = store.reading { body(Week(start)) }

    /**
     * The days of the week starting [start] that a chosen dinner can go on: today and the days after it, without a dinner
     * among the week's [kept] meals. A day that has passed is no day to plan a dinner for; of a week wholly ahead, every
     * day counts.
     */
    private fun openDays(start: LocalDate, kept: List<PlannedMeal>): List<Int> = (0 until WeekMeals.DAYS).filter { day ->
        !start.plusDays(day.toLong()).isBefore(today()) && kept.none { it.day == day && it.slot == MealSlot.DINNER }
    }

    /** The week's rows, picks and hidden recipes, in the order they were made. */
    private fun rows(start: LocalDate): List<SelectPicks> = store.picks(start)

    /**
     * Recipe [recipeId] as the planner sees it: one of [every] meal of mine, or else as any recipe of the account with
     * amounts ([RecipeCandidates.candidate]), such as one put back in the bank after it was chosen; null without amounts.
     */
    private fun candidateOf(recipeId: Long, every: Map<Long, PlanCandidate>): PlanCandidate? = every[recipeId] ?: recipes.candidate(recipeId)

    /** The whole weeks since each recipe was last eaten before the week starting [start], by recipe id. */
    private fun weeksSinceEaten(start: LocalDate): Map<Long, Int> = store.lastEaten(start)
        .associate { row -> row.recipeId to (ChronoUnit.DAYS.between(LocalDate.parse(row.weekStart), start) / 7).toInt() }

    /** Forgets the rows of every week that is over: a week that started more than six days before today. */
    private fun forgetEndedWeeks() = store.deletePicksBefore(today().minusDays(WeekMeals.DAYS - 1L))

    companion object {
        /** Why no more dinners can be chosen, or put on days, than the [open] days (those from today on without a dinner). */
        private fun noDayLeft(open: Int, chosen: Int? = null): String = when {
            open == 0 -> "Every day of this week from today on has a dinner that stays, so there is no day for a chosen one"
            chosen != null -> "$chosen dinners are chosen for $open days from today on without a dinner: take ${chosen - open} out first"
            else -> "Each of the $open days from today on without a dinner has one chosen already: take one out first"
        }
    }
}
