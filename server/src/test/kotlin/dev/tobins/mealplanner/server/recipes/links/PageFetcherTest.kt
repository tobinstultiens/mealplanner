package dev.tobins.mealplanner.server.recipes.links

import dev.tobins.mealplanner.server.recipes.links.PageNotRead.Why
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.net.InetAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Fetching a linked page (issue 537) on [FakePages]: names resolve to the addresses a test gives and pages are the tests'
 * own, so nothing reaches the network; time is the test's clock.
 */
class PageFetcherTest {
    private val net = FakePages()
    private val site = "https://recipes.example.org/pasta"

    private suspend fun refusal(url: String = site, fetcher: PageFetcher = net.fetcher()): Why =
        assertFailsWith<PageNotRead> { fetcher.fetch(url) }.why

    @Test
    fun aPageOfAPublicNameIsFetchedFromTheAddressesThatWereChecked() = runTest {
        net.name("recipes.example.org", "93.184.215.14", "2a00:1450:4001:80e::200e")
        net.html(site, "<html>Pasta</html>")

        val page = net.fetcher().fetch(site)

        assertEquals("<html>Pasta</html>", page.html)
        assertEquals(listOf("recipes.example.org"), net.lookedUp, "looked up once")
        assertEquals(listOf(site to listOf(InetAddress.getByName("93.184.215.14"), InetAddress.getByName("2a00:1450:4001:80e::200e"))), net.asked)
    }

    @Test
    fun aNameThatResolvesToAPrivateOrLocalAddressIsRefusedBeforeAnythingIsAsked() = runTest {
        for (address in listOf("127.0.0.1", "10.1.2.3", "192.168.1.1", "172.20.0.5", "169.254.169.254", "100.64.0.1", "::1", "fd00::1", "fe80::1", "::ffff:10.0.0.1")) {
            net.name("recipes.example.org", address)
            net.html(site, "<html>secret</html>")
            assertEquals(Why.NOT_PUBLIC, refusal(), address)
        }
        assertEquals(emptyList(), net.asked)
    }

    @Test
    fun aNameWithOnePrivateAddressAmongPublicOnesIsRefused() = runTest {
        net.name("recipes.example.org", "93.184.215.14", "10.0.0.7")
        net.html(site, "<html>Pasta</html>")
        assertEquals(Why.NOT_PUBLIC, refusal())
        assertEquals(emptyList(), net.asked)
    }

    @Test
    fun anAddressTheServerDoesNotFetchIsRefusedWithoutALookup() = runTest {
        for (url in listOf("http://recipes.example.org/pasta", "https://127.0.0.1/", "https://[::1]/", "https://user@recipes.example.org/", "https://recipes.example.org:8443/", "https://localhost/")) {
            assertEquals(Why.ADDRESS, refusal(url), url)
        }
        assertEquals(emptyList(), net.lookedUp)
    }

    @Test
    fun anUnknownNameIsRefused() = runTest {
        assertEquals(Why.UNKNOWN_HOST, refusal())
    }

    @Test
    fun redirectsAreFollowedOneAtATimeEachNewAddressChecked() = runTest {
        net.name("example.org", "93.184.215.14")
        net.name("www.example.org", "93.184.215.15")
        net.redirect("https://example.org/pasta", "https://www.example.org/pasta")
        net.redirect("https://www.example.org/pasta", "/pasta/", status = 308)
        net.html("https://www.example.org/pasta/", "<html>Pasta</html>")

        val page = net.fetcher().fetch("https://example.org/pasta")

        assertEquals("https://www.example.org/pasta/", page.url.toString())
        assertEquals(listOf("example.org", "www.example.org", "www.example.org"), net.lookedUp)
        assertEquals(listOf("https://example.org/pasta", "https://www.example.org/pasta", "https://www.example.org/pasta/"), net.asked.map { it.first })
    }

    @Test
    fun aRedirectToAPrivateAddressEndsTheFetch() = runTest {
        net.name("recipes.example.org", "93.184.215.14")
        net.name("internal.example.org", "192.168.1.20")
        net.redirect(site, "https://internal.example.org/admin")
        net.html("https://internal.example.org/admin", "<html>secret</html>")
        assertEquals(Why.NOT_PUBLIC, refusal())
        assertEquals(listOf(site), net.asked.map { it.first }, "the private one is never asked")
    }

    @Test
    fun aRedirectToHttpToAnAddressWrittenAsANumberOrWithoutALocationEndsTheFetch() = runTest {
        net.name("recipes.example.org", "93.184.215.14")
        for (location in listOf("http://recipes.example.org/pasta", "https://169.254.169.254/latest/meta-data/", "https://[::1]/", "https://admin:x@recipes.example.org/", null)) {
            net.page(site, FakePages.Page(status = 302, headers = listOfNotNull(location?.let { "Location" to it }).toMap()))
            assertEquals(Why.ADDRESS, refusal(), location)
        }
        assertEquals(List(5) { site }, net.asked.map { it.first })
    }

    @Test
    fun aChainOfRedirectsLongerThanTheLimitIsGivenUp() = runTest {
        net.name("recipes.example.org", "93.184.215.14")
        for (i in 0..9) net.redirect("https://recipes.example.org/$i", "/${i + 1}")
        net.html("https://recipes.example.org/4", "<html>Too far</html>")
        net.html("https://recipes.example.org/3", "<html>Close enough</html>")

        assertEquals(Why.TOO_MANY_REDIRECTS, refusal("https://recipes.example.org/0", net.fetcher(PageFetcher.Limits(redirects = 2))))
        assertEquals(3, net.asked.size)
        assertEquals("<html>Close enough</html>", net.fetcher().fetch("https://recipes.example.org/0").html, "three redirects are followed")
    }

