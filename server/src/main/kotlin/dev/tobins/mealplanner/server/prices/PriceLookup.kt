package dev.tobins.mealplanner.server.prices

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.pricing.PackSize
import dev.tobins.mealplanner.server.ingredients.NevoFoods
import dev.tobins.mealplanner.server.prices.history.RegularPriceSighting
import dev.tobins.mealplanner.server.prices.offers.OfferMatcher
import dev.tobins.mealplanner.server.prices.offers.StoreImages
import dev.tobins.mealplanner.server.prices.offers.StoreTurn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Looks up the regular prices in a store's product search (AH): the baseline that offers are measured against and that
 * recipes are costed with ([IngredientPrices]). Shared by every account: a price is stored per ingredient name, for
 * every name any account has. It reads and writes through [stored], and keeps each price found in the [history].
 */
class PriceLookup(
    private val stored: PriceStore,
    private val history: PriceHistory,
    private val source: PriceSource?,
    private val foods: NevoFoods,
) {
    private val log = LoggerFactory.getLogger(PriceLookup::class.java)
    private val refreshing = AtomicBoolean(false)

    /** Whether a price source is set up; without one [refresh] does nothing. */
    val configured: Boolean get() = source != null

    /** Whether a lookup runs now ([refresh]). */
    val running: Boolean get() = refreshing.get()

    /**
     * The names to look up: one entry per ingredient name across all accounts, known by the
     * names and aliases any account gave it. Ids are positions in the list, for the matcher.
     */
    private fun catalogue(): List<Pair<Ingredient, List<String>>> {
        val aliases = stored.everyAlias().groupBy({ it.ingredientId }, { it.text })
        return stored.everyIngredient()
            .filter { it.negligible == 0L && it.name !in FREE }
            .groupBy { it.name.lowercase() }.values
            .mapIndexed { index, rows ->
                val first = rows.first()
                val ingredient = Ingredient(
                    id = index.toLong(),
                    name = first.name,
                    food = first.nevoCode?.let { foods.find(it.toInt()) },
                    gramsPerPiece = rows.firstNotNullOfOrNull { it.gramsPerPiece },
                    gramsPerMl = rows.firstNotNullOfOrNull { it.gramsPerMl },
                    category = first.category,
                    pricePerKg = null,
                    isStaple = false,
                )
                ingredient to (listOf(first.name) + rows.flatMap { aliases[it.id].orEmpty() }).distinct()
            }
    }

    /**
     * Looks up every ingredient name of every account, or nothing when the last lookup is
     * younger than [olderThan].
     * One lookup at a time; a second call while one runs returns at once. An ingredient
     * whose search or save fails keeps its previous price; so do all of them when the lookup found a price
     * again for under half of the names priced before (the next round tries again). Each price found is also kept in the price
     * history ([PriceHistory.recordRegularPrice]), in the transaction that stores it. Its searches are a background run's
     * at the store ([StoreTurn.Background]): the store's turn spaces them and lets a person's calls go first.
     */
    suspend fun refresh(olderThan: Duration? = null, now: Instant = Instant.now()) {
        val source = source ?: return
        val last = stored.pricesFetchedAt()?.let(Instant::parse)
        if (olderThan != null && last != null && Duration.between(last, now) < olderThan) return
        if (!refreshing.compareAndSet(false, true)) return
        try {
            val catalogue = catalogue()
            val matcher = OfferMatcher(catalogue.associate { (ingredient, names) -> ingredient.id to names })
            // When the previous lookup found each name's price; only this lookup changes it, one at a time.
            val lastFound = stored.prices().associate { it.name.lowercase() to it.fetchedAt }
            var found = 0
            var failures = 0
            val notFound = mutableListOf<String>()
            /** Counts a failed ingredient; true when so many failed that the lookup should stop. */
            fun tooManyFailures(ingredient: Ingredient, e: Exception): Boolean {
                log.warn("Price lookup for ${ingredient.name} failed: ${e.message}")
                // The store is down or blocking us: stop rather than fail a hundred times.
                if (++failures < 5) return false
                log.warn("Stopped looking up prices after $failures failures")
                return true
            }
            for ((ingredient, names) in catalogue) {
                val price = try {
                    lookUp(source, ingredient, names, matcher)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (tooManyFailures(ingredient, e)) return
                    continue
                }
                if (price == null) {
                    notFound += ingredient.name
                } else {
                    val (product, perKg) = price
                    try {
                        stored.writing {
                            stored.upsertPrice(
                                ingredient.name, source.store.name, product.title, product.packSize, product.regularPrice, perKg, now.toString(),
                                product.category, product.subCategory, StoreImages.accept(product.imageUrl),
                            )
                            history.recordRegularPrice(
                                RegularPriceSighting(ingredient.name, source.store, product.title, product.packSize, product.regularPrice, perKg),
                                lastFound[ingredient.name.lowercase()]?.let(Instant::parse),
                                now,
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // A save that gave up keeps the ingredient's previous price, like a failed search.
                        if (tooManyFailures(ingredient, e)) return
                        continue
                    }
                    found++
                }
            }
            val hadPrice = catalogue.count { (ingredient, _) -> ingredient.name.lowercase() in lastFound }
            val stillFound = hadPrice - notFound.count { it.lowercase() in lastFound }
            if (hadPrice >= MIN_PRICES_TO_JUDGE && notFound.isNotEmpty() && stillFound * MIN_STILL_FOUND_DENOMINATOR < hadPrice) {
                // Most of the prices vanishing at once is the store's answer having changed, not the groceries.
                log.warn("Found no ${source.store.label} price for ${notFound.size} names and kept every stored price: only $stillFound of the $hadPrice names priced before still found one. The next round tries again")
                return
            }
            // Together: the names no longer found lose their price as the lookup counts as done.
            stored.writing {
                notFound.forEach(stored::deletePrice)
                history.pruneRegularPrices(now)
                stored.setPricesFetchedAt(now.toString())
            }
            log.info("Found ${source.store.label} prices for $found ingredients")
        } finally {
            refreshing.set(false)
        }
    }

    /**
     * Searches the store for a few of the ingredient's names, Dutch ones first (they come
     * last in the catalogue), and pools the products that are this ingredient. Of those in
     * the most common category, the middle of the three cheapest per kg is taken: cheap, as a budget shopper buys, without
     * trusting a single odd product.
     */
    private suspend fun lookUp(
        source: PriceSource,
        ingredient: Ingredient,
        names: List<String>,
        matcher: OfferMatcher,
    ): Pair<StoreProduct, Double>? {
        // Where AH sells this kind of food; null for kinds without a known aisle.
        val aisles = AhAisles.forGroup(ingredient.food?.groupEn)
        val queries = names.reversed().map { it.trim().lowercase() }.filter { it.length >= 3 }.distinct().take(MAX_SEARCHES)
        val priced = queries.flatMap { query -> withContext(StoreTurn.Background) { source.search(query) } }
            .distinctBy { it.title }
            .filter { product ->
                if (aisles == null) matcher.match(product.title, product.category) == ingredient.id
                else product.category in aisles && matcher.match(product.title, product.category, checkCategory = false) == ingredient.id
            }
            .mapNotNull { product -> perKg(product, ingredient)?.let { product to it } }
            .filter { it.second in 0.05..200.0 }
        // The ingredient itself sits in one aisle; stray matches ("croissants cinnamon",
        // "naan garlic") in others. Keep the category with the most matches, the most
        // relevant one on a tie (groupBy keeps search order).
        val aisle = priced.groupBy { it.first.category }.values.maxByOrNull { it.size } ?: return null
        val cheapest = aisle.sortedBy { it.second }.take(3)
        return cheapest[(cheapest.size - 1) / 2]
    }

    private fun perKg(product: StoreProduct, ingredient: Ingredient): Double? {
        val grams = PackSize.grams(product.packSize, ingredient.gramsPerPiece, ingredient.gramsPerMl)
        if (grams != null && grams > 0 && product.regularPrice != null) return product.regularPrice / grams * 1000
        val unit = unitPrice.find(product.unitPrice?.lowercase() ?: return null) ?: return null
        val price = unit.groupValues[2].replace(',', '.').toDouble()
        return if (unit.groupValues[1].startsWith("l")) price / (ingredient.gramsPerMl ?: 1.0) else price
    }

    /**
     * What is wrong with the regular prices as of [now], for `GET /health/data`: the last complete
     * lookup is older than [STALE_AFTER] (the job tries weekly). Null when all is well, when no lookup
     * is configured, or when none has finished yet (a new server fills in within hours).
     */
    fun problem(now: Instant): String? {
        if (source == null) return null
        val last = stored.pricesFetchedAt() ?: return null
        return "The regular prices were last looked up at $last, more than ${STALE_AFTER.toDays()} days ago"
            .takeIf { Duration.between(Instant.parse(last), now) > STALE_AFTER }
    }

    companion object {
        /** How long the regular prices may go without a complete lookup before the health check says so. */
        val STALE_AFTER: Duration = Duration.ofDays(14)

        private const val MAX_SEARCHES = 4

        /**
         * Prices of names that found nothing are deleted only when at least 1 in this many of the names priced
         * before found one again (half). A few products leaving the shelves is normal; AH answering in a
         * changed shape finds nothing for every name and must not wipe the prices, aisles and pictures.
         */
        private const val MIN_STILL_FOUND_DENOMINATOR = 2

        /** With fewer stored prices than this a lookup cannot tell a changed answer from a few products gone, so the rule is not applied. */
        private const val MIN_PRICES_TO_JUDGE = 5

        /** Names never worth a price, looked up by no lookup and listed as unpriced by no account. */
        internal val FREE = setOf("Water", "Salt")
        private val unitPrice = Regex("""per\s*(kg|kilo|liter|l)\s*€\s*(\d+(?:[.,]\d+)?)""")
    }
}
