package dev.tobins.mealplanner.server.prices

import dev.tobins.mealplanner.server.db.CountOffers
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.db.IngredientAlias
import dev.tobins.mealplanner.server.db.IngredientPrice
import dev.tobins.mealplanner.server.db.Offer
import dev.tobins.mealplanner.server.db.OfferHistory
import dev.tobins.mealplanner.server.db.OfferRecording
import dev.tobins.mealplanner.server.db.OfferSource
import dev.tobins.mealplanner.server.db.RegularPriceHistory
import dev.tobins.mealplanner.server.writing
import dev.tobins.mealplanner.server.db.Ingredient as IngredientRow

/**
 * What the shared prices read and write in the database ([WeeklyOffers], [PriceLookup], [IngredientPrices],
 * [PriceHistory]): the stores' offers and when each was fetched (`Offer.sq`), the regular prices and when they were last
 * looked up (`Price.sq`), and the price history (`PriceHistory.sq`); and, to match offers and products to names, every
 * account's ingredient names and aliases. Rows in, rows out, and no rule. None of it is an account's, so it is built
 * once for the server and names none; what one account said is not its ingredient is [OfferExclusionStore]'s.
 */
class PriceStore(private val db: Database) {
    private val offers = db.offerQueries
    private val prices = db.priceQueries
    private val history = db.priceHistoryQueries

    /**
     * Runs [body] in a transaction that holds the write lock ([writing]); inside another one on this thread it joins
     * that one.
     */
    fun <T> writing(body: () -> T): T = db.writing(body)

    /**
     * Runs [body] in one transaction without the write lock, for reads only: what it reads is one snapshot, so that a
     * refresh that records in between is not seen in half of it.
     */
    fun <T> reading(body: () -> T): T = db.transactionWithResult { body() }

    /** Every account's ingredients, by id: the names offers and products are matched by, never shown to an account. */
    fun everyIngredient(): List<IngredientRow> = db.ingredientQueries.selectEveryIngredient().executeAsList()

    /** Every account's aliases of its ingredients. */
    fun everyAlias(): List<IngredientAlias> = db.ingredientQueries.selectEveryAlias().executeAsList()

    // The stores' offers.

    /** The offers valid on at least one day from [from] to [until] (ISO dates), by store and title. */
    fun offersOverlapping(from: String, until: String): List<Offer> = offers.selectOffersOverlapping(until = until, from = from).executeAsList()

    /** The offers valid on [date] (an ISO date), by store and title. */
    fun offersValidOn(date: String): List<Offer> = offers.selectOffersValidOn(date).executeAsList()

    /** How many offers each store has stored. */
    fun offerCounts(): List<CountOffers> = offers.countOffers().executeAsList()

    /** When each store's offers were last fetched, and the error of its last failed fetch. */
    fun sources(): List<OfferSource> = offers.selectSources().executeAsList()

    fun deleteOffers(store: String) = offers.deleteOffers(store)

    fun insertOffer(
        store: String,
        title: String,
        deal: String?,
        price: Double?,
        originalPrice: Double?,
        packSize: String?,
        category: String?,
        validFrom: String,
        validUntil: String,
        url: String?,
        imageUrl: String?,
    ) = offers.insertOffer(store, title, deal, price, originalPrice, packSize, category, validFrom, validUntil, url, imageUrl)

    /** Gives [store] a row for [recordSuccess] and [recordFailure] to change, if it has none yet. */
    fun ensureSource(store: String) = offers.ensureSource(store)

    fun recordSuccess(fetchedAt: String, store: String) = offers.recordSuccess(fetchedAt, store)

    fun recordFailure(error: String, store: String) = offers.recordFailure(error, store)

    // The regular prices.

    /** The regular price of every ingredient name, by name. */
    fun prices(): List<IngredientPrice> = prices.selectPrices().executeAsList()

    /** Stores the price of the ingredient [name], in place of the one it had. */
    fun upsertPrice(
        name: String,
        store: String,
        product: String,
        packSize: String?,
        packPrice: Double?,
        eurosPerKg: Double,
        fetchedAt: String,
        category: String?,
        subCategory: String?,
        imageUrl: String?,
    ) = prices.upsertPrice(name, store, product, packSize, packPrice, eurosPerKg, fetchedAt, category, subCategory, imageUrl)

    fun deletePrice(name: String) = prices.deletePrice(name)

    /** When the last complete lookup of the regular prices ran, as stored; null before the first. */
    fun pricesFetchedAt(): String? = db.foodQueries.selectMeta(PRICES_FETCHED_KEY).executeAsOneOrNull()

    fun setPricesFetchedAt(at: String) = db.foodQueries.upsertMeta(PRICES_FETCHED_KEY, at)

    // The price history; the instants are as it stores them (PriceHistory.seen).

