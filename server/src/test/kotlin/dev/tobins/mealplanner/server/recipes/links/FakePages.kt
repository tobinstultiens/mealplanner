package dev.tobins.mealplanner.server.recipes.links

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import okhttp3.HttpUrl
import java.net.InetAddress
import java.net.UnknownHostException
import kotlin.time.Duration

/**
 * The network for the tests of reading a link (issue 537): names that resolve to the addresses a test gives, and pages it
 * writes itself, so no test reaches a real site or resolver. It keeps what was looked up and what was asked of which
 * addresses, so that a test sees that a refused address was never asked.
 */
class FakePages {
    /** One page: its status and headers, its body in parts, and how long it takes to answer and to give each part. */
    class Page(
        val status: Int = 200,
        val headers: Map<String, String> = mapOf("Content-Type" to "text/html; charset=utf-8"),
        val parts: Sequence<ByteArray> = emptySequence(),
        val headersAfter: Duration = Duration.ZERO,
        val partEvery: Duration = Duration.ZERO,
    )

    private val names = mutableMapOf<String, List<InetAddress>>()
    private val pages = mutableMapOf<String, Page>()

    /** The names looked up, in order. */
    val lookedUp = mutableListOf<String>()

    /** Each request made: the address asked for, and the addresses it was to connect to. */
    val asked = mutableListOf<Pair<String, List<InetAddress>>>()

    /** How many bytes of bodies were given out. */
    var bytesRead = 0L
        private set

    /** [host] resolves to [addresses], written as literals (`93.184.215.14`, `::1`), so nothing is looked up for real. */
    fun name(host: String, vararg addresses: String) {
        names[host] = addresses.map(InetAddress::getByName)
    }

    fun page(url: String, page: Page) {
        pages[url] = page
    }

    fun html(url: String, html: String) = page(url, Page(parts = sequenceOf(html.toByteArray())))

    fun redirect(url: String, location: String, status: Int = 301) = page(url, Page(status = status, headers = mapOf("Location" to location)))

    val resolve: suspend (String) -> List<InetAddress> = { host ->
        lookedUp += host
        names[host] ?: throw UnknownHostException(host)
    }

    val transport = PageTransport { url: HttpUrl, addresses: List<InetAddress> ->
        asked += url.toString() to addresses
        val page = pages[url.toString()] ?: Page(status = 404)
        delay(page.headersAfter)
        val parts = page.parts.iterator()
        object : PageResponse {
            override val status = page.status

            override fun header(name: String) = page.headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

            override suspend fun read(into: ByteArray): Int {
                if (page.partEvery == Duration.INFINITE) awaitCancellation()
                delay(page.partEvery)
                if (!parts.hasNext()) return -1
                val part = parts.next()
                part.copyInto(into, endIndex = part.size)
                bytesRead += part.size
                return part.size
            }

            override fun close() {}
        }
    }

    fun fetcher(limits: PageFetcher.Limits = PageFetcher.Limits()) = PageFetcher(transport, resolve, limits)
}
