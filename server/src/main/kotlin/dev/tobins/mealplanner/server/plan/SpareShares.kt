package dev.tobins.mealplanner.server.plan

import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.MealStatus
import dev.tobins.mealplanner.api.PlannedMeal
import dev.tobins.mealplanner.api.PrepPastLastDay
import dev.tobins.mealplanner.api.PrepSlot
import dev.tobins.mealplanner.api.SparePortion
import dev.tobins.mealplanner.api.SpareMove
import dev.tobins.mealplanner.api.WeekPlan
import dev.tobins.mealplanner.server.ConflictException
import dev.tobins.mealplanner.server.NotFoundException
import dev.tobins.mealplanner.server.ingredients.MealRef
import dev.tobins.mealplanner.server.recipes.RecipeCandidates
import dev.tobins.mealplanner.server.serverToday
import java.time.LocalDate

/**
 * What is left in the box of a prepped batch ([Prepping]): the shares of skipped meals still to eat, eating one in a later
 * meal instead, and the batches whose last day has passed with something perhaps still in a box.
 */
class SpareShares(
    private val store: PlanStore,
    private val weekMeals: WeekMeals,
    private val keptMeals: KeptMeals,
    private val view: WeekView,
    private val recipes: RecipeCandidates,
    /** Today as the household sees it: a share is never eaten in a meal of a day that has passed, as a batch is never made then. */
    private val today: () -> LocalDate = ::serverToday,
) {
    /**
     * The shares of skipped meals still in the box on [date]: of every batch that keeps until then or later,
     * each skipped meal whose share was not eaten elsewhere, with the lunches and dinners it can still go to
     * ([room]) and the next free one of them to propose ([SparePortion.proposed]): empty for a meal's share, so that one
     * tap never replaces a planned meal. Never one past its last day: from the day after, it is not listed at all. The
     * batches and the weeks' meals are read in one snapshot ([PlanStore.reading]): a share eaten elsewhere in between is
     * either still in the box with every place it could go, or gone.
     */
    fun spare(date: String): List<SparePortion> = store.reading {
        val day = Batch.parseDate(date)
        val ids = store.prepsKeeping(day).map { it.id }
        val weeks = HashMap<LocalDate, List<PlannedMeal>>()
        store.batches(ids).values.sortedBy { it.madeOn }.flatMap { batch ->
            batch.meals.filter { it.meal.status == MealStatus.SKIPPED && it.share > 0.0 }.map { skipped ->
                val weekOf = { week: LocalDate -> weeks.getOrPut(week) { weekMeals.of(week) } }
                val room = room(batch, skipped, from = day, weekOf)
                SparePortion(
                    prepId = batch.id,
                    recipeId = batch.recipeId,
                    // A side's meal is that of its main: the side is the batch's recipe.
                    title = if (skipped.side) batch.title else skipped.meal.title,
                    portions = skipped.share,
                    skipped = PrepSlot(skipped.date.toString(), skipped.meal.slot),
                    lastDay = batch.lastDay.toString(),
                    room = room,
                    side = skipped.side,
                    proposed = if (skipped.side) room.firstOrNull() else room.firstOrNull { isEmpty(it, weekOf) },
                )
            }
        }
    }

    /**
     * The batches whose last day was the day before [today] that may have left something in a box ([Batch.pastLastDay]),
     * for the notification to throw it away (issue 264). Only the day after: the box is to go then, and a batch is told
     * of once. Each batch goes by its own last day, so one kept vacuum sealed comes later than one in a box.
     */
    fun pastLastDay(today: LocalDate): List<PrepPastLastDay> {
        val ids = store.prepsEndingOn(today.minusDays(1))
        val batches = store.batches(ids)
        return ids.mapNotNull { batches[it]?.pastLastDay() }
    }

    /**
     * Eats the share of the skipped meal [SpareMove.from] of batch [id] in [SpareMove.to] instead: a lunch or dinner
     * after it, today or later, up to the batch's last day, that has room ([hasRoom]); whatever was planned there goes. A
     * day that has passed is refused, as making a batch or adding a side there is: what was eaten then is history. The
     * skipped meal stays skipped with a share of 0, and what the stock gave for its share and what was in it go along, so
     * the batch, the shopping list and the stock stay as they were. A skipped side goes next to the meal there instead
     * ([hasRoomForSide]), with what the stock gave for it, and is no longer next to the skipped meal; not where a share of
     * its batch is in the box, which [Prepping.addSide] refuses in the same words. The side the batch is made with stays
     * there at 0, as a skipped meal does, so its meal still makes the batch (it shows the batch to cook and can't be
     * removed on its own). Answers the week starting [weekStart].
     */
    fun eatSpare(weekStart: String, id: Long, move: SpareMove): WeekPlan {
        val shown = parseWeekStart(weekStart)
        require(move.to.slot == MealSlot.LUNCH || move.to.slot == MealSlot.DINNER) { "a prep is eaten at lunch or dinner" }
        store.writing {
            val batch = batch(id)
            val from = batch.mealAt(Batch.parseDate(move.from.date), move.from.slot)
                ?.takeIf { it.meal.status == MealStatus.SKIPPED && it.share > 0.0 }
                ?: throw ConflictException("That meal of the batch is not skipped, or its share is eaten elsewhere already")
            val (week, day, slot) = Batch.placeOf(move.to)
            val target = week.plusDays(day.toLong())
            if (target < today()) throw ConflictException("${Batch.dayName(target)} has passed: a share in the box is eaten today or later")
            if (target > batch.lastDay) throw ConflictException("It keeps until ${Batch.dayName(batch.lastDay)}: it can't be eaten later")
            if (!from.isBefore(target, slot)) throw ConflictException("It can only be eaten in a later meal")
            val meals = weekMeals.of(week)
            val old = from.ref
            if (from.side) {
                if (batch.mealAt(target, slot)?.boxed == true) {
                    throw ConflictException("${Batch.slotName(target, slot)} holds a skipped share of this batch in the box already")
                }
                if (!hasRoomForSide(week, meals, day, slot, batch)) throw ConflictException("${Batch.slotName(target, slot)} has no meal of another recipe still to eat without a side")
                store.insertSidePortion(week, day, slot, batch.id, from.share)
                // The batch is still made on its made-on day, with that meal's side, as with a meal of a batch.
                if (batch.isCook(old.week, from.meal, side = true)) {
                    store.clearSideShare(old.week, old.day, old.slot)
                } else {
                    store.deleteSidePortion(old.week, old.day, old.slot)
                }
            } else {
                if (!hasRoom(week, meals, day, slot, batch.id)) throw ConflictException("${Batch.slotName(target, slot)} has a meal that stays")
                keptMeals.leftoversToReplace(week, meals, day, slot)?.let { weekMeals.deleteMeal(week, it.day, it.slot) }
                val eaten = if (from.boxed) fromBox(batch, from) else from.meal
                weekMeals.saveInBatch(week, eaten.copy(day = day, slot = slot, status = MealStatus.PLANNED), batch.id)
                if (from.boxed) {
                    // Its slot is the standard meal's, which keeps what was in it; the share leaves the box.
                    store.deleteBoxPortion(old.week, old.day, old.slot)
                } else {
                    store.clearPrepShare(old.week, old.day, old.slot)
                    store.moveMealLines(old.week, old.day, old.slot, week, day, slot)
                }
            }
            // A share in the box is eaten as the meal there.
            val role = if (from.boxed) MealRef.MEAL else old.role
            store.moveStockUses(from = old, to = MealRef.of(week, day, slot, role))
        }
        return view.of(shown)
    }

    /**
     * The meal that [boxed], a share of [batch] in the box (issue 265), becomes where it is eaten: its portions of the
     * batch's recipe with their numbers as the recipe is now, as a side's are, since the skipped meal it was has left its slot.
     */
    private fun fromBox(batch: Batch, boxed: BatchMeal): PlannedMeal {
        val recipe = recipes.candidate(batch.recipeId)
        return boxed.meal.copy(kcal = (recipe?.kcal ?: 0.0) * boxed.share, proteinG = (recipe?.proteinG ?: 0.0) * boxed.share)
    }

    /** Batch [id] of this account; a [NotFoundException] for any other. */
    private fun batch(id: Long): Batch = store.batches(listOf(id))[id] ?: throw NotFoundException("No prep with id $id")

    /**
     * The lunches and dinners [skipped]'s share may still be eaten in: after it, from [from] on, up to [batch]'s last
     * day, each one that [hasRoom], or for a side [hasRoomForSide]. [weekOf] gives a week's meals.
     */
    private fun room(batch: Batch, skipped: BatchMeal, from: LocalDate, weekOf: (LocalDate) -> List<PlannedMeal>): List<PrepSlot> =
        generateSequence(maxOf(from, skipped.date)) { it.plusDays(1) }.takeWhile { it <= batch.lastDay }.flatMap { date ->
            listOf(MealSlot.LUNCH, MealSlot.DINNER).filter { slot -> skipped.isBefore(date, slot) }.map { PrepSlot(date.toString(), it) }
        }.filter { slot ->
            val (week, day, mealSlot) = Batch.placeOf(slot)
            if (skipped.side) hasRoomForSide(week, weekOf(week), day, mealSlot, batch) else hasRoom(week, weekOf(week), day, mealSlot, batch.id)
        }.toList()

    /** Whether [slot] holds no meal, in its week as [weekOf] gives it: a free lunch or dinner to propose for a share ([SparePortion.proposed]). */
    private fun isEmpty(slot: PrepSlot, weekOf: (LocalDate) -> List<PlannedMeal>): Boolean {
        val (week, day, mealSlot) = Batch.placeOf(slot)
        return weekOf(week).none { it.day == day && it.slot == mealSlot }
    }

    /**
     * Whether a slot can take a meal of batch [batchId]: it is empty, or its meal is still to eat, not locked (the
     * owner chose it), of no batch, and may be replaced ([KeptMeals.whyKeepsItsRecipe]); and its side, if it has
     * one, is of another batch, as a batch is never both a slot's meal and the side next to it ([Batch.mealAt]). Not a
     * slot with a skipped meal's share in the box under it (issue 265): a slot holds one share of a batch at most. Nor
     * one with foods (issue 358), as [Prepping] has it for a new batch.
     */
    private fun hasRoom(week: LocalDate, meals: List<PlannedMeal>, day: Int, slot: MealSlot, batchId: Long): Boolean {
        val meal = meals.firstOrNull { it.day == day && it.slot == slot } ?: return true
        return meal.prep == null && !meal.locked && meal.foodsId == null && meal.status == MealStatus.PLANNED && meal.side?.prep?.id != batchId &&
            keptMeals.whyKeepsItsRecipe(week, meal, meals) == null && weekMeals.box(week, day, slot) == null
    }

    /**
     * Whether a slot of the week starting [week] can take a side of [batch]: its meal is still to eat, has no side, and is
     * neither of that batch itself nor of its recipe, and no share of the batch is in the box under it, as [Prepping] has it
     * for a side added to a batch: a slot holds one share of a batch at most ([Batch.mealAt]).
     */
    private fun hasRoomForSide(week: LocalDate, meals: List<PlannedMeal>, day: Int, slot: MealSlot, batch: Batch): Boolean {
        val meal = meals.firstOrNull { it.day == day && it.slot == slot } ?: return false
        return meal.status == MealStatus.PLANNED && meal.side == null && meal.prep?.id != batch.id && meal.recipeId != batch.recipeId &&
            batch.mealAt(week.plusDays(day.toLong()), slot)?.boxed != true
    }
}
