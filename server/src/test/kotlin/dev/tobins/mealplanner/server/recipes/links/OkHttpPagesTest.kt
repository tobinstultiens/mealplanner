package dev.tobins.mealplanner.server.recipes.links

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.net.InetAddress
import java.net.ServerSocket
import java.net.UnknownHostException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The real transport (issue 537): it connects to the address it was given and does not look the name up itself. Tried
 * on this machine's loopback only, with a socket that takes the connection and closes it (the TLS that follows fails,
 * which is not what is tested); the name is one no resolver knows, so had it been looked up, nothing would connect.
 */
class OkHttpPagesTest {
    @Test
    fun theRequestGoesToTheCheckedAddressNotToTheName() {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { socket ->
            socket.soTimeout = 10_000
            val connected = CompletableFuture<InetAddress>()
            thread { runCatching { socket.accept().use { connected.complete(it.localAddress) } }.onFailure(connected::completeExceptionally) }

            val url = "https://recipes.invalid:${socket.localPort}/pasta".toHttpUrl()
            assertFailsWith<Exception> { runBlocking { OkHttpPages().open(url, listOf(InetAddress.getLoopbackAddress())).close() } }

            assertEquals(InetAddress.getLoopbackAddress(), connected.get(10, TimeUnit.SECONDS))
        }
    }

    @Test
    fun theResolverAnswersOnlyTheCheckedHost() {
        val addresses = listOf(InetAddress.getByName("93.184.215.14"))
        val dns = OkHttpPages.PinnedDns("recipes.example.org", addresses)
        assertEquals(addresses, dns.lookup("recipes.example.org"))
        assertFailsWith<UnknownHostException> { dns.lookup("internal.example.org") }
    }

    @Test
    fun theRequestHasNoCookieNoCredentialsAndAPlainUserAgent() {
        val request = OkHttpPages.request("https://recipes.example.org/pasta".toHttpUrl())
        assertEquals("GET", request.method)
        assertNull(request.header("Cookie"))
        assertNull(request.header("Authorization"))
        assertTrue(OkHttpPages.USER_AGENT.startsWith("MealPlanner/"), OkHttpPages.USER_AGENT)
        assertEquals(OkHttpPages.USER_AGENT, request.header("User-Agent"))
    }

    @Test
    fun theClientFollowsNoRedirectUsesNoProxyAndKeepsNoCookie() {
        val client = OkHttpPages.client()
        assertEquals(false, client.followRedirects)
        assertEquals(false, client.followSslRedirects)
        assertEquals(java.net.Proxy.NO_PROXY, client.proxy)
        assertEquals(okhttp3.CookieJar.NO_COOKIES, client.cookieJar)
        assertNull(client.cache)
    }
}
