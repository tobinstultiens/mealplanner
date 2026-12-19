package dev.tobins.mealplanner.server.ingredients.products

import dev.tobins.mealplanner.api.ComparedProduct
import dev.tobins.mealplanner.api.FoundProduct
import dev.tobins.mealplanner.api.LabelSource
import dev.tobins.mealplanner.api.LookupProblem
import dev.tobins.mealplanner.api.ProductScan
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.StoreSearch
import dev.tobins.mealplanner.api.StoreSearchProblem
import dev.tobins.mealplanner.server.recipes.links.AttemptLimit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import org.slf4j.LoggerFactory
import java.time.Duration
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException

/**
 * What a barcode scanned in the shop is (issue 708): the stores' products that have it, in the comparison's form, and the
 * word that finds products like it ([likeWord]). Looked for in this order, store by store: what is stored
 * ([ProductSearchStore], the comparison's own table, for every account) while its values are younger than
 * [valuesFreshFor]; else the store, AH and Jumbo side by side, each call in the store's turn as a person's ([BarcodeSource]).
 * Only when no store has the barcode is Open Food Facts asked, through [finder], where the server has a contact for it;
 * its product has no store and is not stored.
 *
 * What a store answered is stored as the comparison stores a product, so that a second scan costs no call and a later word
 * lists the same product without a call for its values. That a store does not have a barcode is remembered for
 * [NOT_KNOWN_FOR] as a list of no products in `productSearch` under the word `barcode  <digits>` (two spaces, which
 * [ProductComparisons.wordOf] never leaves in a word), so that no schema is added; the comparison's clean-up removes it
 * with its other old lists. A store that fails is remembered as nothing and asked again.
 *
 * A scan that has to ask a store counts against the account: at most [SCANS_PER_MINUTE] a minute; beyond that the stores
 * are not asked and say [StoreSearchProblem.TOO_MANY_SEARCHES], and what is stored still answers. The calls run in
 * [scope], the server's, so that a person who stops waiting does not lose what was fetched.
 *
 * The label lookup of a barcode finds Jumbo's product here too ([jumboProduct], issue 747), stored, asked and counted as
 * a scan's, so that what the scan in the shop finds a food's form finds as well.
 */
