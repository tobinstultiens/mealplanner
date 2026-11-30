package dev.tobins.mealplanner.server.plan

import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.MealStatus
import dev.tobins.mealplanner.api.PlannedMeal
import dev.tobins.mealplanner.api.PrepInput
import dev.tobins.mealplanner.api.PrepSlot
import dev.tobins.mealplanner.api.RecipeKind
import dev.tobins.mealplanner.api.WeekPlan
import dev.tobins.mealplanner.planner.WeekPlanner
import dev.tobins.mealplanner.server.ConflictException
import dev.tobins.mealplanner.server.NotFoundException
import dev.tobins.mealplanner.server.accounts.ProfileRepository
import dev.tobins.mealplanner.server.recipes.MyRecipes
import dev.tobins.mealplanner.server.recipes.RecipeCandidates
import dev.tobins.mealplanner.server.serverToday
import java.time.LocalDate

/**
 * Preps a meal (issue 234): a recipe made once and eaten over several days, started by hand only, as the slots' meals,
 * as sides next to them (step 2), or both (issue 269). Making a batch, growing it by a side, taking a side out and
 * removing the batch are here; eating a skipped meal's share elsewhere is [SpareShares]', and how the plan, the
 * shopping list and the stock count a batch is [WeekMeals]' ([Batch]).
 */
