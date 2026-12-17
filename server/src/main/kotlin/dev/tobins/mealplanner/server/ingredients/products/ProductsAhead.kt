package dev.tobins.mealplanner.server.ingredients.products

import dev.tobins.mealplanner.api.Store
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The night's fetch ahead (issue 690): the stores' products of the foods the accounts use, fetched through the
 * comparison ([ProductComparisons.fetchAhead]) and stored as a search's answer is, so that the first comparison of such a
 * food is answered from what is stored. It gets the foods as their names alone ([foods]), never which account uses them,
 * and keeps only counts of what it did ([last]).
 *
 * Each food is asked by one word ([wordFor]), as each costs AH up to 16 calls. At each store, side by side, the words
 * whose list is missing or goes stale before the next night ([AHEAD]) are fetched one after the other: never fetched
 * first, then the oldest, at most [wordsPerNight]. A store that fails [FAILURES_IN_A_ROW] words in a row is left for the
 * night, the other goes on; a word not fetched is simply tried another night. Its calls are a background run's at the
 * store, so people's go first, and it counts against no account's limit.
 */
class ProductsAhead(
    private val comparisons: ProductComparisons,
    private val store: ProductSearchStore,
    /** The foods every account uses, each by its names as [wordFor] reads them, with no account. */
    private val foods: () -> List<List<String>>,
    /** The most words fetched at each store in a night (`MEALPLANNER_FETCH_AHEAD_WORDS`). */
    private val wordsPerNight: Int,
    private val now: () -> Instant = Instant::now,
) {
    private val log = LoggerFactory.getLogger(ProductsAhead::class.java)
    private val running = AtomicBoolean(false)

    /** Whether a run is going on now. */
    val isRunning: Boolean get() = running.get()

    /** What the last run did, as it was stored when it ended; null before the first (or when it cannot be read). */
    fun last(): AheadRun? = store.lastAheadRun()?.let { text ->
        try {
            json.decodeFromString<AheadRun>(text)
        } catch (e: SerializationException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    /** Runs the night's fetch ahead and stores what it did; null, at once, while another run goes on. */
    suspend fun run(): AheadRun? {
        if (!running.compareAndSet(false, true)) return null
        try {
            val startedAt = now()
            val words = foods().mapNotNull(::wordFor).distinct().sorted()
            val stores = coroutineScope { comparisons.stores.map { async { atStore(it, words, startedAt) } }.awaitAll() }
            val run = AheadRun(startedAt.toString(), now().toString(), words.size, stores)
            store.setLastAheadRun(json.encodeToString(AheadRun.serializer(), run))
            log.info("Fetched ahead the products of the foods in use (${words.size} words): " + stores.joinToString { it.summary() })
            return run
        } finally {
            running.set(false)
        }
    }

    /** Fetches the due ones of [words] at [store], as the class says; [at] is when the run started. */
    private suspend fun atStore(store: Store, words: List<String>, at: Instant): AheadAtStore {
        val due = words.map { it to this.store.fetchedAt(store, it) }
            .filter { (_, fetchedAt) -> fetchedAt == null || fetchedAt <= (at - comparisons.freshFor + AHEAD).epochSecond }
            .sortedWith(compareBy(nullsFirst()) { it.second })
            .map { it.first }
        var fetched = 0
        var failed = 0
        var inARow = 0
        for (word in due.take(wordsPerNight)) {
            when (comparisons.fetchAhead(store, word)) {
                true -> {
                    fetched++
                    inARow = 0
                }
                false -> {
                    failed++
                    if (++inARow == FAILURES_IN_A_ROW) return AheadAtStore(store, due.size, fetched, failed, stopped = true)
                }
                // Fetched for a person this moment: it is theirs, and costs this run nothing.
                null -> Unit
            }
        }
        return AheadAtStore(store, due.size, fetched, failed, stopped = false)
    }

    companion object {
        /** When a run starts unless `MEALPLANNER_FETCH_AHEAD_HOUR` says otherwise: 04:00 in the server's zone, in the small hours. */
        const val HOUR = 4

        /**
         * The most words fetched at each store in a night unless `MEALPLANNER_FETCH_AHEAD_WORDS` says otherwise. A new word
         * costs AH up to 16 calls, each half a second after the one before (about 15 seconds), a word asked again within
         * the values' 90 days one; Jumbo one call a word, a second apart. 50 new words are then about 13 minutes at AH and
         * one at Jumbo, and a household's foods are fetched in a few nights and kept fresh after that.
         */
        const val WORDS_PER_NIGHT = 50

        /** Words in a row a store fails before the run leaves it for the night: it is down, or refusing. */
        const val FAILURES_IN_A_ROW = 3

        /**
         * How long before going stale a list is fetched again: the time to the next night, so that a word the accounts
         * use is answered as stored all day.
         */
        val AHEAD: Duration = Duration.ofDays(1)

        private val json = Json { ignoreUnknownKeys = true }

        /**
         * The word a food is asked by: the first of its [names] a comparison takes ([ProductComparisons.wordOrNull]),
         * taken from the last, as the weekly price lookup orders them so that a store knows them (`PriceLookup.lookUp`).
         * The names are the food's own name and then the aliases the account gave it; the default catalogue's last alias
         * is its Dutch name. Null when no name is a word.
         */
        fun wordFor(names: List<String>): String? = names.asReversed().firstNotNullOfOrNull(ProductComparisons::wordOrNull)
    }
}

/**
 * What a night's fetch ahead did ([ProductsAhead.run]), for the health page (`GET /health/fetch-ahead`): times and counts,
 * never a word or an account. [words] is how many words the foods in use came to.
 */
@Serializable
data class AheadRun(val startedAt: String, val endedAt: String, val words: Int, val stores: List<AheadAtStore>)

/**
 * One store's part of a run: [due] words were missing or going stale, of which [fetched] were stored and [failed] were not;
 * [stopped] when the store failed [ProductsAhead.FAILURES_IN_A_ROW] in a row and was left for the night.
 */
@Serializable
data class AheadAtStore(val store: Store, val due: Int, val fetched: Int, val failed: Int, val stopped: Boolean) {
    internal fun summary() = "$store $fetched fetched, $failed failed of $due due" + if (stopped) ", stopped" else ""
}