class ProductScans(
    private val store: ProductSearchStore,
    private val sources: List<BarcodeSource>,
    private val finder: ProductFinder,
    private val valuesFreshFor: Duration,
    private val scope: CoroutineScope,
    private val now: () -> Instant = Instant::now,
) {
    private val log = LoggerFactory.getLogger(ProductScans::class.java)
    private val limit = AttemptLimit(SCANS_PER_MINUTE, Duration.ofMinutes(1))

    /** What one store said of the barcode. */
    private sealed interface Said {
        data class Has(val product: ComparedProduct) : Said

        /** The store does not have it; [at] is when it said so (epoch seconds). */
        data class Hasnt(val at: Long) : Said

        data object Failed : Said

        data object Limited : Said
    }

    /** The scan of [code] (8, 12, 13 or 14 digits, else an [IllegalArgumentException], a 400, before anything is asked) for [accountId]. */
    suspend fun scan(accountId: Long, code: String?): ProductScan {
        val barcode = barcodeOf(code)
        val at = now()
        val said = said(accountId, barcode, sources, at)
        val limited = Said.Limited in said.values

        // The product with values first, as the comparison's ranking would want it; each store's order otherwise.
        val products = sources.mapNotNull { (said[it.store] as? Said.Has)?.product }.sortedBy { it.basis == null }
            .ifEmpty { if (limited) emptyList() else listOfNotNull(openFoodFacts(barcode, at)) }
        return ProductScan(
            barcode = barcode,
            products = products,
            word = products.firstOrNull()?.let { likeWord(it.name, it.brand.orEmpty()) }?.ifBlank { null },
            stores = sources.map { source ->
                when (val answer = said.getValue(source.store)) {
                    is Said.Has -> StoreSearch(source.store, answer.product.fetchedAt)
                    is Said.Hasnt -> StoreSearch(source.store, Instant.ofEpochSecond(answer.at).toString())
                    Said.Failed -> StoreSearch(source.store, problem = StoreSearchProblem.FAILED)
                    Said.Limited -> StoreSearch(source.store, problem = StoreSearchProblem.TOO_MANY_SEARCHES)
                }
            },
        )
    }

    /**
     * Jumbo's product of [barcode] (as [ProductFinder.barcodeOf] gives it) for the label lookup of [accountId] (issue 747),
     * found as a scan finds it, so that Jumbo is asked no more often than the scan asks it: what is stored, else Jumbo,
     * counting one of the account's scans. With it the problem that kept Jumbo from answering, if any. Neither when the
     * server does not ask Jumbo, or [barcode] is one a scan refuses (9 to 11 digits): the scan in the shop would not find it.
     */
    suspend fun jumboProduct(accountId: Long, barcode: String): Pair<FoundProduct?, String?> {
        val jumbo = sources.filter { it.store == Store.JUMBO }
        if (jumbo.isEmpty() || barcode.length !in LENGTHS) return null to null
        return when (val answer = said(accountId, barcode, jumbo, now()).getValue(Store.JUMBO)) {
            is Said.Has -> answer.product.found() to null
            is Said.Hasnt -> null to null
            Said.Failed -> null to LookupProblem.JUMBO_FAILED
            Said.Limited -> null to LookupProblem.JUMBO_BUSY
        }
    }

    /**
     * What each of [asked] says of [barcode]: what is stored, else the store itself, the stores side by side. Asking any store
     * takes one of [accountId]'s scans of the minute; when it has none left, every store not stored is [Said.Limited].
     */
    private suspend fun said(accountId: Long, barcode: String, asked: List<BarcodeSource>, at: Instant): Map<Store, Said> {
        val said = mutableMapOf<Store, Said>()
        for (source in asked) remembered(source.store, barcode, at)?.let { said[source.store] = it }
        val toAsk = asked.filter { it.store !in said }
        if (toAsk.isNotEmpty() && !take(accountId, at)) toAsk.forEach { said[it.store] = Said.Limited }
        else toAsk.map { it to scope.async { ask(it, barcode) } }.forEach { (source, answer) -> said[source.store] = answer.await() }
        return said
    }

    /** What is stored of [barcode] at [shop] and young enough: its product, else that the store does not have it; null when nothing is. */
    private fun remembered(shop: Store, barcode: String, at: Instant): Said? {
        store.withEan(barcode, (at - valuesFreshFor).epochSecond).firstOrNull { it.store == shop }?.let { return Said.Has(it) }
        return store.fetchedAt(shop, notKnownKey(barcode))?.takeIf { it > (at - NOT_KNOWN_FOR).epochSecond }?.let { Said.Hasnt(it) }
    }

    /** Takes one of the account's scans of the minute; false when it has used them all. */
    private fun take(accountId: Long, at: Instant): Boolean = synchronized(limit) {
        val key = accountId.toString()
        (limit.wait(key, at) == null).also { if (it) limit.take(key, at) }
    }

    /** Asks [source] and stores its answer; a store that fails or takes too long is [Said.Failed], which is logged. */
    private suspend fun ask(source: BarcodeSource, barcode: String): Said = try {
        withTimeoutOrNull(ProductComparisons.FETCH_LIMIT.toMillis()) { fetched(source, barcode) }
            ?: Said.Failed.also { log.warn("${source.store}'s product of a barcode took longer than ${ProductComparisons.FETCH_LIMIT}") }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.warn("${source.store}'s product of a barcode failed: ${e.message}")
        Said.Failed
    }

    /**
     * The store's listing of [barcode], with its values unless they are stored and young (the values call of AH is made
     * only for a product that has none), stored in one transaction as the comparison stores a product.
     */
    private suspend fun fetched(source: BarcodeSource, barcode: String): Said {
        val listing = source.listing(barcode)
        if (listing == null) {
            val at = now().epochSecond
            store.replaceSearch(source.store, notKnownKey(barcode), at, emptyList())
            return Said.Hasnt(at)
        }
        val kept = store.valuesFetchedAt(source.store, listOf(listing.productId))[listing.productId]
        val values = listing.values ?: if (kept != null && kept > (now() - valuesFreshFor).epochSecond) null else source.values(listing)
        val at = now().epochSecond
        store.writing {
            if (values == null) store.updateListing(source.store, listing) else store.replaceProduct(source.store, listing, values, at)
        }
        return Said.Has(checkNotNull(store.product(source.store, listing.productId)) { "A product just stored is not there" })
    }

    /** Open Food Facts' product of [barcode] in the comparison's form, without a store; null when it has none or the server does not ask it. */
    private suspend fun openFoodFacts(barcode: String, at: Instant): ComparedProduct? {
        if (!finder.asksOpenFoodFacts) return null
        val product = finder.openFoodFactsProduct(barcode) ?: return null
        return ComparedProduct(
            id = barcode,
            name = product.name,
            brand = product.brand,
            ean = barcode,
            basis = product.basis,
            per100 = product.per100,
            pack = product.pack,
            fetchedAt = at.toString(),
        )
    }

    /**
     * [this] store's product as the label lookup gives one ([FoundProduct]), its source the one a food saved from it keeps
     * ([LabelSource.ofProduct]) and its pack and pieces the ones a comparison's product is saved with (issue 755); null when
     * its id is not of its store's form.
     */
    private fun ComparedProduct.found(): FoundProduct? {
        val source = LabelSource.ofProduct(store, id) ?: return null
        return FoundProduct(source.toString(), name, brand, basis, per100, pack = pack, pieces = pieces, piece = piece)
    }

    companion object {
        /** The scans one account may have the stores asked for in a minute: one costs AH two calls and Jumbo one. */
        const val SCANS_PER_MINUTE = 10

        /** How long a store's "not known" is remembered: a day, as a product the store adds later is found the next day. */
        val NOT_KNOWN_FOR: Duration = Duration.ofDays(1)

        private val LENGTHS = setOf(8, 12, 13, 14)

        /** A barcode as scanned: 8, 12, 13 or 14 digits, as [ProductFinder.barcodeOf] gives them (the 13-digit EAN of a UPC-A or a 14-digit code). */
        fun barcodeOf(text: String?): String {
            require(text != null && text.length in LENGTHS && text.isDigits()) { "A barcode is 8, 12, 13 or 14 digits" }
            return ProductFinder.barcodeOf(text)
        }

        private fun notKnownKey(barcode: String) = "barcode  $barcode"
    }
}
