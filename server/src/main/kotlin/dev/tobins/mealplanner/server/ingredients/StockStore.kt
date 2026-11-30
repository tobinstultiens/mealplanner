package dev.tobins.mealplanner.server.ingredients

import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.db.SelectChecks
import dev.tobins.mealplanner.server.db.SelectStockOfAccount
import dev.tobins.mealplanner.server.db.SelectStockUses
import dev.tobins.mealplanner.server.db.SelectWeekStockUses
import dev.tobins.mealplanner.server.db.Stock
import dev.tobins.mealplanner.server.writing
import java.time.LocalDate

/**
 * What [StockKeeping] reads and writes in the database for one account: the tables of `Pantry.sq` (what is on hand by
 * hand, the stock and what meals took from it), which [IngredientStore] does not read, the ticks of a week's shopping
 * list, and whether an ingredient is the account's. Rows in, values out, and no rule. It is built for the account
 * [userId], so a caller never names one, and every statement it runs names that account: an ingredient of another one
 * changes nothing.
 */
class StockStore(private val db: Database, private val userId: Long) {
    private val pantry = db.pantryQueries

    /**
     * Runs [body] in a transaction that holds the write lock ([writing]); inside another one on this thread it joins
     * that one, so a rule that calls another rule's change still makes one transaction of the two.
     */
    fun <T> writing(body: () -> T): T = db.writing(body)

    /** Whether ingredient [id] is the account's. */
    fun isIngredient(id: Long): Boolean = db.ingredientQueries.selectIngredient(userId, id).executeAsOneOrNull() != null

    /** The pantry's list: the ingredients on hand by hand or in stock (next week's too), in the order they came. */
    fun onHand(): List<Long> = pantry.selectOnHand(userId).executeAsList()

    /** The ingredients on hand by hand. */
    fun onHandByHand(): List<Long> = pantry.selectOnHandByHand(userId).executeAsList()

    /** Ingredient [id] is on hand by hand from [addedAt]; one in stock keeps the place it has in the pantry's list. */
    fun insertOnHand(id: Long, addedAt: String) = pantry.insertOnHand(id, addedAt, userId)

    fun deleteOnHand(id: Long) = pantry.deleteOnHand(id, userId)

    /** Every entry of the account's stock, with the week it counts from and the grams left of it. */
    fun entries(): List<SelectStockOfAccount> = pantry.selectStockOfAccount(userId).executeAsList()

    /** The entries of the stock of ingredients [ids] that count from [week] or before, oldest first. */
    fun entriesFor(week: LocalDate, ids: Collection<Long>): List<Stock> = pantry.selectStock(userId, week.toString(), ids).executeAsList()

    /**
     * A new entry of the stock; one of the same ingredient, week and source there already stays as it is, and an
     * ingredient on hand by hand gets none.
     */
    fun insertEntry(id: Long, fromWeek: String, source: String, addedAt: String, grams: Double?) =
        pantry.insertStock(fromWeek, source, addedAt, grams, id, userId)

    /** Adds [grams] to the entry of ingredient [id], [fromWeek] and [source]; gives the number of entries changed (0 or 1). */
    fun addToEntry(id: Long, fromWeek: String, source: String, grams: Double?): Long =
        pantry.addToStock(grams, id, fromWeek, source, userId).value

    fun setEntryGrams(id: Long, fromWeek: String, source: String, grams: Double) = pantry.setStockGrams(grams, id, fromWeek, source, userId)

    fun deleteEntry(id: Long, fromWeek: String, source: String) = pantry.deleteStock(id, fromWeek, source, userId)

    /** Every entry of ingredient [id]'s stock goes. */
    fun deleteEntriesOf(id: Long) = pantry.deleteStockOf(id, userId)

    /** What [meal] took from the stock, each from the entry it came from. */
    fun uses(meal: MealRef): List<SelectStockUses> =
        pantry.selectStockUses(userId, meal.week.toString(), meal.day.toLong(), meal.slot.name, meal.role).executeAsList()

    /** What the meals of the week starting [week] took from the stock, each under its meal. */
    fun usesIn(week: LocalDate): List<SelectWeekStockUses> = pantry.selectWeekStockUses(userId, week.toString()).executeAsList()

    /** Keeps under [meal] that it took [grams] of ingredient [id] from the entry of [fromWeek], [source] and [addedAt]. */
    fun insertUse(meal: MealRef, id: Long, fromWeek: String, source: String, addedAt: String, grams: Double?) = pantry.insertStockUse(
        userId, meal.week.toString(), meal.day.toLong(), meal.slot.name, meal.role, id, fromWeek, source, addedAt, grams,
    )

    /** What [meal] took from the stock is forgotten. */
    fun deleteUses(meal: MealRef) = pantry.deleteStockUses(userId, meal.week.toString(), meal.day.toLong(), meal.slot.name, meal.role)

    /** What [meal] took of ingredient [id] is forgotten. */
    fun deleteUsesOf(meal: MealRef, id: Long) =
        pantry.deleteStockUsesOfMeal(userId, meal.week.toString(), meal.day.toLong(), meal.slot.name, meal.role, id)

    /** What meals took of ingredient [id] from its entry of [fromWeek] and [source] is forgotten. */
    fun deleteUsesFrom(id: Long, fromWeek: String, source: String) = pantry.deleteStockUsesFrom(userId, id, fromWeek, source)

    /** What any meal took of ingredient [id] is forgotten. */
    fun deleteAllUsesOf(id: Long) = pantry.deleteStockUsesOf(userId, id)

    /** The ticks of the shopping list of the week starting [week]. */
    fun ticks(week: LocalDate): List<SelectChecks> = db.shoppingQueries.selectChecks(userId, week.toString()).executeAsList()
}
