package dev.tobins.mealplanner.server.ingredients.products

import dev.tobins.mealplanner.api.ComparedProduct
import dev.tobins.mealplanner.api.ProductComparison
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.StoreSearch
import dev.tobins.mealplanner.api.StoreSearchProblem
import dev.tobins.mealplanner.server.prices.offers.StoreTurn
import dev.tobins.mealplanner.server.recipes.links.AttemptLimit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.slf4j.LoggerFactory
import java.time.Duration
import java.time.Instant
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException

/**
 * The stores' products for a word with their values, to compare them by (issue 678): what a store answered is stored
 * ([ProductSearchStore]) and belongs to no account. Two times apply (issue 688). A word whose list at a store (which
 * products, their prices and promotions) is younger than [freshFor] is answered from the stored list without a call; an
 * older one, or one not stored, is fetched again while the person waits. A product's nutrition values rarely change and
 * cost AH a call each, so they are kept [valuesFreshFor] (90 days unless set), for whichever word: a product whose
 * values were fetched within that time is not asked for again, one that is older or new is.
 *
 * Only the word reaches a store, and each call waits its turn at the store with every other call the server makes there,
 * one at a time with the store's pause after each, a person's before a background run's ([StoreTurn]). People's words
 * are fetched one at a time per store. The night's fetch ahead ([fetchAhead], issue 690) is not held by that, nor holds
 * it: its calls are a background run's, so a person's word goes between them and waits for the call in flight at most,
 * not for the run's word. A word two accounts ask at once is fetched once: the second waits for the first's fetch; a
 * person who asks the word the night's fetch is fetching waits for that one, whose calls are a person's from then on.
 * One account starts at most [NEW_WORDS_PER_MINUTE] new words a minute, a word counting once however many stores it is
 * fetched at and in how many requests; a word it asks beyond that is answered with what is stored, however old, and said
 * to be refused. A store that fails gives its stored list, however old, said to be failed. When the list came but the call for
 * a product's values failed, the product keeps the values it had (older than [valuesFreshFor]) and the new list is
 * stored and not said to be failed; a product that has none stored fails the fetch.
 *
 * A store's list is answered without the products of another kind ([sameKind], issue 744) and, for a search of one
 * word, without those whose title lacks it ([titleHoldsWord], issue 750), which stay stored.
 *
 * A fetch runs in [scope], the server's, not the request's: a person who stops waiting does not cancel what another
 * waits for, and what was fetched is stored all the same.
 */
