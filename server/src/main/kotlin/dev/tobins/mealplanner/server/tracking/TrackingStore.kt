package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.db.FoodLog
import dev.tobins.mealplanner.server.db.SelectComboFoods
import dev.tobins.mealplanner.server.db.SelectDaysLoggedByFood
import dev.tobins.mealplanner.server.db.SelectLastOfFood
import dev.tobins.mealplanner.server.db.SelectLoggedFoods
import dev.tobins.mealplanner.server.db.SelectUsualCandidates
import dev.tobins.mealplanner.server.db.Weight
import dev.tobins.mealplanner.server.db.Combo as ComboRow
import dev.tobins.mealplanner.server.writing

/**
 * What the food log and the weights read and write in the database for one account: what was eaten (`foodLog`), the
 * groups it was logged in (`foodLogGroup`), the combos and their foods (`combo`, `comboFood`) and the weighings (`weight`,
 * all `Tracking.sq`). Rows in, rows out, and no rule. It is built for the account [userId], so a caller never names one,
 * and every statement it runs names that account. The rules ([FoodLogging], [Diary], [Combos], [Weights]) call it and no
 * query.
 */
class TrackingStore(private val db: Database, private val userId: Long) {
    private val q = db.trackingQueries

    /**
     * Runs [body] in a transaction that holds the write lock ([writing]); inside another one on this thread it joins
     * that one, so a weighing and the profile's weight it changes are one transaction.
     */
    fun <T> writing(body: () -> T): T = db.writing(body)

    /** The account's entries of [date], in the order they were logged. */
    fun entriesOn(date: String): List<FoodLog> = q.selectLogForDate(userId, date).executeAsList()

    /** The account's entry [id]; null when it has none such. */
    fun entry(id: Long): FoodLog? = q.selectLog(userId, id).executeAsOneOrNull()

    /** A new, empty group of the account's log, for what is logged together, with the combo's [name] if any; its id. Inside [writing]. */
    fun newGroup(name: String? = null): Long {
        q.insertLogGroup(userId, name)
        return q.lastInsertedId().executeAsOne()
    }

    /** The entries of the account's group [groupId], in the order they were logged; none when it has no such group. */
    fun groupEntries(groupId: Long): List<FoodLog> = q.selectGroupEntries(userId, groupId).executeAsList()

    /** The names of the account's groups of [date] that have one, by group id. */
    fun groupNamesOn(date: String): Map<Long, String> =
        q.selectGroupNamesOn(userId, date).executeAsList().associate { it.id to it.name!! }

    /** Every food the account logged and still has, newest first, each once, in the amount and unit picked last. */
    fun loggedFoods(): List<SelectLoggedFoods> = q.selectLoggedFoods(userId).executeAsList()

    /** How many entries of the account are of its food [ingredientId]. */
    fun timesLogged(ingredientId: Long): Long = q.countFoodLogged(userId = userId, ingredientId = ingredientId).executeAsOne()

    /** The amount and unit the account logged its food [ingredientId] in last; null when it never did. */
    fun lastOf(ingredientId: Long): SelectLastOfFood? = q.selectLastOfFood(userId = userId, ingredientId = ingredientId).executeAsOneOrNull()

    /** The account's foods logged from [from] to [until] (ISO dates, both included), each with on how many days it was. */
    fun daysLoggedByFood(from: String, until: String): List<SelectDaysLoggedByFood> =
        q.selectDaysLoggedByFood(userId = userId, from = from, until = until).executeAsList()

    /** The kcal of each day of the account's diary that has entries, from [from] to [until] (ISO dates, both included). */
    fun kcalByDay(from: String, until: String): Map<String, Double> =
        q.selectKcalByDay(userId = userId, from = from, until = until).executeAsList().associate { it.date to it.kcal }

    /** The account's entries of foods it still has, from [from] to [until] (ISO dates, both included), oldest first, for [Usual]. */
    fun usualCandidates(from: String, until: String): List<SelectUsualCandidates> =
        q.selectUsualCandidates(userId = userId, from = from, until = until).executeAsList()

    /** How many of the account's entries are in its group [groupId]. */
    fun entriesInGroup(groupId: Long): Long = q.countGroupEntries(userId, groupId).executeAsOne()

    fun deleteGroup(groupId: Long) = q.deleteLogGroup(userId, groupId)

    /** Writes a typed entry: a description and the numbers as far as they were typed, without a food. */
    fun insertTyped(date: String, time: String, groupId: Long, description: String, numbers: Numbers) =
        q.insertLog(userId, date, time, groupId, description, numbers.kcal, numbers.proteinG, numbers.carbsG, numbers.fatG, numbers.fibreG)

    /** Writes a serving of a recipe as a typed entry is written, as a serving of the account's pick [pickId] when it was picked. */
    fun insertServing(date: String, time: String, groupId: Long, description: String, numbers: Numbers, pickId: Long?) =
        q.insertServing(userId, date, time, groupId, description, numbers.kcal, numbers.proteinG, numbers.carbsG, numbers.fatG, numbers.fibreG, pickId)

    /** Writes an entry of the account's food [ingredientId], as picked, with what it counted [pickedAt]. */
    fun insertFood(date: String, time: String, groupId: Long, food: PickedEntry, pickedAt: String) = q.insertLoggedFood(
        userId, date, time, groupId, food.description, food.numbers.kcal, food.numbers.proteinG, food.numbers.carbsG, food.numbers.fatG,
        food.numbers.fibreG, food.ingredientId, food.foodName, food.amount, food.unit, if (food.counted) 1 else 0, pickedAt,
    )

