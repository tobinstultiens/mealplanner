package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.db.SelectChecks
import dev.tobins.mealplanner.server.db.ShoppingExtra
import dev.tobins.mealplanner.server.ingredients.ShoppingKey
import dev.tobins.mealplanner.server.writing
import kotlinx.serialization.json.Json
import java.time.LocalDate

private const val SHOPS_KEY = "shops"
private const val LEAST_SAVING_KEY = "shopsLeastSaving"

/**
 * What the shopping list's rules read and write in the database for one account (`Shopping.sq`): the ticks of a
 * week's list (`shoppingCheck`, dismissed suggestions to stock up and foods to buy though probably at home among them), the account's own items
 * (`shoppingExtra`), the products it takes for its foods (`shoppingProduct`, with what the shared stored products say
 * of them) and the foods it always has at home or always buys (`shoppingAlways`), and which stores the account shops at, with what an extra one must save to be a stop, among its other small settings (`userMeta`, so no table changes for
 * them). Rows in, values out, and no rule of what may change. It is built for the account [userId], so a
 * caller never names one, and every query it runs is of that account only. The rules ([WeekShoppingView], [Ticking],
 * [OwnItems], [ShopChoice], ...) call it and no query.
 */
class ShoppingStore(private val db: Database, private val userId: Long) {
    private val q = db.shoppingQueries

    /**
     * Runs [body] in a transaction that holds the write lock ([writing]); inside another one on this thread it joins
     * that one, so a rule that calls another rule's change still makes one transaction of the two.
     */
    fun <T> writing(body: () -> T): T = db.writing(body)

    /** The ticks of the week starting [start], as stored: their keys are not parsed here. */
    fun checks(start: LocalDate): List<SelectChecks> = q.selectChecks(userId, start.toString()).executeAsList()

    /** Stores a tick of [key] in the week starting [start] with what it remembers; one there already stays as it is. */
    fun insertCheck(start: LocalDate, key: ShoppingKey, name: String?, grams: Double?, pieces: Double?, saving: Double?, savingStore: Store?) {
        q.insertCheck(userId, start.toString(), key.toString(), name, grams, pieces, saving, savingStore?.name)
    }

    /** Deletes the tick of [key] in the week starting [start]; gives how many were deleted, 0 or 1. */
    fun deleteCheck(start: LocalDate, key: ShoppingKey): Long = q.deleteCheck(userId, start.toString(), key.toString()).value

    /** The own items on the list of the week starting [start], in the order they were added. */
    fun ownItemsOf(start: LocalDate): List<ShoppingExtra> = q.selectExtrasForWeek(userId, start.toString()).executeAsList()

    /** Own item [id]; null when the account has none such. */
    fun ownItem(id: Long): ShoppingExtra? = q.selectExtra(userId, id).executeAsOneOrNull()

    /** How many own items are not ticked off in any week. */
    fun countOpenOwnItems(): Long = q.countOpenExtras(userId).executeAsOne()

    /** Writes a new own item named [name], on the lists from the week starting [start] on. */
    fun insertOwnItem(name: String, start: LocalDate) {
        q.insertExtra(userId, name, start.toString())
    }

    /** Ticks own item [id] off in the week starting [start] when it is on that week's list; gives how many changed, 0 or 1. */
    fun tickOwnItem(start: LocalDate, id: Long): Long = q.tickExtra(start.toString(), userId, id).value

    /** Un-ticks own item [id] when it was ticked off in the week starting [start]; gives how many changed, 0 or 1. */
    fun untickOwnItem(start: LocalDate, id: Long): Long = q.untickExtra(userId, id, start.toString()).value

    /** Deletes own item [id]; gives how many were deleted, 0 or 1. */
    fun deleteOwnItem(id: Long): Long = q.deleteExtra(userId, id).value

    /** The products the account chose for its foods, each with what the stored products say of it now. */
    fun chosenProducts(): List<ChosenProductRow> = q.selectChosenProducts(userId).executeAsList().map { row ->
        val stored = row.storedName?.let { name ->
            row.storedValuesAt?.let { at ->
                ProductCopy(
                    name, row.storedPackSize, row.storedPackGrams, row.storedPackMl, row.storedPieces, row.storedPriceEur,
                    priceAt(at, row.storedListedAt), row.storedImageUrl,
                )
            }
        }
        val copy = ProductCopy(row.name, row.packSize, row.packGrams, row.packMl, row.pieces, row.priceEur, row.priceAt, row.imageUrl)
        ChosenProductRow(row.ingredientId, row.store, row.productId, copy, stored, row.storedPromotion)
    }