    /** When [store]'s offers were last recorded, or null before the first recording. */
    fun lastOfferRecording(store: String): String? = history.lastOfferRecording(store).executeAsOne().lastSeen

    /** [store]'s periods that the recording at [lastSeen] saw. */
    fun openOffers(store: String, lastSeen: String): List<OfferHistory> = history.selectOpenOffers(store, lastSeen).executeAsList()

    fun insertOfferPeriod(
        store: String,
        productKey: String,
        packKey: String,
        title: String,
        packSize: String?,
        ingredient: String?,
        deal: String?,
        dealKind: String,
        dealPacks: Long,
        dealFree: Long?,
        dealPercent: Double?,
        dealEuros: Double?,
        price: Double?,
        originalPrice: Double?,
        paidShare: Double?,
        eurosPerKg: Double?,
        eurosPerPiece: Double?,
        validFrom: String,
        validUntil: String,
        firstSeen: String,
        lastSeen: String,
        category: String?,
        url: String?,
        eurosPerLitre: Double?,
    ) = history.insertOfferPeriod(
        store = store,
        productKey = productKey,
        packKey = packKey,
        title = title,
        packSize = packSize,
        ingredient = ingredient,
        deal = deal,
        dealKind = dealKind,
        dealPacks = dealPacks,
        dealFree = dealFree,
        dealPercent = dealPercent,
        dealEuros = dealEuros,
        price = price,
        originalPrice = originalPrice,
        paidShare = paidShare,
        eurosPerKg = eurosPerKg,
        eurosPerPiece = eurosPerPiece,
        validFrom = validFrom,
        validUntil = validUntil,
        firstSeen = firstSeen,
        lastSeen = lastSeen,
        category = category,
        url = url,
        eurosPerLitre = eurosPerLitre,
    )

    /** Moves the period [id] on to [lastSeen]; see `continueOfferPeriod` in `PriceHistory.sq` for what else it fills in. */
    fun continueOfferPeriod(
        lastSeen: String,
        validFrom: String,
        validUntil: String,
        ingredient: String?,
        category: String?,
        url: String?,
        eurosPerLitre: Double?,
        id: Long,
    ) = history.continueOfferPeriod(
        lastSeen = lastSeen,
        validFrom = validFrom,
        validUntil = validUntil,
        ingredient = ingredient,
        category = category,
        url = url,
        eurosPerLitre = eurosPerLitre,
        id = id,
    )

    fun insertOfferRecording(store: String, seenAt: String, offers: Long) = history.insertOfferRecording(store, seenAt, offers)

    /** [store]'s periods of [products] (normalised titles) seen between [from] and [until], both included. */
    fun offerPeriods(store: String, products: List<String>, from: String, until: String): List<OfferHistory> =
        history.selectOfferPeriods(store, products, from, until).executeAsList()

    /** [store]'s periods seen between [from] and [until] whose recorded title still holds the store's markup. */
    fun markedOfferPeriods(store: String, from: String, until: String): List<OfferHistory> =
        history.selectMarkedOfferPeriods(store, from, until).executeAsList()

    /** [store]'s recordings between [from] and [until], both included, oldest first. */
    fun offerRecordings(store: String, from: String, until: String): List<OfferRecording> =
        history.selectOfferRecordings(store, from, until).executeAsList()

    /** Whether [store] had an offer for [ingredient] that saves something, valid on some day from [from] to [until] (ISO dates). */
    fun offeredBetween(store: String, ingredient: String, from: String, until: String): Boolean =
        history.selectOfferedBetween(store, ingredient, from, until).executeAsOne()

    fun pruneOffers(cutoff: String) = history.pruneOffers(cutoff)

    fun pruneOfferRecordings(cutoff: String) = history.pruneOfferRecordings(cutoff)

    /** The period of [name]'s price at [store] that the lookup at [lastSeen] saw, if it saw one. */
    fun openRegularPrice(name: String, store: String, lastSeen: String): RegularPriceHistory? =
        history.selectOpenRegularPrice(name, store, lastSeen).executeAsOneOrNull()

    fun insertRegularPrice(
        name: String,
        store: String,
        product: String,
        packSize: String?,
        packPrice: Double?,
        eurosPerKg: Double,
        firstSeen: String,
        lastSeen: String,
    ) = history.insertRegularPrice(name, store, product, packSize, packPrice, eurosPerKg, firstSeen, lastSeen)

    fun continueRegularPrice(lastSeen: String, id: Long) = history.continueRegularPrice(lastSeen, id)

    /** The regular prices of the ingredient [names] at every store, last seen from [from] on. */
    fun regularPriceHistory(names: List<String>, from: String): List<RegularPriceHistory> =
        history.selectRegularPrices(names, from).executeAsList()

    fun pruneRegularPrices(cutoff: String) = history.pruneRegularPrices(cutoff)

    private companion object {
        const val PRICES_FETCHED_KEY = "pricesFetchedAt"
    }
}