class Prepping(
    private val store: PlanStore,
    private val weekMeals: WeekMeals,
    private val keptMeals: KeptMeals,
    private val view: WeekView,
    private val recipes: RecipeCandidates,
    private val myRecipes: MyRecipes,
    private val profiles: ProfileRepository,
    /** Today as the household sees it: a batch is never made on a day that has passed. */
    private val today: () -> LocalDate = ::serverToday,
) {
    /**
     * Makes [input]'s recipe on its made-on day and puts it in each of its meals, locked, each with the portion
     * the planner would give that slot within the profile's range; the batch is their sum. The recipe must be
     * one of mine, a meal, with amounts, and keep for the chosen way ([RecipeKeeps]): the meals are lunches and
     * dinners from the made-on day (the first of them is that day) to the last day it keeps. A slot may be
     * empty or hold a meal that may be replaced ([KeptMeals.whyKeepsItsRecipe]) and is of no other batch;
     * a dinner's leftover lunch goes with it. The made-on day is today or later: a batch can't be cooked in the past, and
     * the app offers no such day (issue 263). Answers the week starting [weekStart], the one the app shows.
     *
     * A slot with a [PrepSlot.side] eats the batch as a side of that many servings (a quarter or half) next to its meal
     * instead ([requireRoomForSide]): the meal keeps its main and its portion. One batch may be eaten so in some slots
     * and as the meal in others (issue 269); it is the sum of all its shares, and made with its first, a meal or a side,
     * on the made-on day. [PrepInput.side], as apps before issue 269 send it, makes every slot such a side.
     */
    fun create(weekStart: String, input: PrepInput): WeekPlan {
        val shown = parseWeekStart(weekStart)
        val madeOn = Batch.parseDate(input.madeOn)
        val places = input.meals.map(Batch::placeOf)
        require(input.meals.size >= 2) { "a prep is eaten in at least two meals" }
        require(places.distinct().size == places.size) { "each meal at most once" }
        require(input.meals.all { it.slot == MealSlot.LUNCH || it.slot == MealSlot.DINNER }) { "a prep is eaten at lunch or dinner" }
        require(input.side == null || input.meals.all { it.side == null }) { "a side is given for every meal or for each, not both" }
        val sides = input.meals.map { it.side ?: input.side }
        require(sides.all { it == null || it in SIDE_PORTIONS }) { "a side is a quarter or half a serving" }
        val dates = input.meals.map { Batch.parseDate(it.date) }
        require(dates.min() == madeOn) { "the first meal is on the day it is made" }
        if (madeOn < today()) throw ConflictException("${Batch.dayName(madeOn)} has passed: a prep is made today or later")
        val recipe = myRecipes.requireMine(input.recipeId)
        if (recipe.kind == RecipeKind.COMPONENT.name) throw ConflictException("This recipe is a building block, not a meal")
        val keeps = (if (input.vacuum) recipe.keepsVacuumDays else recipe.keepsDays)
            ?: throw ConflictException("Set how many days \"${recipe.title}\" keeps ${if (input.vacuum) "vacuum sealed" else "in a box"} first")
        val lastDay = madeOn.plusDays(keeps)
        if (dates.max() > lastDay) throw ConflictException("\"${recipe.title}\" keeps until ${Batch.dayName(lastDay)}")
        val candidate = recipes.candidate(input.recipeId) ?: throw ConflictException("This recipe has no amounts to plan with")
        val targets = profiles.planTargets()
        val range = profiles.portions()
        store.writing {
            val weeks = places.map { it.first }.distinct().associateWith { weekMeals.of(it) }
            for ((place, side) in places.zip(sides)) {
                val (week, day, slot) = place
                if (side != null) requireRoomForSide(week, weeks.getValue(week), day, slot, input.recipeId) else requireRoom(week, weeks.getValue(week), day, slot)
            }
            val prepId = store.insertPrep(input.recipeId, madeOn, lastDay, input.vacuum)
            for ((place, side) in places.zip(sides)) {
                val (week, day, slot) = place
                if (side != null) {
                    store.insertSidePortion(week, day, slot, prepId, side)
                    continue
                }
                // A slot of the prep, a side's too, is not the leftover lunch that goes with a dinner it replaces.
                val taken = places.filter { it.first == week }.map { it.second to it.third }.toSet()
                keptMeals.leftoversToReplace(week, weeks.getValue(week), day, slot)?.takeIf { (it.day to it.slot) !in taken }
                    ?.let { weekMeals.deleteMeal(week, it.day, it.slot) }
                val portions = WeekPlanner.portionsFor(candidate, slot, targets, range)
                val meal = PlannedMeal(day, slot, candidate.recipeId, candidate.title, portions, candidate.kcal * portions, candidate.proteinG * portions)
                weekMeals.saveInBatch(week, meal, prepId)
            }
        }
        return view.of(shown)
    }

    /**
     * Takes batch [id] out of the plan with all its meals, in every week: what removing the meal that makes it
     * does, once the app has named the later meals. Not once the batch was made (one of its meals eaten): its
     * meals then hold what the stock gave, and the later ones are skipped instead. A batch of another account
     * is not there (404). A batch eaten as sides takes only its sides: the meals they go with stay. A meal of
     * the batch with a side of another batch takes that side with it, unless that side stays
     * ([KeptMeals.whySideStays]).
     */
    fun remove(weekStart: String, id: Long): WeekPlan {
        val shown = parseWeekStart(weekStart)
        store.writing {
            val batch = batch(id)
            if (batch.made) throw ConflictException(madeAlready(batch))
            val weeks = batch.meals.map { it.week }.distinct().associateWith { weekMeals.of(it) }
            // A share in the box is under a standard meal's slot (issue 265): the standard meal stays, the share goes with the prep.
            val inBox = batch.meals.filter { it.boxed }
            for (meal in batch.meals.filterNot { it.side } - inBox.toSet()) {
                val stored = weeks.getValue(meal.week).first { it.day == meal.meal.day && it.slot == meal.meal.slot }
                keptMeals.whySideStays(meal.week, stored)?.let { why ->
                    throw ConflictException("${Batch.slotName(meal.date, meal.meal.slot)}: ${why.replaceFirstChar { it.lowercase() }}")
                }
            }
            for (meal in batch.meals) {
                when {
                    meal.side -> store.deleteSidePortion(meal.week, meal.meal.day, meal.meal.slot)
                    meal.boxed -> store.deleteBoxPortion(meal.week, meal.meal.day, meal.meal.slot)
                    else -> weekMeals.deleteMeal(meal.week, meal.meal.day, meal.meal.slot)
                }
            }
            store.deletePrep(id)
        }
        return view.of(shown)
    }

    /**
     * Takes the side next to the meal in [day]'s [slot] of the week starting [weekStart] out of its batch, which is made
     * smaller; the meal keeps its main. Not the side that makes the batch, nor one of a batch that was made
     * ([KeptMeals.whySideStays]); a meal without a side is a [NotFoundException].
     */
    fun removeSide(weekStart: String, day: Int, slot: MealSlot): WeekPlan {
        val start = parseWeekStart(weekStart)
        store.writing {
            val meal = weekMeals.of(start).firstOrNull { it.day == day && it.slot == slot && it.side != null }
                ?: throw NotFoundException("No side next to the meal of day $day $slot")
            keptMeals.whySideStays(start, meal)?.let { throw ConflictException(it) }
            store.deleteSidePortion(start, day, slot)
        }
        return view.of(start)
    }

    /**
     * Adds a side of [PrepSlot.side] servings of batch [id] next to the meal in [side]'s slot (issue 269): the batch grows
     * by it, and is bought and cooked with it. Only while the batch is still to make, as what was made can't grow: not
     * once one of its meals was eaten. The slot is after the batch's first share, which stays the one that makes it, up
     * to its last day, today or later, and has a meal still to eat without a side that is not of this batch itself
     * ([requireRoomForSide]). A batch of another account is not there (404). Answers the week starting [weekStart].
     */
    fun addSide(weekStart: String, id: Long, side: PrepSlot): WeekPlan {
        val shown = parseWeekStart(weekStart)
        val portions = side.side
        require(portions != null && portions in SIDE_PORTIONS) { "a side is a quarter or half a serving" }
        require(side.slot == MealSlot.LUNCH || side.slot == MealSlot.DINNER) { "a prep is eaten at lunch or dinner" }
        val (week, day, slot) = Batch.placeOf(side)
        val date = week.plusDays(day.toLong())
        store.writing {
            val batch = batch(id)
            if (batch.made) throw ConflictException("This prepped batch was made already: it can't take another side")
            if (date < today()) throw ConflictException("${Batch.dayName(date)} has passed: a side is added today or later")
            if (date > batch.lastDay) throw ConflictException("\"${batch.title}\" keeps until ${Batch.dayName(batch.lastDay)}")
            val first = batch.meals.firstOrNull() ?: throw NotFoundException("No prep with id $id")
            if (!first.isBefore(date, slot)) {
                throw ConflictException("It is made with ${Batch.slotName(first.date, first.meal.slot)}: a side of it comes after that")
            }
            val meals = weekMeals.of(week)
            if (meals.any { it.day == day && it.slot == slot && it.prep?.id == id }) {
                throw ConflictException("${Batch.slotName(date, slot)} is a meal of this batch already")
            }
            if (batch.mealAt(date, slot)?.boxed == true) {
                throw ConflictException("${Batch.slotName(date, slot)} holds a skipped share of this batch in the box already")
            }
            requireRoomForSide(week, meals, day, slot, batch.recipeId)
            store.insertSidePortion(week, day, slot, id, portions)
        }
        return view.of(shown)
    }

    /**
     * Why [batch], made already, can't be removed, in the words of how it is eaten: a batch eaten as sides speaks of its
     * sides, which are skipped with their meals (issue 263), and one eaten both ways of both (issue 269).
     */
    private fun madeAlready(batch: Batch): String = when {
        batch.meals.all { it.side } -> "This prepped side was made already: mark the meals you do not eat it with skipped instead"
        batch.meals.none { it.side } -> "This prepped batch was made already: mark the meals you do not eat skipped instead"
        else -> "This prepped batch was made already: mark the meals you do not eat, or do not eat it with, skipped instead"
    }

    /** Batch [id] of this account; a [NotFoundException] for any other. */
    private fun batch(id: Long): Batch = store.batches(listOf(id))[id] ?: throw NotFoundException("No prep with id $id")

    /**
     * Refuses a slot for a side of a batch of recipe [recipeId] unless it has a meal still to eat without a side, whose main
     * is another recipe: a side goes next to a meal's main, which it neither replaces nor resizes, and is eaten or skipped
     * with it; and no plate holds one recipe twice, as a reroll never makes it (issue 263).
     */
    private fun requireRoomForSide(week: LocalDate, meals: List<PlannedMeal>, day: Int, slot: MealSlot, recipeId: Long) {
        val meal = meals.firstOrNull { it.day == day && it.slot == slot }
        val name = Batch.slotName(week.plusDays(day.toLong()), slot)
        when {
            meal == null -> throw ConflictException("$name has no meal for a side to go with")
            meal.status != MealStatus.PLANNED -> throw ConflictException("$name was ${meal.status.name.lowercase()} already")
            meal.side != null -> throw ConflictException("$name has a side already")
            meal.recipeId == recipeId -> throw ConflictException("$name is \"${meal.title}\" already: its side is another recipe")
        }
    }

    /**
     * Refuses a slot for a meal of a batch unless it is empty or its meal may be replaced and is of no other batch:
     * a locked meal the owner chose may be, as making a prep there is choosing again. Not a slot with a skipped meal's
     * share in the box under it (issue 265), as for [SpareShares]' room. Nor one with foods (issue 358): they stay in
     * their slot until taken out, and a meal of a batch, bought and taken from the stock as the batch, has none next to it.
     */
    private fun requireRoom(week: LocalDate, meals: List<PlannedMeal>, day: Int, slot: MealSlot) {
        val meal = meals.firstOrNull { it.day == day && it.slot == slot } ?: return
        val name = Batch.slotName(week.plusDays(day.toLong()), slot)
        if (meal.prep != null) throw ConflictException("$name is from another prepped batch already")
        if (meal.foodsId != null) throw ConflictException("$name has foods: take them out first to eat a prepped meal there")
        keptMeals.whyKeepsItsRecipe(week, meal, meals)?.let { throw ConflictException("$name: $it") }
        if (weekMeals.box(week, day, slot) != null) throw ConflictException("$name holds the share of a skipped prepped meal in the box already")
    }

    companion object {
        /** The portions a side may be, in servings: a quarter or half a serving, as the owner portions one (issue 234). */
        val SIDE_PORTIONS = setOf(0.25, 0.5)
    }
}
