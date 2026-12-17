package dev.tobins.mealplanner.server.ingredients.products

import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.db.SelectVerdicts
import dev.tobins.mealplanner.server.writing

/**
 * What [ProductVerdicts] reads and writes in the database for one account: its verdicts on the compared products
 * (`ProductVerdict.sq`). Rows in, rows out, and no rule. Built for the account [userId], so a caller never names one, and
 * every statement it runs names that account; the shared products ([ProductSearchStore]) are not touched.
 */
class ProductVerdictStore(private val db: Database, private val userId: Long) {
    private val q = db.productVerdictQueries

    /** Every verdict of the account: a person gives few, so they are read whole and matched to the products listed. */
    fun verdicts(): List<SelectVerdicts> = q.selectVerdicts(userId).executeAsList()

    fun put(store: String, productId: String, verdict: String) = db.writing { q.upsertVerdict(userId, store, productId, verdict) }

    fun delete(store: String, productId: String) = db.writing { q.deleteVerdict(userId, store, productId) }
}
