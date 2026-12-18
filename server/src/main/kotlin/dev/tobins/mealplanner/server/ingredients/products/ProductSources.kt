package dev.tobins.mealplanner.server.ingredients.products

import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.Store

/**
 * A store's products for a word, for the comparison (issue 678): its search, and the values of a product its search
 * does not give them with. Each function is one call to the store, in the store's turn with every other call the server
 * makes to it ([dev.tobins.mealplanner.server.prices.offers.StoreTurn]), and throws when the store does not answer or
 * answers in a form that is not understood. Only the word reaches the store.
 */
interface ProductSource {
    val store: Store

    /** The products the store lists for [word], in its order: its first page only. */
    suspend fun list(word: String): List<StoreListing>

    /** The values of [listing], which the store's list gave without them ([StoreListing.values] null). */
    suspend fun values(listing: StoreListing): ProductValues
}

/**
 * A [ProductSource] that also tells which product a barcode belongs to (issue 708, the scan in the shop): one call, in
 * the store's turn like every other, and it throws when the store does not answer.
 */
interface BarcodeSource : ProductSource {
    /** The product of [barcode] (digits, as [ProductFinder.barcodeOf] gives them) as the store lists it with [StoreListing.ean] set to it; null when the store has none. */
    suspend fun listing(barcode: String): StoreListing?
}

/**
 * A product as a store's search lists it. [productId] is the store's number for what [priceEur] buys; [valuesId] the
 * number its values are asked by, which for a multi-pack sold as one ([packOf] items) is one item's. [imageUrl] is
 * checked already; [ean] is the barcode as the store lists it, digits only, null where it gives none ([dev.tobins.mealplanner.server.prices.offers.StoreImages]). [values] are there when the search gives
 * them with the product, and null when they take a call of their own ([ProductSource.values]). [shelf] is the store's own
 * path of shelves the product is filed under, root first, as the store names them (AH: its main and sub category; Jumbo:
 * its category path), empty when the store gives none; the comparison leaves products of another kind out by it
 * ([sameKind], issue 744).
 */
data class StoreListing(
    val productId: String,
    val name: String,
    val brand: String? = null,
    val packSize: String? = null,
    val priceEur: Double? = null,
    val promotion: String? = null,
    val imageUrl: String? = null,
    val ean: String? = null,
    val valuesId: String = productId,
    val packOf: Int? = null,
    val values: ProductValues? = null,
    val shelf: List<String> = emptyList(),
)

/** A product's table per 100 g or 100 ml ([basis] null and no values without one) and its pack with its pieces. */
data class ProductValues(val basis: FoodBasis?, val per100: Nutrition, val pieces: Pieces) {
    companion object {
        /** A product the store gives no table for, nor a pack that reads. */
        val NONE = ProductValues(null, Nutrition(null, null, null, null, null, null, null, null), Pieces(pack = null))
    }
}
