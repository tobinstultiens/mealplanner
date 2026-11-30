package dev.tobins.mealplanner.server.prices

import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.db.SelectExclusions
import dev.tobins.mealplanner.server.writing

/**
 * What [ExcludedOffers] reads and writes in the database for one account: the offers it said are not one of its
 * ingredients (`OfferExclusion.sq`). Rows in, rows out, and no rule. Unlike [PriceStore] it is built for the account
 * [userId], so a caller never names one, and every statement it runs names that account.
 */
class OfferExclusionStore(private val db: Database, private val userId: Long) {
    private val q = db.offerExclusionQueries

    /**
     * Runs [body] in a transaction that holds the write lock ([writing]); inside another one on this thread it joins
     * that one.
     */
    fun <T> writing(body: () -> T): T = db.writing(body)

    /** The account's exclusions with their ingredient's name, the latest first. */
    fun exclusions(): List<SelectExclusions> = q.selectExclusions(userId).executeAsList()

    /** Remembers an exclusion; one the account has already keeps its first title and time. */
    fun insert(store: String, titleKey: String, ingredientId: Long, title: String, excludedAt: String) =
        q.insertExclusion(userId, store, titleKey, ingredientId, title, excludedAt)

    fun delete(store: String, titleKey: String, ingredientId: Long) = q.deleteExclusion(userId, store, titleKey, ingredientId)
}