    /** Entry [id] gets the food as picked, with what it counted [pickedAt]; its date, time and group stay. */
    fun updateFood(id: Long, food: PickedEntry, pickedAt: String) = q.updateLoggedFood(
        food.description, food.numbers.kcal, food.numbers.proteinG, food.numbers.carbsG, food.numbers.fatG, food.numbers.fibreG,
        food.ingredientId, food.foodName, food.amount, food.unit, if (food.counted) 1 else 0, pickedAt, userId, id,
    )

    /** Entry [id] typed over: a typed entry from then on, without a food. */
    fun updateText(id: Long, description: String, numbers: Numbers) =
        q.updateLogText(description, numbers.kcal, numbers.proteinG, numbers.carbsG, numbers.fatG, numbers.fibreG, userId, id)

    /** Entry [id] at [time] of its date, in the account's group [groupId]. */
    fun updateTime(id: Long, time: String, groupId: Long) = q.updateLogTime(time, groupId, userId, id)

    fun deleteEntry(id: Long) = q.deleteLog(userId, id)

    /** A copy of the account's entry [id] on [date] at [time] in its group [groupId], picked [pickedAt]; the copy's id. Inside [writing]. */
    fun copyEntry(id: Long, date: String, time: String, groupId: Long, pickedAt: String?): Long {
        q.copyLog(date = date, time = time, groupId = groupId, pickedAt = pickedAt, userId = userId, id = id)
        return q.lastInsertedId().executeAsOne()
    }

    /** Entry [id] on [date] at [time], in the account's group [groupId]; without a time, in none. */
    fun updatePlace(id: Long, date: String, time: String?, groupId: Long?) =
        q.updateLogPlace(date = date, time = time, groupId = groupId, userId = userId, id = id)

    /** Whether the account has the group [id]. */
    fun hasGroup(id: Long): Boolean = q.selectLogGroup(userId, id).executeAsOneOrNull() != null

    /** The name of the account's group [id]; null when it has none, or the account no such group. */
    fun groupName(id: Long): String? = q.selectLogGroup(userId, id).executeAsOneOrNull()?.name

    /** The account's group [id] named [name] brought back; nothing when that id is taken. */
    fun restoreGroup(id: Long, name: String?) = q.restoreLogGroup(id = id, userId = userId, name = name)

    /**
     * [entry], a row of this table removed lately, brought back with its own id as the account's, in the account's group
     * [groupId]; nothing when that id is taken. Its group, food and pick are kept while they are the account's, else none.
     */
    fun restoreEntry(entry: FoodLog, groupId: Long?) = q.restoreLog(
        id = entry.id, userId = userId, date = entry.date, time = entry.time, groupId = groupId, description = entry.description,
        kcal = entry.kcal, proteinG = entry.proteinG, carbsG = entry.carbsG, fatG = entry.fatG, fibreG = entry.fibreG,
        ingredientId = entry.ingredientId, foodName = entry.foodName, amount = entry.amount, unit = entry.unit,
        counted = entry.counted, pickedAt = entry.pickedAt, pickId = entry.pickId,
    )

    /** The account's weighings, oldest first. */
    fun weighings(): List<Weight> = q.selectWeights(userId).executeAsList()

    /** Records a weighing on [date]; one already there that day is replaced. */
    fun upsertWeight(date: String, kg: Double) = q.upsertWeight(userId, date, kg)

    fun deleteWeight(date: String) = q.deleteWeight(userId, date)

    /** The account's combos, by name. */
    fun combos(): List<ComboRow> = q.selectCombos(userId).executeAsList()

    /** The account's combo [id]; null when it has none such. */
    fun combo(id: Long): ComboRow? = q.selectCombo(userId, id).executeAsOneOrNull()

    /** The foods of every combo of the account, each with its food's name now ([SelectComboFoods.currentName]). */
    fun comboFoods(): List<SelectComboFoods> = q.selectComboFoods(userId).executeAsList()

    /** The foods of the account's combo [id] in its order, as [comboFoods] gives them. */
    fun foodsOfCombo(id: Long): List<SelectComboFoods> = q.selectFoodsOfCombo(userId, id, ::SelectComboFoods).executeAsList()

    /** A new combo of the account named [name], without foods; its id. Inside [writing]. */
    fun insertCombo(name: String): Long {
        q.insertCombo(userId, name)
        return q.lastInsertedId().executeAsOne()
    }

    fun renameCombo(id: Long, name: String) = q.renameCombo(name, userId, id)

    /** The account's combo [id] holds [foods] in their order from now on, instead of what it held. */
    fun replaceComboFoods(id: Long, foods: List<ComboFoodRow>) {
        q.deleteComboFoods(userId, id)
        foods.forEachIndexed { position, food ->
            q.insertComboFood(position.toLong(), food.ingredientId, food.name, food.amount, food.unit, userId, id)
        }
    }

    /** Deletes the account's combo [id] with its foods. */
    fun deleteCombo(id: Long) = q.deleteCombo(userId, id)
}

/** A food of a combo as it is stored: the account's food, the name it has, and its amount in one of its units. */
data class ComboFoodRow(val ingredientId: Long, val name: String, val amount: Double, val unit: String)

/** An entry's five numbers, each null when it is not known. */
data class Numbers(val kcal: Double?, val proteinG: Double?, val carbsG: Double?, val fatG: Double?, val fibreG: Double?)

/** A food as an entry keeps it: its line in English, what it counted, and the food, amount and unit as picked. */
data class PickedEntry(
    val description: String,
    val numbers: Numbers,
    val ingredientId: Long,
    val foodName: String,
    val amount: Double?,
    val unit: String?,
    val counted: Boolean,
)
