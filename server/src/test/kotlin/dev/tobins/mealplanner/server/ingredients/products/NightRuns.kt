package dev.tobins.mealplanner.server.ingredients.products

import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.server.prices.offers.StoreTurn
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withTimeout
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/**
 * One night of the server's fetch ahead (issue 690), which a test lets come: [night] is what `module` waits on before each
 * run; the first run starts at [pass], which returns when it is over. No later night comes.
 */
class OneNight {
    private val come = CompletableDeferred<Unit>()
    private val over = CompletableDeferred<Unit>()
    private val nights = AtomicInteger()

    val night: suspend () -> Unit = {
        if (nights.getAndIncrement() == 0) {
            come.await()
        } else {
            over.complete(Unit)
            awaitCancellation()
        }
    }

    /** Whether the server has started waiting for a night at all. */
    val waited: Boolean get() = nights.get() > 0

    /** Lets the night come and waits, at most half a minute, for its run to end. */
    suspend fun pass() {
        come.complete(Unit)
        withTimeout(30_000) { over.await() }
    }
}

/**
 * A store that lists two products for any word, `<word> 1` and `<word> 2`, with their values, so that a word is one call.
 * [asked] has each word it was asked, in order; [background] whether each call was a background run's ([StoreTurn]).
 * [failing] words are answered with an error.
 */
class WordStore(override val store: Store = Store.AH, private val failing: (String) -> Boolean = { false }) : ProductSource {
    val asked: MutableList<String> = Collections.synchronizedList(mutableListOf())
    val background: MutableList<Boolean> = Collections.synchronizedList(mutableListOf())

    override suspend fun list(word: String): List<StoreListing> {
        asked += word
        background += currentCoroutineContext()[StoreTurn.Background] != null
        check(!failing(word)) { "The store does not answer" }
        return listOf(1, 2).map { StoreListing("$word $it", "$word $it", values = VALUES) }
    }

    override suspend fun values(listing: StoreListing): ProductValues = error("The list gives the values")

    private companion object {
        val VALUES = ProductValues(FoodBasis.PER_100_G, Nutrition(250.0, 8.0, 5.0, 1.0, 40.0, 2.0, 3.0, 400.0), Pieces(pack = null))
    }
}
