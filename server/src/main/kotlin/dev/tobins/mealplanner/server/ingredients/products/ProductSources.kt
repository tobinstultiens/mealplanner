package dev.tobins.mealplanner.server.ingredients.products

import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.Store
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import kotlin.time.TimeSource
import kotlin.time.toKotlinDuration

/**
 * A store's products for a word, for the comparison (issue 678): its search, and the values of a product its search
 * does not give them with. Each function is one call to the store and throws when the store does not answer or answers
 * in a form that is not understood. Only the word reaches the store.
 */
interface ProductSource {
    val store: Store

    /** How long [ProductComparisons] waits after one call to the store before it makes the next. */
    val pause: Duration

    /** The products the store lists for [word], in its order: its first page only. */
    suspend fun list(word: String): List<StoreListing>

    /** The values of [listing], which the store's list gave without them ([StoreListing.values] null). */
    suspend fun values(listing: StoreListing): ProductValues
}

/**
 * A product as a store's search lists it. [productId] is the store's number for what [priceEur] buys; [valuesId] the
 * number its values are asked by, which for a multi-pack sold as one ([packOf] items) is one item's. [imageUrl] is
 * checked already; [ean] is the barcode as the store lists it, digits only, null where it gives none ([dev.tobins.mealplanner.server.prices.offers.StoreImages]). [values] are there when the search gives
 * them with the product, and null when they take a call of their own ([ProductSource.values]).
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
)

/** A product's table per 100 g or 100 ml ([basis] null and no values without one) and its pack with its pieces. */
data class ProductValues(val basis: FoodBasis?, val per100: Nutrition, val pieces: Pieces) {
    companion object {
        /** A product the store gives no table for, nor a pack that reads. */
        val NONE = ProductValues(null, Nutrition(null, null, null, null, null, null, null, null), Pieces(pack = null))
    }
}

/**
 * One store's turn in the comparison: one word fetched at a time ([word]), and within it one call at a time ([call]),
 * each at least [pause] after the end of the one before, of whichever word.
 */
class StoreTurn(private val pause: Duration) {
    private val words = Mutex()

    @Volatile
    private var lastCall: TimeSource.Monotonic.ValueTimeMark? = null

    suspend fun <T> word(fetch: suspend () -> T): T = words.withLock { fetch() }

    /** Makes one call to the store; only within [word], whose lock keeps two calls apart. */
    suspend fun <T> call(ask: suspend () -> T): T {
        lastCall?.let { delay(pause.toKotlinDuration() - it.elapsedNow()) }
        try {
            return ask()
        } finally {
            lastCall = TimeSource.Monotonic.markNow()
        }
    }
}
