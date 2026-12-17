package dev.tobins.mealplanner.server.ingredients.products

import dev.tobins.mealplanner.api.ComparedProduct
import dev.tobins.mealplanner.api.ProductComparison
import dev.tobins.mealplanner.api.ProductVerdict
import dev.tobins.mealplanner.api.Store

/**
 * One account's verdicts on the stores' products it compared (issue 681): "Good", "Fine" or "Not again", kept by store and
 * the store's own number for the product, so that every later comparison and every device of the account shows them. The
 * comparison itself is shared and stored for every account ([ProductComparisons]); the verdicts are added to its answer
 * here, for the account asking, and never stored with it. A verdict may name a product no list has (any more): it is kept,
 * and shows when the product is listed again.
 */
class ProductVerdicts(private val stored: ProductVerdictStore) {
    /** [comparison] with the account's verdict on each of its products. */
    fun marked(comparison: ProductComparison): ProductComparison = comparison.copy(products = markedProducts(comparison.products))

    /** [products] with the account's verdict on each (a scan's, issue 708, the same as a comparison's). */
    fun markedProducts(products: List<ComparedProduct>): List<ComparedProduct> {
        val verdicts = stored.verdicts().mapNotNull { row ->
            // A verdict a later server wrote, which this one does not know, counts as none.
            val verdict = ProductVerdict.entries.firstOrNull { it.name == row.verdict } ?: return@mapNotNull null
            (row.store to row.productId) to verdict
        }.toMap()
        return products.map { it.copy(verdict = verdicts[it.store?.name to it.id]) }
    }

    /** Keeps [verdict] on [store]'s product [productId], in place of one given before. */
    fun give(store: Store, productId: String, verdict: ProductVerdict) = stored.put(store.name, idOf(productId), verdict.name)

    /** Takes the verdict on [store]'s product [productId] back; one the account did not give changes nothing. */
    fun takeBack(store: Store, productId: String) = stored.delete(store.name, idOf(productId))

    /** The store's number for a product, trimmed; an empty or overlong one is an [IllegalArgumentException] (a 400). */
    private fun idOf(productId: String): String = productId.trim().also {
        require(it.isNotEmpty()) { "A product's number is empty" }
        require(it.length <= MAX_ID) { "A product's number is at most $MAX_ID characters" }
    }

    companion object {
        /** The longest product number taken: AH's are digits, Jumbo's some ten letters and digits. */
        const val MAX_ID = 64
    }
}