class ProductComparisons(
    private val store: ProductSearchStore,
    private val sources: List<ProductSource>,
    /** How long a word's list is answered as stored ([FRESH_FOR] unless set). */
    val freshFor: Duration,
    private val valuesFreshFor: Duration,
    private val scope: CoroutineScope,
    private val now: () -> Instant = Instant::now,
) {
    private val log = LoggerFactory.getLogger(ProductComparisons::class.java)

    /** Each store's words asked by people, fetched one at a time. */
    private val words = sources.associate { it.store to Mutex() }

    /**
     * A fetch running: true when it stored the store's list. [forPerson] once a person waits for it: they started it, or
     * asked the word while the night's fetch had it; from then on its calls go in the store's turn as a person's.
     */
    private class Fetch(val result: Deferred<Boolean>, @Volatile var forPerson: Boolean) {
        /** Makes one call to the store, as a background run's while no person waits for this fetch. */
        suspend fun <T> call(ask: suspend () -> T): T = if (forPerson) ask() else withContext(StoreTurn.Background) { ask() }
    }

    /** The fetches running, by store and word, and the accounts' fetches of the last minute; both under this lock. */
    private val lock = Any()
    private val fetching = mutableMapOf<Pair<Store, String>, Fetch>()
    private val limit = AttemptLimit(NEW_WORDS_PER_MINUTE, LIMIT_WINDOW)

    /** When each account's word last counted against [limit]: a word asked at the other store, or again, within the minute is the same one. */
    private val counted = mutableMapOf<Pair<Long, String>, Instant>()

    /** The stores whose products are compared, in their order. */
    val stores: List<Store> get() = sources.map { it.store }

    /**
     * The products of the [stores] asked (every store when null; a store the server has no source for is an
     * [IllegalArgumentException], as is none at all) for [text] (2 to 80 characters), fetched first where the stored list
     * is too old. The stores are fetched side by side, each in its own turn, and one that fails does not hold back the
     * products of the other.
     */
    suspend fun compare(accountId: Long, text: String?, stores: Collection<Store>? = null): ProductComparison {
        val word = wordOf(text)
        val asked = if (stores == null) sources else {
            require(stores.isNotEmpty()) { "A comparison asks for at least one store" }
            stores.distinct().map { store -> sources.firstOrNull { it.store == store } ?: throw IllegalArgumentException("$store's products are not compared") }
        }
        val problems = fetches(accountId, word, asked).mapValues { (_, fetch) ->
            when {
                fetch == null -> StoreSearchProblem.TOO_MANY_SEARCHES
                fetch.await() -> null
                else -> StoreSearchProblem.FAILED
            }
        }
        return ProductComparison(
            query = word,
            products = asked.flatMap { listed(it.store, word) },
            stores = asked.map { source ->
                StoreSearch(source.store, store.fetchedAt(source.store, word)?.let { Instant.ofEpochSecond(it).toString() }, problems[source.store])
            },
        )
    }

    /**
     * [shop]'s stored list for [word] without the products of another kind ([sameKind], issue 744), decided on the whole
     * list as stored, and of a one-word search without those whose title lacks the word where nearly all have it
     * ([titleHoldsWord], issue 750); both rules read the whole list, so neither changes the other's count. What is left out stays stored: the rule is applied to every answer, so a list fetched again or a
     * changed rule decides anew. Each product says whether its name holds every word ([ComparedProduct.namesSearch], issue 776).
     */
    private fun listed(shop: Store, word: String): List<ComparedProduct> {
        val whole = store.listed(shop, word)
        val ofKind = sameKind(shop, word, whole, { it.product.name }, { it.shelf }).toSet()
        val titled = titleHoldsWord(word, whole) { it.product.name }.toSet()
        return whole.filter { it in ofKind && it in titled }.map { it.product.copy(namesSearch = namesEvery(word, it.product.name)) }
    }

    /**
     * Fetches [word] (as [wordOf] gives it) at [store] for the night's fetch ahead (issue 690), however fresh its stored
     * list: true when the store's list was stored, false when the store failed or took too long; null, without a call,
     * when the word is being fetched there already. It counts against no account's limit, and its calls are a background
     * run's until a person asks the word. It neither waits for the people's words at the store nor holds them up.
     */
    suspend fun fetchAhead(store: Store, word: String): Boolean? {
        val source = requireNotNull(sources.firstOrNull { it.store == store }) { "$store's products are not compared" }
        val fetch = synchronized(lock) {
            if ((store to word) in fetching) return null
            start(source, word, forPerson = false)
        }
        return fetch.result.await()
    }

    /**
     * The fetch of [word] at each of the [asked] stores whose stored list is too old: one running already, which a person
     * now waits for, or one started for [accountId] (one count of its limit for the word, at every store and in every
     * request within the minute); null for the stores whose fetch would be the account's one too many. A fresh list is
     * answered as stored, also while the night's fetch fetches it again. A list is checked under the lock, so that a fetch
     * that just ended is not started again.
     */
    private fun fetches(accountId: Long, word: String, asked: List<ProductSource>): Map<Store, Deferred<Boolean>?> = synchronized(lock) {
        val at = now()
        val stale = asked.filter { source -> !isFresh(store.fetchedAt(source.store, word), at) }
        val running = stale.mapNotNull { source ->
            fetching[source.store to word]?.let { fetch ->
                fetch.forPerson = true
                source.store to fetch.result
            }
        }.toMap()
        val new = stale.filter { it.store !in running }
        if (new.isEmpty()) return running
        val key = accountId.toString()
        counted.values.removeAll { !it.isAfter(at - LIMIT_WINDOW) }
        if ((accountId to word) !in counted) {
            if (limit.wait(key, at) != null) return running + new.associate { it.store to null }
            limit.take(key, at)
            counted[accountId to word] = at
        }
        running + new.associate { it.store to start(it, word, forPerson = true).result }
    }

    /** Starts fetching [word] at [source], for a person or for the night's fetch ahead; under the lock. */
    private fun start(source: ProductSource, word: String, forPerson: Boolean): Fetch {
        val key = source.store to word
        val result = scope.async(start = CoroutineStart.LAZY) {
            try {
                val fetch = synchronized(lock) { fetching.getValue(key) }
                // A person's word waits for the person's word before it at the store; the night's goes in the turn alone.
                if (forPerson) words.getValue(source.store).withLock { fetched(source, word, fetch) } else fetched(source, word, fetch)
            } finally {
                synchronized(lock) { fetching.remove(key) }
            }
        }
        val fetch = Fetch(result, forPerson)
        fetching[key] = fetch
        result.start()
        return fetch
    }

    /** Fetches and stores [word]'s list at [source]; false when the store failed or took too long, which is logged. */
    private suspend fun fetched(source: ProductSource, word: String, fetch: Fetch): Boolean = try {
        val done = withTimeoutOrNull(FETCH_LIMIT.toMillis()) { fetch(source, word, fetch) } != null
        if (!done) log.warn("${source.store}'s products for a comparison took longer than $FETCH_LIMIT")
        done
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.warn("${source.store}'s products for a comparison failed: ${e.message}")
        false
    }

    /**
     * Asks [source] for [word]'s list and the values of each product on it that has none stored within [valuesFreshFor],
     * then stores the list with them in one transaction, and removes the lists of every store that were not fetched for
     * [KEEP_STALE] beyond [freshFor], with the products no list has any more and whose values are older than
     * [valuesFreshFor]. A values call that fails for a product with older values stored keeps them (and no more calls are
     * made in this fetch); for a product with none it fails the fetch. Each call is made as [fetch] says: a person's or a
     * background run's.
     */
    private suspend fun fetch(source: ProductSource, word: String, fetch: Fetch) {
        val listed = fetch.call { source.list(word) }.distinctBy { it.productId }
        val at = now()
        val kept = store.valuesFetchedAt(source.store, listed.map { it.productId })
        var valuesFailed = false
        val rows = listed.map { listing ->
            val stored = kept[listing.productId]
            val values = when {
                listing.values != null -> listing.values
                isFresh(stored, at, valuesFreshFor) -> null
                stored != null && valuesFailed -> null
                stored == null -> fetch.call { source.values(listing) }
                else -> try {
                    fetch.call { source.values(listing) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log.warn("${source.store}'s values of ${listing.productId} failed, the kept ones are given: ${e.message}")
                    valuesFailed = true
                    null
                }
            }
            listing to values
        }
        store.writing {
            store.replaceSearch(source.store, word, at.epochSecond, listed.map { it.productId })
            for ((listing, values) in rows) {
                if (values == null) store.updateListing(source.store, listing) else store.replaceProduct(source.store, listing, values, at.epochSecond)
            }
            store.deleteSearchesBefore((at - freshFor - KEEP_STALE).epochSecond, (at - valuesFreshFor).epochSecond)
        }
    }

    private fun isFresh(fetchedAt: Long?, at: Instant, time: Duration = freshFor): Boolean = fetchedAt != null && fetchedAt > (at - time).epochSecond

    companion object {
        /** How long a store's list for a word is answered without asking the store, unless `MEALPLANNER_PRODUCT_DAYS` says otherwise. */
        val FRESH_FOR: Duration = Duration.ofDays(7)

        /** How long a product's values are kept and not asked for again, unless `MEALPLANNER_PRODUCT_VALUES_DAYS` says otherwise (issue 688). */
        val VALUES_FRESH_FOR: Duration = Duration.ofDays(90)

        private val LIMIT_WINDOW: Duration = Duration.ofMinutes(1)

        /**
         * The new words one account may start in a minute: a person compares a few foods at a time, and each new word costs
         * AH up to 19 calls ([AhProducts.SEARCH_SIZE], up to three sponsored products besides, and its search), Jumbo one.
         */
        const val NEW_WORDS_PER_MINUTE = 5

        /** The longest one store's fetch of one word may take before it counts as failed: 19 calls of AH take about 15 seconds. */
        val FETCH_LIMIT: Duration = Duration.ofMinutes(2)

        /**
         * How long a list is kept after it went stale: given while its store fails, and not asked for again within that
         * time it is removed, so that the tables hold the words asked lately and no more.
         */
        val KEEP_STALE: Duration = Duration.ofDays(30)

        /** The word as it is stored and sent to the store: [ProductFinder.searchText]'s, in lower case, one space between words. */
        fun wordOf(text: String?): String = ProductFinder.searchText(text).lowercase(Locale.ROOT).replace(Regex("""\s+"""), " ")

        /** [wordOf] [text], or null where it is no word a comparison takes (not 2 to 80 characters once trimmed). */
        fun wordOrNull(text: String?): String? = try {
            wordOf(text)
        } catch (e: IllegalArgumentException) {
            null
        }
    }
}
