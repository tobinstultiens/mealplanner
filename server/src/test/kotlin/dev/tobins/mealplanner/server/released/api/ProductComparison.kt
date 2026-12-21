// Frozen from v0.1.24 (014f9d1c37f5196c83cd4a401bea6f3fc9e55769) by scripts/freeze-api.sh. Do not edit: freeze again after a release.
package dev.tobins.mealplanner.released.api

import kotlinx.serialization.Serializable

/*
 * Comparing a food's products by their values (issue 678, part of 674): the stores' products for a word, each with its
 * label per 100 g or 100 ml, its price and its pack. The server stores what a store answered and asks it again only
 * when that is older than a set time; nothing it stores belongs to an account. Only a product's verdict (issue 681) and
 * the food it already is (issue 715) are the asking account's own.
 */

/**
 * `GET /api/products/compare?q=`: the products the stores sell under [query], the word as the server keeps it (trimmed,
 * lower case, one space between words), in each store's own order, store by store as [stores] lists them. [stores]
 * says of each store asked when its list was fetched and whether it could be fetched now.
 */
@Serializable
data class ProductComparison(
    val query: String,
    val products: List<ComparedProduct> = emptyList(),
    val stores: List<StoreSearch> = emptyList(),
)

/**
 * One store's part of a [ProductComparison]. [fetchedAt] (an ISO instant) is when the store's list for the word was
 * fetched, null when the server has none. [problem] ([StoreSearchProblem]) is null when the list is the store's of
 * less than the set time; otherwise the store could not be asked now, and the products are those of [fetchedAt], older
 * than the set time, or none when [fetchedAt] is null.
 */
@Serializable
data class StoreSearch(
    /** Null only to an app that does not know the store, a later one (README, "API compatibility"). */
    val store: Store? = null,
    val fetchedAt: String? = null,
    val problem: String? = null,
)

/**
 * Why a store's list was not fetched now, as [StoreSearch.problem] names it. Codes rather than an enum, so that an app
 * that does not know a later one still reads the answer (it says the list could not be fetched).
 */
object StoreSearchProblem {
    /** The store did not answer, or answered in a form that is not understood. */
    const val FAILED = "failed"

    /** The account asked for as many new words this minute as the server fetches for one; try again in a moment. */
    const val TOO_MANY_SEARCHES = "too_many_searches"
}

/**
 * A product a store sells under the word. [id] is the store's own number for it (AH's `webshopId`, Jumbo's sku). [packSize] is the
 * pack as the store writes it (`740 g`, `4 stuks`) and [priceEur] its regular price, without any offer; [promotion]
 * the store's own text of an offer on it, when the store gives one in its list. The values are per 100 g or 100 ml
 * ([basis]) as the label gives them, salt as sodium, each null when the label does not give it or gives it in a form
 * that cannot be read; without a table per 100 g or 100 ml [basis] is null and every value too. [pack] is the net
 * content [priceEur] buys; [pieces] how many pieces it holds and [piece] what one weighs, both null unless the pack says
 * both. [fetchedAt] (an ISO instant) is when the values were fetched, which may be before the list's
 * ([StoreSearch.fetchedAt]): a product another word listed lately is not asked for again. [verdict] is the asking account's
 * own verdict on the product (issue 681), null when it gave none; [ingredientId] the asking account's own food that the
 * product already is (issue 715), null when it has none: the food whose label came from this product (`ah:<id>`,
 * and `jumbo:<sku>` since issue 720: [LabelSource.ofProduct]) or that has the product's barcode ([ean]), never one of the
 * same name alone; of several, the one made first. The stored products hold neither, the server adds both to each answer
 * for the account that asks.
 */
@Serializable
data class ComparedProduct(
    /** Null only to an app that does not know the store, a later one (README, "API compatibility"). */
    val store: Store? = null,
    val id: String,
    val name: String,
    val brand: String? = null,
    val packSize: String? = null,
    val priceEur: Double? = null,
    val promotion: String? = null,
    val imageUrl: String? = null,
    /** The barcode (digits) when the store's list gives it; a later issue saves the product as a food with it. Jumbo gives it, AH's search does not. */
    val ean: String? = null,
    val basis: FoodBasis? = null,
    val per100: Nutrition = Nutrition(null, null, null, null, null, null, null, null),
    val pack: PackSize? = null,
    val pieces: Int? = null,
    val piece: PackSize? = null,
    val fetchedAt: String,
    val verdict: ProductVerdict? = null,
    val ingredientId: Long? = null,
    /**
     * Whether the product's name holds every word of the search (issue 776), as the server reads names (lower case, without
     * accents, in a longer word too, a final "s" may be missing, words under three letters not counted). Decided for each
     * answer and never stored; null from a server that does not say, which an app reads as holding them.
     */
    val namesSearch: Boolean? = null,
)

/**
 * What an account thought of a product it tried (issue 681): "Good", "Fine" or "Not again". The comparison lists a product
 * marked [NOT_AGAIN] last, under "You did not like these", and leaves it out of the ranking.
 */
@Serializable
enum class ProductVerdict { GOOD, FINE, NOT_AGAIN }

/** `PUT /api/products/{store}/{id}/verdict`: the account's verdict on the store's product [id]; `DELETE` there takes it back. */
@Serializable
data class ProductVerdictInput(val verdict: ProductVerdict)
