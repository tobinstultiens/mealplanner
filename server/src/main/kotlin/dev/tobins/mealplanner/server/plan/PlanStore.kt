package dev.tobins.mealplanner.server.plan

import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.MealStatus
import dev.tobins.mealplanner.api.PlannedMeal
import dev.tobins.mealplanner.recipes.IngredientLine
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.db.Prep
import dev.tobins.mealplanner.server.db.RecipeIngredient
import dev.tobins.mealplanner.server.db.SelectBoxPortion
import dev.tobins.mealplanner.server.db.SelectLastEaten
import dev.tobins.mealplanner.server.db.SelectPicks
import dev.tobins.mealplanner.server.db.SelectSidePortion
import dev.tobins.mealplanner.server.ingredients.MealRef
import dev.tobins.mealplanner.server.writing
import java.time.Instant
import java.time.LocalDate

/**
 * What the plan's rules read and write in the database for one account (the tables of `Plan.sq`; what the stock gave a
 * meal, `stockUse` of `Pantry.sq`, which [holdsStock] reads and [moveStockUses] moves; and the recipes of the slots'
 * foods with their lines in `Recipe.sq`, which a meal's row points at): rows in, values out, and no rule of what may
 * change. It is built for the account [userId], so a caller never names one, and every query it runs is of that account
 * only. The rules ([WeekMeals], [MealChanges], [Eating], ...) call it and no query.
 */
class PlanStore(private val db: Database, private val userId: Long) {
    private val q = db.planQueries
    private val recipeQ = db.recipeQueries

    /**
     * Runs [body] in a transaction that holds the write lock ([writing]); inside another one on this thread it joins
     * that one, so a rule that calls another rule's change still makes one transaction of the two.
     */
    fun <T> writing(body: () -> T): T = db.writing(body)

    /**
     * Runs [body] in one transaction without the write lock, for reads only: what it reads together is one snapshot, so
     * that a change another request commits in between is not seen in half of it (issue 424). No writer waits for it; and
     * [body] writes nothing, as a write could not take the lock from a snapshot that another write has passed.
     */
    fun <T> reading(body: () -> T): T = db.transactionWithResult { body() }

    /**
     * The meals stored for the week starting [start], by day, as their rows have them: without their batches or sides,
     * which [prepIdsIn] and [sideIdsIn] give. A slot of foods alone is a row whose foods are its recipe.
     */
    fun mealsIn(start: LocalDate): List<PlannedMeal> = q.selectWeek(userId, start.toString()).executeAsList().map {
        PlannedMeal(
            day = it.day.toInt(),
            slot = MealSlot.valueOf(it.slot),
            recipeId = it.recipeId,
            title = it.title,
            portions = it.portions,
            kcal = it.kcal,
            proteinG = it.proteinG,
            leftover = it.leftover != 0L,
            locked = it.locked != 0L,
            status = MealStatus.valueOf(it.status),
            foodsOnly = it.foodsId != null && it.foodsId == it.recipeId,
            foodsId = it.foodsId,
        )
    }

    /** The batch each meal of the week starting [start] is eaten from, by day and slot. */
    fun prepIdsIn(start: LocalDate): Map<Pair<Int, MealSlot>, Long> =
        q.selectWeekPrepIds(userId, start.toString()).executeAsList().associate { (it.day.toInt() to MealSlot.valueOf(it.slot)) to it.prepId }

    /** The batch the side next to each meal of the week starting [start] is taken from, by day and slot. */
    fun sideIdsIn(start: LocalDate): Map<Pair<Int, MealSlot>, Long> =
        q.selectWeekSides(userId, start.toString()).executeAsList().associate { (it.day.toInt() to MealSlot.valueOf(it.slot)) to it.prepId }

    /** The batch of each share in the box under a slot of the week starting [start], by day and slot. */
    fun boxesIn(start: LocalDate): Map<Pair<Int, MealSlot>, Long> =
        q.selectWeekBoxes(userId, start.toString()).executeAsList().associate { (it.day.toInt() to MealSlot.valueOf(it.slot)) to it.prepId }

    /** The share in the box under [day]'s [slot] of the week starting [start]; null when it holds none. */
    fun box(start: LocalDate, day: Int, slot: MealSlot): SelectBoxPortion? =
        q.selectBoxPortion(userId, start.toString(), day.toLong(), slot.name).executeAsOneOrNull()

