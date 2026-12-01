package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.db.FoodLog
import dev.tobins.mealplanner.server.db.Weight
import dev.tobins.mealplanner.server.writing

/**
 * What the food log and the weights read and write in the database for one account: the food eaten outside the plan
 * (`foodLog`) and the weighings (`weight`, both `Tracking.sq`). Rows in, rows out, and no rule. It is built for the
 * account [userId], so a caller never names one, and every statement it runs names that account. The rules
 * ([FoodLogging], [Weights]) call it and no query.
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

    /** Writes a typed entry: a description and rough numbers, without a food. */
    fun insertTyped(date: String, description: String, kcal: Double, proteinG: Double) =
        q.insertLog(userId, date, description, kcal, proteinG)

    /** Writes an entry of the account's food [ingredientId], as picked, with what it counted [pickedAt]. */
    fun insertFood(
        date: String,
        description: String,
        kcal: Double,
        proteinG: Double,
        fibreG: Double,
        ingredientId: Long,
        foodName: String,
        amount: Double?,
        unit: String?,
        counted: Boolean,
        pickedAt: String,
    ) = q.insertLoggedFood(userId, date, description, kcal, proteinG, fibreG, ingredientId, foodName, amount, unit, if (counted) 1 else 0, pickedAt)

    /** Entry [id] gets the food [ingredientId] as picked, with what it counted [pickedAt]; its date stays. */
    fun updateFood(
        id: Long,
        description: String,
        kcal: Double,
        proteinG: Double,
        fibreG: Double,
        ingredientId: Long,
        foodName: String,
        amount: Double?,
        unit: String?,
        counted: Boolean,
        pickedAt: String,
    ) = q.updateLoggedFood(description, kcal, proteinG, fibreG, ingredientId, foodName, amount, unit, if (counted) 1 else 0, pickedAt, userId, id)

    /** Entry [id] typed over: a typed entry from then on, without a food. */
    fun updateText(id: Long, description: String, kcal: Double, proteinG: Double) = q.updateLogText(description, kcal, proteinG, userId, id)

    fun deleteEntry(id: Long) = q.deleteLog(userId, id)

    /** The account's weighings, oldest first. */
    fun weighings(): List<Weight> = q.selectWeights(userId).executeAsList()

    /** Records a weighing on [date]; one already there that day is replaced. */
    fun upsertWeight(date: String, kg: Double) = q.upsertWeight(userId, date, kg)

    fun deleteWeight(date: String) = q.deleteWeight(userId, date)
}
