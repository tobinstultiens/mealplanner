package dev.tobins.mealplanner.server.ingredients.products

import dev.tobins.mealplanner.api.ComparedProduct
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.PackSize
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.db.SearchedProduct
import dev.tobins.mealplanner.server.writing
import java.time.Instant

/**
 * What [ProductComparisons] reads and writes in the database: the stores' lists of a word and their products with their
 * values (`ProductSearch.sq`, issue 678). Rows in, values out, and no rule. Shared by every account, so it is built
 * once and names none. Times are epoch seconds.
 */
class ProductSearchStore(private val db: Database) {
    private val q = db.productSearchQueries

    /**
     * Runs [body] in a transaction that holds the write lock ([writing]); inside another one on this thread it joins
     * that one.
     */
    fun <T> writing(body: () -> T): T = db.writing(body)

    /** When [store]'s list for [word] was fetched; null when none is stored. */
    fun fetchedAt(store: Store, word: String): Long? = q.selectSearch(store.name, word).executeAsOneOrNull()

    /** The products of [store]'s list for [word], in the store's order. */
    fun listed(store: Store, word: String): List<ComparedProduct> = q.selectListed(store.name, word).executeAsList().map { it.toCompared() }

    /** When the values of those of [store]'s products [ids] that are stored were fetched, by id. */
    fun valuesFetchedAt(store: Store, ids: Collection<String>): Map<String, Long> =
        if (ids.isEmpty()) emptyMap() else q.selectValuesFetchedAt(store.name, ids).executeAsList().associate { it.productId to it.valuesFetchedAt }

    /**
     * [store]'s list for [word] becomes [productIds], in this order, fetched [at]. Its old hits are deleted by name too,
     * not only through the list's cascade: a list deleted where foreign keys are off (the sqlite3 shell) leaves them.
     */
    fun replaceSearch(store: Store, word: String, at: Long, productIds: List<String>) = db.writing {
        q.deleteSearch(store.name, word)
        q.deleteHits(store.name, word)
        q.insertSearch(store.name, word, at)
        productIds.forEachIndexed { position, id -> q.insertHit(store.name, word, position.toLong(), id) }
    }

    /** [listing] with [values] fetched [at], in place of what was stored of it. */
    fun replaceProduct(store: Store, listing: StoreListing, values: ProductValues, at: Long) = db.writing {
        val n = values.per100
        val pieces = values.pieces
        q.replaceProduct(
            store.name, listing.productId, listing.name, listing.brand, listing.packSize, listing.priceEur, listing.promotion, listing.imageUrl,
            values.basis?.name, n.kcal, n.proteinG, n.fatG, n.saturatedFatG, n.carbsG, n.sugarG, n.fibreG, n.sodiumMg,
            pieces.pack?.grams, pieces.pack?.ml, pieces.count?.toLong(), pieces.piece?.grams, pieces.piece?.ml, at, listing.ean,
        )
    }

    /** What [listing] says of a stored product; its values stay. */
    fun updateListing(store: Store, listing: StoreListing) = db.writing {
        q.updateListing(
            name = listing.name, brand = listing.brand, packSize = listing.packSize, priceEur = listing.priceEur,
            promotion = listing.promotion, imageUrl = listing.imageUrl, ean = listing.ean, store = store.name, productId = listing.productId,
        )
    }

    /**
     * Deletes every store's lists fetched before [time], then the hits of no list (those a deletion without foreign
     * keys left), then the products no list has and whose values were fetched before [valuesTime].
     */
    fun deleteSearchesBefore(time: Long, valuesTime: Long) = db.writing {
        q.deleteSearchesBefore(time)
        q.deleteHitsWithoutSearch()
        q.deleteUnlistedProducts(valuesTime)
    }

    /** What the last night's fetch ahead did ([ProductsAhead], issue 690), as it wrote it: counts and times only. Null before the first. */
    fun lastAheadRun(): String? = db.foodQueries.selectMeta(AHEAD_RUN_KEY).executeAsOneOrNull()

    fun setLastAheadRun(text: String) = db.writing { db.foodQueries.upsertMeta(AHEAD_RUN_KEY, text) }

    private fun SearchedProduct.toCompared() = ComparedProduct(
        store = Store.valueOf(store),
        id = productId,
        name = name,
        brand = brand,
        packSize = packSize,
        priceEur = priceEur,
        promotion = promotion,
        imageUrl = imageUrl,
        ean = ean,
        basis = basis?.let(FoodBasis::valueOf),
        per100 = Nutrition(kcal, proteinG, fatG, saturatedFatG, carbsG, sugarG, fibreG, sodiumMg),
        pack = size(packGrams, packMl),
        pieces = pieces?.toInt(),
        piece = size(pieceGrams, pieceMl),
        fetchedAt = Instant.ofEpochSecond(valuesFetchedAt).toString(),
    )

    private fun size(grams: Double?, ml: Double?): PackSize? = if (grams == null && ml == null) null else PackSize(grams, ml)

    private companion object {
        /** The key in the shared `meta` table (`Food.sq`). */
        const val AHEAD_RUN_KEY = "productsAheadRun"
    }
}