    /** The side next to the meal in [day]'s [slot] of the week starting [start]; null when it has none. */
    fun side(start: LocalDate, day: Int, slot: MealSlot): SelectSidePortion? =
        q.selectSidePortion(userId, start.toString(), day.toLong(), slot.name).executeAsOneOrNull()

    /** The foods of [day]'s [slot] of the week starting [start]; null without foods, or without a meal there. */
    fun foodsIdIn(start: LocalDate, day: Int, slot: MealSlot): Long? =
        q.selectMealFoods(userId, start.toString(), day.toLong(), slot.name).executeAsOneOrNull()?.foodsId

    /** Whether the stock gave something for the meal in [day]'s [slot] of the week starting [start], kept under it. */
    fun holdsStock(start: LocalDate, day: Int, slot: MealSlot): Boolean =
        db.pantryQueries.selectStockUses(userId, start.toString(), day.toLong(), slot.name, MealRef.MEAL).executeAsList().isNotEmpty()

    /** The batches [ids] with every meal of each, in every week ([Batch.of]); one of another account is not there. */
    fun batches(ids: Collection<Long>): Map<Long, Batch> {
        if (ids.isEmpty()) return emptyMap()
        val meals = q.selectPrepMeals(userId, ids.distinct()).executeAsList().groupBy { it.prepId }
        return ids.distinct().mapNotNull { id -> q.selectPrep(userId, id).executeAsOneOrNull() }.associate { row ->
            row.id to Batch.of(row, meals[row.id].orEmpty())
        }
    }

    /** The batches still keeping on [start] or later, in the order they are made. */
    fun prepsKeeping(start: LocalDate): List<Prep> = q.selectPrepsKeeping(userId, start.toString()).executeAsList()

    /** The batches whose last day is [lastDay], in the order they are made. */
    fun prepsEndingOn(lastDay: LocalDate): List<Long> = q.selectPrepsEndingOn(userId, lastDay.toString()).executeAsList()

    /**
     * Stores a batch of [recipeId] made on [madeOn] that keeps until [lastDay], and answers its id. The id is the connection's
     * last insert, so it is called inside the transaction ([writing]) that goes on to store the batch's meals.
     */
    fun insertPrep(recipeId: Long, madeOn: LocalDate, lastDay: LocalDate, vacuum: Boolean): Long {
        q.insertPrep(userId, recipeId, madeOn.toString(), lastDay.toString(), if (vacuum) 1 else 0)
        return q.lastPrepId().executeAsOne()
    }

    /** Takes batch [id] out, with the shares of its meals, sides and box. */
    fun deletePrep(id: Long) = q.deletePrep(userId, id)

    /** The dinners chosen and the recipes hidden for the week starting [start] on the planning screen, in the order they were made. */
    fun picks(start: LocalDate): List<SelectPicks> = q.selectPicks(userId, start.toString()).executeAsList()

    /** How many dinners are chosen for the week starting [start] on the planning screen. */
    fun countPicks(start: LocalDate): Int = q.countPicks(userId, start.toString()).executeAsOne().toInt()

    /**
     * Chooses recipe [recipeId] for the week starting [start] on the planning screen, or hides it there when [refused],
     * in place of the row of it, as the last of the week's rows.
     */
    fun upsertPick(start: LocalDate, recipeId: Long, refused: Boolean) =
        q.upsertPick(userId, start.toString(), recipeId, if (refused) 1 else 0)

    /** Takes recipe [recipeId] out of the dinners chosen for the week starting [start], or with [refused] out of those hidden. */
    fun deletePick(start: LocalDate, recipeId: Long, refused: Boolean) =
        q.deletePick(userId, start.toString(), recipeId, if (refused) 1 else 0)

    /** Takes the dinners chosen for the week starting [start] out; the recipes hidden for it stay. */
    fun deletePicksPlaced(start: LocalDate) = q.deletePicksPlaced(userId, start.toString())

    /** Takes out the rows of the planning screen, chosen and hidden, of every week that started before [start]. */
    fun deletePicksBefore(start: LocalDate) = q.deletePicksEnded(userId, start.toString())

