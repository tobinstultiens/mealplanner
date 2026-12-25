// Frozen from v0.1.25 (d935253e78bc372ae12d850bf63e449efd7f370b) by scripts/freeze-api.sh. Do not edit: freeze again after a release.
package dev.tobins.mealplanner.released.api

import kotlinx.serialization.Serializable

/**
 * `GET /api/products/scan?barcode=` (issue 708, part of 674): what a barcode scanned in the shop is, and the word that finds
 * products like it. [barcode] is the digits as the server keeps them (a 12-digit UPC-A with a leading 0, a 14-digit code
 * without its leading 0: the 13-digit EAN). [products] are the stores' products that have it, in the comparison's form
 * ([ComparedProduct], with the asking account's verdict and own food, and the barcode as [ComparedProduct.ean]): the one
 * with values first, and when the stores have none, Open Food Facts' (with no [ComparedProduct.store]) where the server has
 * a contact for it. [word] is what a search for products like the first one is made with
 * (`GET /api/products/compare?q=`); null when nothing is known of the barcode. [stores] says of each store whether it answered, as a comparison's does
 * ([StoreSearch.problem], [StoreSearchProblem]): [StoreSearch.fetchedAt] is when the store's answer was fetched, which
 * for a store that does not have the barcode is when it said so. A barcode nobody knows is not a failure: no products,
 * no word, no problem.
 */
@Serializable
data class ProductScan(
    val barcode: String,
    val products: List<ComparedProduct> = emptyList(),
    val word: String? = null,
    val stores: List<StoreSearch> = emptyList(),
)
