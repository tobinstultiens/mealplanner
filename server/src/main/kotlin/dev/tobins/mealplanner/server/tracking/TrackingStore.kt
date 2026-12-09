package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.db.FoodLog
import dev.tobins.mealplanner.server.db.Weight
import dev.tobins.mealplanner.server.writing

/**
 * What the food log and the weights read and write in the database for one account: what was eaten (`foodLog`), the
 * groups it was logged in (`foodLogGroup`) and the weighings (`weight`, all `Tracking.sq`). Rows in, rows out, and no
 * rule. It is built for the account [userId], so a caller never names one, and every statement it runs names that
 * account. The rules ([FoodLogging], [Diary], [Weights]) call it and no query.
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

    /** A new, empty group of the account's log, for what is logged together; its id. Inside [writing]. */
    fun newGroup(): Long {
        q.insertLogGroup(userId)
        return q.lastInsertedId().executeAsOne()
    }

    /** How many of the account's entries are in its group [groupId]. */
    fun entriesInGroup(groupId: Long): Long = q.countGroupEntries(userId, groupId).executeAsOne()

    fun deleteGroup(groupId: Long) = q.deleteLogGroup(userId, groupId)

    /** Writes a typed entry: a description and the numbers as far as they were typed, without a food. */
    fun insertTyped(date: String, time: String, groupId: Long, description: String, numbers: Numbers) =
        q.insertLog(userId, date, time, groupId, description, numbers.kcal, numbers.proteinG, numbers.carbsG, numbers.fatG, numbers.fibreG)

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

    /** The account's weighings, oldest first. */
    fun weighings(): List<Weight> = q.selectWeights(userId).executeAsList()

    /** Records a weighing on [date]; one already there that day is replaced. */
    fun upsertWeight(date: String, kg: Double) = q.upsertWeight(userId, date, kg)

    fun deleteWeight(date: String) = q.deleteWeight(userId, date)
}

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