    @Test
    fun aPageLargerThanTheLimitIsGivenUpAsItIsReadWhateverItsLengthSays() = runTest {
        net.name("recipes.example.org", "93.184.215.14")
        val part = ByteArray(16 * 1024) { 'a'.code.toByte() }
        net.page(site, FakePages.Page(headers = mapOf("Content-Type" to "text/html", "Content-Length" to "1000"), parts = generateSequence { part }))

        assertEquals(Why.TOO_LARGE, refusal(fetcher = net.fetcher(PageFetcher.Limits(bytes = 100_000))))
        assertTrue(net.bytesRead <= 100_000 + part.size, "stops reading at the limit: ${net.bytesRead} bytes read")
    }

    @Test
    fun aPageJustUnderTheLimitIsRead() = runTest {
        net.name("recipes.example.org", "93.184.215.14")
        net.page(site, FakePages.Page(parts = sequenceOf(ByteArray(10_000) { 'a'.code.toByte() })))
        assertEquals(10_000, net.fetcher(PageFetcher.Limits(bytes = 10_000)).fetch(site).html.length)
    }

    @Test
    fun aSlowPageIsGivenUpAtTheTimeLimitOfTheWholeFetch() = runTest {
        net.name("recipes.example.org", "93.184.215.14")
        // A part every 5 s: each in time for a per-read limit, the whole far past the fetch's.
        net.page(site, FakePages.Page(parts = generateSequence { "<p>".toByteArray() }, partEvery = 5.seconds))
        assertEquals(Why.TIMED_OUT, refusal())
        assertEquals(15.seconds, currentTime.milliseconds)
    }

    @Test
    fun aSiteThatNeverAnswersOrStopsSendingIsGivenUp() = runTest {
        net.name("recipes.example.org", "93.184.215.14")
        net.page(site, FakePages.Page(headersAfter = 10.minutes))
        assertEquals(Why.TIMED_OUT, refusal())
        net.page(site, FakePages.Page(parts = sequenceOf("<p>".toByteArray()), partEvery = Duration.INFINITE))
        assertEquals(Why.TIMED_OUT, refusal())
    }

    @Test
    fun theTimeLimitCountsTheRedirectsToo() = runTest {
        net.name("recipes.example.org", "93.184.215.14")
        net.page(site, FakePages.Page(status = 301, headers = mapOf("Location" to "/a"), headersAfter = 8.seconds))
        net.page("https://recipes.example.org/a", FakePages.Page(parts = sequenceOf("<p>".toByteArray()), headersAfter = 8.seconds))
        assertEquals(Why.TIMED_OUT, refusal())
    }

    @Test
    fun onlyAnHtmlPageThatAnsweredOkIsRead() = runTest {
        net.name("recipes.example.org", "93.184.215.14")
        for (type in listOf("application/json", "image/jpeg", "application/pdf", "text/plain", "")) {
            net.page(site, FakePages.Page(headers = mapOf("Content-Type" to type), parts = sequenceOf("{}".toByteArray())))
            assertEquals(Why.NOT_A_PAGE, refusal(), type)
        }
        net.page(site, FakePages.Page(headers = emptyMap(), parts = sequenceOf("<p>".toByteArray())))
        assertEquals(Why.NOT_A_PAGE, refusal(), "no type")
        for (status in listOf(404, 500, 403, 304, 204)) {
            net.page(site, FakePages.Page(status = status, parts = sequenceOf("<p>".toByteArray())))
            assertEquals(Why.STATUS, refusal(), "$status")
        }
        net.page(site, FakePages.Page(headers = mapOf("Content-Type" to "application/xhtml+xml"), parts = sequenceOf("<p/>".toByteArray())))
        assertEquals("<p/>", net.fetcher().fetch(site).html)
    }

    @Test
    fun theBodyIsReadInTheCharsetThePageNames() = runTest {
        net.name("recipes.example.org", "93.184.215.14")
        net.page(site, FakePages.Page(headers = mapOf("Content-Type" to "text/html; charset=ISO-8859-1"), parts = sequenceOf("Crème brûlée".toByteArray(Charsets.ISO_8859_1))))
        assertEquals("Crème brûlée", net.fetcher().fetch(site).html)
        net.page(site, FakePages.Page(headers = mapOf("Content-Type" to "text/html"), parts = sequenceOf("Crème brûlée".toByteArray())))
        assertEquals("Crème brûlée", net.fetcher().fetch(site).html, "UTF-8 when it names none")
    }

    @Test
    fun aFailingConnectionIsAPlainRefusal() = runTest {
        net.name("recipes.example.org", "93.184.215.14")
        val failing = PageFetcher({ _, _ -> throw IOException("Failed to connect to /10.0.0.1:443") }, net.resolve)
        assertEquals(Why.NO_ANSWER, refusal(fetcher = failing))
        val broken = PageFetcher({ _, _ -> error("something unforeseen at 10.0.0.1") }, net.resolve)
        assertEquals(Why.NO_ANSWER, refusal(fetcher = broken))
    }

}
