package dev.tobins.mealplanner.server.recipes.links

import okhttp3.HttpUrl
import java.io.Closeable
import java.net.InetAddress

/**
 * One request for a page, as [PageFetcher] makes it: the network, which a test replaces with pages it writes itself.
 * [OkHttpPages] is the real one.
 */
fun interface PageTransport {
    /**
     * Asks for [url] once and answers as soon as the headers are in, connected to one of [addresses] and to no other: the
     * name is not looked up again, as it could answer differently the second time. No redirect is followed, no cookie
     * and no credentials are sent. Throws when there is no answer.
     */
    suspend fun open(url: HttpUrl, addresses: List<InetAddress>): PageResponse
}

/** The answer to a [PageTransport.open]: its status and headers, and its body, read a part at a time. */
interface PageResponse : Closeable {
    val status: Int

    fun header(name: String): String?

    /** Reads the next part of the body into [into] and gives how many bytes it is; -1 at the end. */
    suspend fun read(into: ByteArray): Int

    /** Ends the answer, also one not read to its end. */
    override fun close()
}