    /** [store]'s product [productId] as the stored products have it; null when they do not hold it. */
    fun storedProduct(store: String, productId: String): ProductCopy? = q.selectStoredProduct(store, productId).executeAsOneOrNull()?.let {
        ProductCopy(it.name, it.packSize, it.packGrams, it.packMl, it.pieces, it.priceEur, priceAt(it.valuesFetchedAt, it.listedAt), it.imageUrl)
    }

    /** When a stored product's price was written: by the fetch of its values or of the latest list that has it, whichever came later. */
    private fun priceAt(valuesFetchedAt: Long, listedAt: Long?): Long = maxOf(valuesFetchedAt, listedAt ?: valuesFetchedAt)

    /** Keeps [store]'s product [productId], with [copy] of it, for food [ingredientId], in place of one chosen before. */
    fun putChosenProduct(ingredientId: Long, store: String, productId: String, copy: ProductCopy) = with(copy) {
        q.upsertChosenProduct(userId, ingredientId, store, productId, name, packSize, packGrams, packMl, pieces, priceEur, priceAt, imageUrl)
    }

    /** Writes [copy] over the one kept of food [ingredientId]'s product, while that is still [store]'s [productId]. */
    fun updateChosenCopy(ingredientId: Long, store: String, productId: String, copy: ProductCopy) = with(copy) {
        q.updateChosenCopy(name, packSize, packGrams, packMl, pieces, priceEur, priceAt, imageUrl, userId, ingredientId, store, productId)
    }

    /** Clears the product chosen for food [ingredientId]; gives how many were deleted, 0 or 1. */
    fun deleteChosenProduct(ingredientId: Long): Long = q.deleteChosenProduct(userId, ingredientId).value

    /** What the account set for its foods for every week, by ingredient id, as stored (names, not parsed here). */
    fun always(): Map<Long, String> = q.selectAlways(userId).executeAsList().associate { it.ingredientId to it.always }

    /** Keeps [always] for food [ingredientId], in place of what was set before. */
    fun putAlways(ingredientId: Long, always: String) {
        q.upsertAlways(userId, ingredientId, always)
    }

    /** Clears what is set for food [ingredientId]; gives how many were deleted, 0 or 1. */
    fun deleteAlways(ingredientId: Long): Long = q.deleteAlways(userId, ingredientId).value

    /** The names of the stores the account shops at, as stored, those this version does not know among them; null when never chosen. */
    fun shopNames(): List<String>? =
        db.userQueries.selectUserMeta(userId, SHOPS_KEY).executeAsOneOrNull()?.let { Json.decodeFromString<List<String>>(it) }

    /** The account shops at the stores named [names], in their order. */
    fun saveShopNames(names: List<String>) = db.userQueries.upsertUserMeta(userId, SHOPS_KEY, Json.encodeToString(names))

    /** The account has not chosen its stores any more. */
    fun deleteShopNames() = db.userQueries.deleteUserMeta(userId, SHOPS_KEY)

    /** Euros an extra store must save to be a stop, as the account set it; null when it never did. */
    fun leastSaving(): Double? = db.userQueries.selectUserMeta(userId, LEAST_SAVING_KEY).executeAsOneOrNull()?.toDoubleOrNull()

    /** An extra store must save [euros] to be a stop. */
    fun saveLeastSaving(euros: Double) = db.userQueries.upsertUserMeta(userId, LEAST_SAVING_KEY, euros.toString())
}

/** What a row shows of a chosen product, as the stored products have it or as kept with the choice; [priceAt] in epoch seconds. */
data class ProductCopy(
    val name: String,
    val packSize: String?,
    val packGrams: Double?,
    val packMl: Double?,
    val pieces: Long?,
    val priceEur: Double?,
    val priceAt: Long,
    val imageUrl: String?,
)

/**
 * The product chosen for food [ingredientId]: [store]'s [productId], as stored (names, not parsed here), with the [copy]
 * kept of it and what the stored products say of it now ([stored], null when they no longer hold it, and its [promotion]).
 */
class ChosenProductRow(
    val ingredientId: Long,
    val store: String,
    val productId: String,
    val copy: ProductCopy,
    val stored: ProductCopy?,
    val promotion: String?,
)
