package dev.tobins.mealplanner.server.recipes.links

import dev.tobins.mealplanner.server.BuildInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * The real [PageTransport]: OkHttp (which the server has with Ktor's client engine), set up so that it reaches only the
 * addresses it is given. Each request gets a client of its own whose resolver answers the checked addresses for the URL's
 * host and nothing else ([PinnedDns]), so OkHttp connects to those and never looks the name up itself; TLS still checks
 * the certificate against the name. No proxy (one would look the name up itself), no redirects (the fetcher follows
 * them, checking each), no cookies, no cache, no retries, no connection kept for a later fetch.
 */
class OkHttpPages(private val base: OkHttpClient = client()) : PageTransport {
    override suspend fun open(url: HttpUrl, addresses: List<InetAddress>): PageResponse {
        val call = base.newBuilder().dns(PinnedDns(url.host, addresses)).build().newCall(request(url))
        val response = blocking(call) { call.execute() }
        val body = response.body.byteStream()
        return object : PageResponse {
            override val status = response.code

            override fun header(name: String) = response.header(name)

            override suspend fun read(into: ByteArray) = blocking(call) { body.read(into) }

            override fun close() {
                call.cancel()
                response.close()
            }
        }
    }

    /** Answers [host] with the checked [addresses]; any other name is unknown. */
    class PinnedDns(private val host: String, private val addresses: List<InetAddress>) : Dns {
        override fun lookup(hostname: String): List<InetAddress> =
            if (hostname == host) addresses else throw UnknownHostException("not the host that was checked")
    }

    companion object {
        /**
         * What a site is told of who asks: the app and its version, nothing of the account or of this server. Some sites
         * refuse what is not a browser; the person then pastes the text.
         */
        val USER_AGENT = "MealPlanner/${BuildInfo.version} (recipe reader)"

        /** The request for [url]: a plain GET for HTML, with no cookie and no credentials. */
        fun request(url: HttpUrl): Request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml")
            .get()
            .build()

        /** The client every request is made from; [PageFetcher.Limits.total] is the fetch's time, these each request's. */
        fun client(): OkHttpClient = OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .cookieJar(CookieJar.NO_COOKIES)
            .cache(null)
            .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .build()

        /**
         * Runs OkHttp's blocking [work] on a thread that may wait; the caller's cancellation (the fetch's time is up)
         * cancels [call], which ends a read that waits for the site, and is passed on as the cancellation it is.
         */
        private suspend fun <T> blocking(call: Call, work: () -> T): T = try {
            coroutineScope {
                val running = async(Dispatchers.IO) { work() }
                try {
                    running.await()
                } catch (e: CancellationException) {
                    call.cancel()
                    throw e
                }
            }
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            throw e
        }
    }
}
