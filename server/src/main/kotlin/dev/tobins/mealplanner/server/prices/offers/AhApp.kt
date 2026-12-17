package dev.tobins.mealplanner.server.prices.offers

import dev.tobins.mealplanner.server.prices.AhPriceSource
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.statement.HttpResponse
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.Instant
import kotlin.time.TimeSource

/**
 * AH's app API with one anonymous token, shared by what the server asks it at any time: the regular prices
 * ([dev.tobins.mealplanner.server.prices.AhPriceSource]), the label lookup (issue 354) and the comparison of a word's
 * products (issue 678). Every call waits its turn in one [StoreTurn] (issue 687), with [pause] after the end of each, so
 * that AH never gets two at once from this server; a token fetched anew goes in the turn of the call that needs it. The
 * weekly offers fetch a token of their own and are not in the turn ([AhOfferSource]). [path] is below [baseUrl],
 * starting with a slash.
 */
class AhApp(
    private val http: HttpClient,
    private val baseUrl: String = "https://api.ah.nl",
    pause: Duration = PAUSE,
    clock: TimeSource = TimeSource.Monotonic,
) {
    private val turn = StoreTurn(pause, clock)
    private val lock = Mutex()
    private var token: Pair<String, Instant>? = null

    suspend fun get(path: String, block: HttpRequestBuilder.() -> Unit = {}): HttpResponse = turn.call {
        val token = token()
        http.get("$baseUrl$path") { signed(token); block() }
    }

    suspend fun post(path: String, block: HttpRequestBuilder.() -> Unit = {}): HttpResponse = turn.call {
        val token = token()
        http.post("$baseUrl$path") { signed(token); block() }
    }

    private fun HttpRequestBuilder.signed(token: String) {
        ahHeaders()
        bearerAuth(token)
    }

    /** Anonymous tokens last a while; one per half hour is plenty. */
    private suspend fun token(): String = lock.withLock {
        token?.takeIf { Duration.between(it.second, Instant.now()) < Duration.ofMinutes(30) }?.first
            ?: ahToken(http, baseUrl).also { token = it to Instant.now() }
    }

    companion object {
        /**
         * Between two calls to AH, of whoever: the comparison's half second, longer than the weekly price lookup's 300 ms
         * before the turn was shared, as a word costs up to 16 calls in a row.
         */
        val PAUSE: Duration = Duration.ofMillis(500)
    }
}
