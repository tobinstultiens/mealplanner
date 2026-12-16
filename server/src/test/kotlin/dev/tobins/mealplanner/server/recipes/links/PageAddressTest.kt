package dev.tobins.mealplanner.server.recipes.links

import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Which written addresses the server fetches at all (issue 537), before any name is looked up. */
class PageAddressTest {
    @Test
    fun anHttpsAddressOfANameOnTheDefaultPortIsFetched() {
        assertEquals("https://recipes.example.org/pasta?x=1", PageAddress.of("  https://recipes.example.org/pasta?x=1 \n")?.toString())
        assertEquals("https://recipes.example.org/", PageAddress.of("https://recipes.example.org:443/")?.toString())
        assertEquals("https://xn--bcher-kva.example/", PageAddress.of("https://bücher.example/")?.toString(), "an international name, in ASCII")
        assertEquals("https://recipes.example.org/a", PageAddress.of("HTTPS://Recipes.Example.org/a")?.toString())
    }

    @Test
    fun everyOtherAddressIsRefused() {
        val refused = listOf(
            "http://recipes.example.org/pasta", // not https
            "ftp://recipes.example.org/", "file:///etc/passwd", "javascript:alert(1)", "recipes.example.org/pasta",
            "https://recipes.example.org:8443/", "https://recipes.example.org:80/", // another port
            "https://user@recipes.example.org/", "https://user:secret@recipes.example.org/", "https://@recipes.example.org/", // credentials
            "https://recipes.example.org\\@10.0.0.1/", "https://10.0.0.1#@recipes.example.org/",
            "https://127.0.0.1/", "https://10.0.0.1/", "https://169.254.169.254/latest/meta-data/", // IPv4 written as a number
            "https://2130706433/", "https://0x7f000001/", "https://0177.0.0.1/", "https://127.1/", "https://%31%32%37.0.0.1/",
            "https://[::1]/", "https://[fe80::1]/", "https://[::ffff:127.0.0.1]/", "https://[2a00:1450:4001:80e::200e]/", // IPv6
            "https://localhost/", "https://router/", "https://mealplanner/", // one label: only a local network answers it
            "https://recipes.example.org/a b", "https://recipes.example.org/\nGET", "", " ",
            "https://recipes.example.org/" + "a".repeat(PageAddress.MAX_LENGTH),
        )
        assertEquals(emptyList(), refused.filter { PageAddress.of(it) != null }, "let through")
    }

    @Test
    fun aRedirectIsReadAgainstThePageAndCheckedTheSameWay() {
        val from = "https://recipes.example.org/old/page".toHttpUrl()
        assertEquals("https://recipes.example.org/new", PageAddress.redirect(from, "/new").toString())
        assertEquals("https://recipes.example.org/old/next", PageAddress.redirect(from, "next").toString())
        assertEquals("https://www.example.org/x", PageAddress.redirect(from, "https://www.example.org/x").toString())
        assertEquals("https://cdn.example.org/y", PageAddress.redirect(from, "//cdn.example.org/y").toString())
        assertNull(PageAddress.redirect(from, "http://recipes.example.org/new"), "to http")
        assertNull(PageAddress.redirect(from, "https://127.0.0.1/"))
        assertNull(PageAddress.redirect(from, "https://admin:x@recipes.example.org/"))
        assertNull(PageAddress.redirect(from, "https://recipes.example.org:8080/"))
        assertNull(PageAddress.redirect(from, "//localhost/"))
    }
}