    /** The week each recipe was last eaten in before the week starting [start]: skipped meals, leftovers and foods alone left out. */
    fun lastEaten(start: LocalDate): List<SelectLastEaten> = q.selectLastEaten(userId, start.toString()).executeAsList()

    /**
     * Writes [meal] in its slot of the week starting [start], in place of the row there, without foods. The rows that
     * belong to the slot's old meal (its share of a batch, its side, a share in the box, what the stock gave it, what was
     * in it) go with that row.
     */
    fun upsertMeal(start: LocalDate, meal: PlannedMeal) {
        q.upsertMeal(
            userId, start.toString(), meal.day.toLong(), meal.slot.name, meal.recipeId, meal.title, meal.portions,
            meal.kcal, meal.proteinG, if (meal.leftover) 1 else 0, if (meal.locked) 1 else 0, meal.status.name,
        )
    }

    /** Takes the meal out of [day]'s [slot] of the week starting [start], with every row that belongs to it. */
    fun deleteMeal(start: LocalDate, day: Int, slot: MealSlot) = q.deleteMeal(userId, start.toString(), day.toLong(), slot.name)

    fun setFoods(start: LocalDate, day: Int, slot: MealSlot, foodsId: Long?) = q.setMealFoods(foodsId, userId, start.toString(), day.toLong(), slot.name)

    /** The title and numbers of a slot of foods alone; nothing for a slot with a recipe. */
    fun setFoodsMeal(start: LocalDate, day: Int, slot: MealSlot, title: String, kcal: Double, proteinG: Double) =
        q.setFoodsMeal(title, kcal, proteinG, userId, start.toString(), day.toLong(), slot.name)

    fun setLocked(start: LocalDate, day: Int, slot: MealSlot, locked: Boolean) =
        q.setLocked(if (locked) 1 else 0, userId, start.toString(), day.toLong(), slot.name)

    fun setStatus(start: LocalDate, day: Int, slot: MealSlot, status: MealStatus) =
        q.setStatus(status.name, userId, start.toString(), day.toLong(), slot.name)

    /** What the meal in [day]'s [slot] of the week starting [start] ate that differs from its recipe, grams eaten by ingredient id. */
    fun mealLines(start: LocalDate, day: Int, slot: MealSlot): Map<Long, Double> =
        q.selectMealLines(userId, start.toString(), day.toLong(), slot.name).executeAsList().associate { it.ingredientId to it.grams }

    /** What each meal of the week starting [start] ate that differs from its recipe, by day and slot; grams eaten by ingredient id. */
    fun weekLines(start: LocalDate): Map<Pair<Int, MealSlot>, Map<Long, Double>> =
        q.selectWeekLines(userId, start.toString()).executeAsList()
            .groupBy({ it.day.toInt() to MealSlot.valueOf(it.slot) }, { it.ingredientId to it.grams })
            .mapValues { (_, lines) -> lines.toMap() }

    /** Takes out what the meal in [day]'s [slot] ate that differs from its recipe: it is eaten as its recipe. */
    fun deleteMealLines(start: LocalDate, day: Int, slot: MealSlot) =
        q.deleteMealLines(userId, start.toString(), day.toLong(), slot.name)

    /** What the meal in [day]'s [slot] ate of ingredient [ingredientId] that differs from its recipe. */
    fun insertMealLine(start: LocalDate, day: Int, slot: MealSlot, ingredientId: Long, grams: Double) =
        q.insertMealLine(userId, start.toString(), day.toLong(), slot.name, ingredientId, grams)

    /** The meal in [day]'s [slot] is eaten from batch [prepId], its own portions. */
    fun insertPrepPortion(start: LocalDate, day: Int, slot: MealSlot, prepId: Long) =
        q.insertPrepPortion(userId, start.toString(), day.toLong(), slot.name, prepId)

    fun insertSidePortion(start: LocalDate, day: Int, slot: MealSlot, prepId: Long, portions: Double?) =
        q.insertSidePortion(userId, start.toString(), day.toLong(), slot.name, prepId, portions)

    fun insertBoxPortion(start: LocalDate, day: Int, slot: MealSlot, prepId: Long, portions: Double?) =
        q.insertBoxPortion(userId, start.toString(), day.toLong(), slot.name, prepId, portions)

