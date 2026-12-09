package dev.tobins.mealplanner.server.recipes

import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.db.SelectWeekPick
import dev.tobins.mealplanner.server.db.SelectWeekPicks
import dev.tobins.mealplanner.server.writing
import java.time.LocalDate

/**
 * What [Picks] reads and writes in the database for one account: the recipes picked for a week (`weekPick`, `WeekPick.sq`),
 * each with the servings of it the log has eaten. Rows in, rows out, and no rule. It is built for the account [userId], so
 * a caller never names one, and every statement it runs names that account.
 */
class PickStore(private val db: Database, private val userId: Long) {
    private val q = db.weekPickQueries

    /** Runs [body] in a transaction that holds the write lock ([writing]); inside another one on this thread it joins that one. */
    fun <T> writing(body: () -> T): T = db.writing(body)

    /** The account's picks of the week starting [weekStart], in the order they were made, each with its recipe's title and the servings eaten. */
    fun week(weekStart: LocalDate): List<SelectWeekPicks> = q.selectWeekPicks(userId, weekStart.toString()).executeAsList()

    /** The account's pick [id] with the servings eaten; null when it has none such. */
    fun pick(id: Long): SelectWeekPick? = q.selectWeekPick(userId, id).executeAsOneOrNull()

    /** The id of the account's pick of recipe [recipeId] in the week starting [weekStart]; null when it is not picked. */
    fun pickOf(weekStart: LocalDate, recipeId: Long): Long? = q.selectWeekPickOf(userId, weekStart.toString(), recipeId).executeAsOneOrNull()

    fun insert(weekStart: LocalDate, recipeId: Long, servings: Int) = q.insertWeekPick(userId, weekStart.toString(), recipeId, servings.toLong())

    fun setServings(id: Long, servings: Int) = q.updateWeekPickServings(servings.toLong(), userId, id)

    /** Deletes the account's pick [id]; the log's servings of it stay, pointing at none. */
    fun delete(id: Long) = q.deleteWeekPick(userId, id)
}
