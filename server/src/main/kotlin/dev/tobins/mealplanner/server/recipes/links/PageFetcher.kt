package dev.tobins.mealplanner.server.recipes.links

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.UnknownHostException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Why a page was not fetched: for the tests and the server's log, never for the answer, which says the same for each. */
class PageNotRead(val why: Why) : Exception(why.name) {
    enum class Why { ADDRESS, NOT_PUBLIC, UNKNOWN_HOST, NO_ANSWER, TIMED_OUT, STATUS, NOT_A_PAGE, TOO_LARGE, TOO_MANY_REDIRECTS }
}

/** A page as fetched: its HTML as text, and the address it came from after any redirects. */
class FetchedPage(val url: HttpUrl, val html: String)

/**
 * Fetches a web page a person gave the server (issue 537), so that the page's recipe can be read, and nothing else: the
 * server runs on a home network, and an address from a user must not make it reach that network or itself.
 *
 * - The address must be one [PageAddress] lets through: `https`, the default port, no credentials, a name.
 * - The name is looked up here ([resolve]) and every address it gives must be public ([PublicAddresses]); the request is
 *   then made to those addresses ([PageTransport.open]), not to the name again.
 * - Redirects are followed here, one at a time and at most [Limits.redirects]; each new address is checked the same way,
 *   and one to `http` or to a refused address ends the fetch.
 * - [Limits.total] is the time for all of it, redirects included; a body is read up to [Limits.bytes] and given up
 *   beyond it, whatever `Content-Length` says (a compressed body is counted as it comes out unpacked); only an HTML page
 *   (`text/html`, `application/xhtml+xml`) that answered 200 is read.
 *
 * Throws [PageNotRead] for every way it can fail; nothing else, so no exception's text (which can name an address of the
 * network) reaches an answer.
 */
class PageFetcher(
    private val transport: PageTransport,
    private val resolve: suspend (String) -> List<InetAddress> = ::lookUp,
    private val limits: Limits = Limits(),
) {
    /** How much one fetch may take. */
    data class Limits(
        /** The whole fetch, redirects included: a person waits for it. */
        val total: Duration = 15.seconds,
        /** The body of the page, read to its end: recipe pages are a few hundred kB of HTML, rarely over 1 MB. */
        val bytes: Int = 3 * 1024 * 1024,
        /** Enough for `example.com` to `www.example.com` to the page with a trailing slash. */
        val redirects: Int = 3,
    )

    suspend fun fetch(text: String): FetchedPage {
        val start = PageAddress.of(text) ?: throw PageNotRead(PageNotRead.Why.ADDRESS)
        return try {
            withTimeoutOrNull(limits.total) { follow(start) } ?: throw PageNotRead(PageNotRead.Why.TIMED_OUT)
        } catch (e: PageNotRead) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // No connection, TLS refused, the site broke off, or anything not foreseen: one refusal, never the exception's text.
            throw PageNotRead(PageNotRead.Why.NO_ANSWER)
        }
    }

    private suspend fun follow(start: HttpUrl): FetchedPage {
        var url = start
        repeat(limits.redirects + 1) {
            transport.open(url, publicAddresses(url.host)).use { response ->
                when (response.status) {
                    200 -> return FetchedPage(url, readPage(response))
                    in REDIRECTS -> url = response.header("Location")?.let { PageAddress.redirect(url, it) }
                        ?: throw PageNotRead(PageNotRead.Why.ADDRESS)
                    else -> throw PageNotRead(PageNotRead.Why.STATUS)
                }
            }
        }
        throw PageNotRead(PageNotRead.Why.TOO_MANY_REDIRECTS)
    }

    /** Every address [host] stands for, when all of them are public: one that is not makes the name suspect as a whole. */
    private suspend fun publicAddresses(host: String): List<InetAddress> {
        val addresses = try {
            resolve(host)
        } catch (e: UnknownHostException) {
            throw PageNotRead(PageNotRead.Why.UNKNOWN_HOST)
        }
        if (addresses.isEmpty()) throw PageNotRead(PageNotRead.Why.UNKNOWN_HOST)
        if (!addresses.all(PublicAddresses::isPublic)) throw PageNotRead(PageNotRead.Why.NOT_PUBLIC)
        return addresses
    }

    /** The body of an HTML page as text, in the charset its `Content-Type` names (UTF-8 when it names none). */
    private suspend fun readPage(response: PageResponse): String {
        val type = response.header("Content-Type")?.toMediaTypeOrNull()
        if (type == null || "${type.type}/${type.subtype}" !in PAGE_TYPES) throw PageNotRead(PageNotRead.Why.NOT_A_PAGE)
        return String(readAtMost(response, limits.bytes), type.charset(Charsets.UTF_8)!!)
    }

    /** The body, read until its end; more than [max] bytes is given up as soon as it is read, without reading on. */
    private suspend fun readAtMost(response: PageResponse, max: Int): ByteArray {
        val body = ByteArrayOutputStream()
        val part = ByteArray(16 * 1024)
        while (true) {
            val count = response.read(part)
            if (count < 0) return body.toByteArray()
            if (body.size() + count > max) throw PageNotRead(PageNotRead.Why.TOO_LARGE)
            body.write(part, 0, count)
        }
    }

    private companion object {
        val REDIRECTS = setOf(301, 302, 303, 307, 308)
        val PAGE_TYPES = setOf("text/html", "application/xhtml+xml")

        /** The system's resolver, on a thread that may wait for it. */
        suspend fun lookUp(host: String): List<InetAddress> = withContext(Dispatchers.IO) { InetAddress.getAllByName(host).toList() }
    }
}