    /** Takes the meal in [day]'s [slot] out of its batch: the row of its own share. */
    fun deleteMealPortion(start: LocalDate, day: Int, slot: MealSlot) = q.deleteMealPortion(userId, start.toString(), day.toLong(), slot.name)

    /** Takes the side next to the meal in [day]'s [slot] out of its batch; the meal stays. */
    fun deleteSidePortion(start: LocalDate, day: Int, slot: MealSlot) = q.deleteSidePortion(userId, start.toString(), day.toLong(), slot.name)

    /** Takes the share in the box under [day]'s [slot] out of its batch; the slot's meal stays. */
    fun deleteBoxPortion(start: LocalDate, day: Int, slot: MealSlot) = q.deleteBoxPortion(userId, start.toString(), day.toLong(), slot.name)

    /** The share of the skipped meal in [day]'s [slot] is 0: it is eaten in another meal. */
    fun clearPrepShare(start: LocalDate, day: Int, slot: MealSlot) = q.clearPrepShare(userId, start.toString(), day.toLong(), slot.name)

    /** The share of the skipped side next to the meal in [day]'s [slot] is 0: it is eaten next to another meal. */
    fun clearSideShare(start: LocalDate, day: Int, slot: MealSlot) = q.clearSideShare(userId, start.toString(), day.toLong(), slot.name)

    /**
     * Moves what the meal in [day]'s [slot] of the week starting [start] ate that differs from its recipe to the meal in
     * [toDay]'s [toSlot] of the week starting [toStart].
     */
    fun moveMealLines(start: LocalDate, day: Int, slot: MealSlot, toStart: LocalDate, toDay: Int, toSlot: MealSlot) =
        q.moveMealLines(toStart.toString(), toDay.toLong(), toSlot.name, userId, start.toString(), day.toLong(), slot.name)

    /** Moves what the stock gave and kept under [from] to [to], as [to]'s own. */
    fun moveStockUses(from: MealRef, to: MealRef) = q.moveStockUses(
        to.week.toString(), to.day.toLong(), to.slot.name, to.role, userId, from.week.toString(), from.day.toLong(), from.slot.name, from.role,
    )

    /**
     * Stores the recipe of a slot's foods (`recipe.slotFoods`), titled [title] and edited at [editedAt], and answers its
     * id. The id is the connection's last insert, so it is called inside the transaction that goes on to store its foods.
     */
    fun insertSlotFoods(title: String, editedAt: Instant): Long {
        recipeQ.insertSlotFoods(userId, title, editedAt.toString())
        return recipeQ.lastInsertId().executeAsOne()
    }

    /** The foods of [foodsId], the lines of its recipe, in their order. [foodsId] is read from the account's plan, or was just made for it. */
    fun slotFoods(foodsId: Long): List<RecipeIngredient> = recipeQ.selectIngredients(foodsId).executeAsList()

    /** Stores [line] as the food at [position] of [foodsId], which is read from the account's plan or was just made for it. */
    fun insertSlotFood(foodsId: Long, line: IngredientLine, position: Long) =
        recipeQ.insertIngredient(foodsId, position, line.amount, line.unit, line.dimension?.name, line.baseAmount, line.item, null, line.ingredientId)

    /** Food [foodId] of [foodsId] becomes [line]; nothing when [foodsId] is not the recipe of a slot's foods of this account. */
    fun updateSlotFood(foodsId: Long, foodId: Long, line: IngredientLine) =
        recipeQ.updateSlotFood(line.amount, line.unit, line.dimension?.name, line.baseAmount, line.item, line.ingredientId, foodId, userId, foodsId)

    /** Takes food [foodId] out of [foodsId]; nothing when [foodsId] is not the recipe of a slot's foods of this account. */
    fun deleteSlotFood(foodsId: Long, foodId: Long) = recipeQ.deleteSlotFood(foodId, userId, foodsId)

    /** The title of the recipe of foods [foodsId], and when it was edited. */
    fun setSlotFoodsTitle(foodsId: Long, title: String, editedAt: Instant) =
        recipeQ.setSlotFoodsTitle(title, editedAt.toString(), userId, foodsId)

    /** Deletes the recipes of foods that no meal of the plan holds any more, with their lines. */
    fun deleteUnusedSlotFoods() = recipeQ.deleteUnusedSlotFoods(userId)
}
