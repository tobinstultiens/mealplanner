package dev.tobins.mealplanner.server.recipes.links

import dev.tobins.mealplanner.api.LinkedRecipe
import dev.tobins.mealplanner.api.RecipeLinkInput
import dev.tobins.mealplanner.api.RecipeLinkReason
import dev.tobins.mealplanner.server.ServerConfig
import dev.tobins.mealplanner.server.TestTokens
import dev.tobins.mealplanner.server.module
import dev.tobins.mealplanner.server.openDatabase
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * `POST /api/recipes/link` (issue 537) on [FakePages]: only an account asks, what fails says nothing of the server's
 * network or of the page, an account's asks are limited, and a server can be set not to read links.
 */
class RecipeLinkApiTest {
    private val net = FakePages()
    private var now = Instant.parse("2026-12-16T12:00:00Z")
    private val site = "https://recipes.example.org/pasta"
    private val recipePage = """
        <html><head><script type="application/ld+json">
        {"@type": "Recipe", "name": "Pasta", "recipeYield": 2, "totalTime": "PT20M", "recipeIngredient": ["200 g pasta"], "recipeInstructions": "Boil it."}
        </script></head></html>
    """.trimIndent()

    private fun ApplicationTestBuilder.start(links: RecipeLinks? = RecipeLinks(net.fetcher(), now = { now })): HttpClient {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        application {
            module(config, openDatabase(config.databaseUrl).second, offerSources = emptyList(), priceSource = null, generator = null, verifier = TestTokens, links = links)
        }
        return createClient { install(ContentNegotiation) { json() } }
    }

    private suspend fun HttpClient.read(url: String, token: String? = "t"): HttpResponse = post("/api/recipes/link") {
        token?.let(::bearerAuth)
        contentType(ContentType.Application.Json)
        setBody(RecipeLinkInput(url))
    }

    @Test
    fun anAccountGetsTheRecipeOfALinkedPageAndNothingIsSaved() = testApplication {
        net.name("recipes.example.org", "93.184.215.14")
        net.html(site, recipePage)
        val http = start()

        val response = http.read(site)

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(LinkedRecipe("Pasta", 2, 20, listOf("200 g pasta"), "Boil it."), response.body<LinkedRecipe>())
        assertEquals("[]", http.get("/api/recipes") { bearerAuth("t") }.bodyAsText(), "a read saves no recipe")
    }

    @Test
    fun withoutALoginNothingIsFetched() = testApplication {
        net.name("recipes.example.org", "93.184.215.14")
        net.html(site, recipePage)
        val http = start()
        assertEquals(HttpStatusCode.Unauthorized, http.read(site, token = null).status)
        assertEquals(HttpStatusCode.Unauthorized, http.read(site, token = "nope").status)
        assertEquals(emptyList(), net.lookedUp)
        assertEquals(emptyList(), net.asked)
    }

    @Test
    fun aPageWithoutRecipeDataSaysSo() = testApplication {
        net.name("recipes.example.org", "93.184.215.14")
        net.html(site, "<html><h1>Pasta</h1><p>200 g pasta</p></html>")
        val response = start().read(site)
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(RecipeLinkReason.NO_RECIPE, response.body<Map<String, String>>()["reason"])
    }

    @Test
    fun everyPageThatIsNotFetchedGetsTheSameAnswerWithNothingOfTheNetworkOrThePage() = testApplication {
        net.name("recipes.example.org", "93.184.215.14")
        net.name("internal.example.org", "192.168.1.20")
        net.name("metadata.example.org", "169.254.169.254")
        net.redirect(site, "https://internal.example.org/admin")
        net.html("https://internal.example.org/admin", "<html>router admin</html>")
        net.html("https://metadata.example.org/latest", "<html>secret-token</html>")
        net.page("https://recipes.example.org/gone", FakePages.Page(status = 404, parts = sequenceOf("<html>Not here</html>".toByteArray())))
        net.page("https://recipes.example.org/big", FakePages.Page(parts = generateSequence { ByteArray(16 * 1024) }))
        val http = start()

        val answers = listOf(
            site, // a redirect to a private address
            "https://internal.example.org/admin", // a name that resolves to a private address
            "https://metadata.example.org/latest", // to the link-local metadata address
            "https://10.0.0.1/", "https://[::1]/", "http://recipes.example.org/pasta", "https://user@recipes.example.org/", // refused as written
            "https://unknown.example.org/", // no such name
            "https://recipes.example.org/gone", // 404
            "https://recipes.example.org/big", // too large
        ).map { url -> http.read(url).let { it.status to it.bodyAsText() } }

        val expected = HttpStatusCode.UnprocessableEntity to """{"error":"The page could not be read; paste the recipe's text instead.","reason":"${RecipeLinkReason.NOT_READ}"}"""
        assertEquals(List(answers.size) { expected }, answers)
        assertEquals(listOf(site, "https://recipes.example.org/gone", "https://recipes.example.org/big"), net.asked.map { it.first }, "no refused address was asked")
    }

    @Test
    fun anAccountAsksAtMostTenLinksInTenMinutesAndAnotherAccountIsNotLimitedByIt() = testApplication {
        net.name("recipes.example.org", "93.184.215.14")
        net.html(site, recipePage)
        val http = start()

        repeat(RecipeLinks.PER_WINDOW) { assertEquals(HttpStatusCode.OK, http.read(site).status) }
        val refused = http.read(site)
        assertEquals(HttpStatusCode.TooManyRequests, refused.status)
        assertEquals(RecipeLinkReason.BUSY, refused.body<Map<String, String>>()["reason"])
        assertEquals("600", refused.headers[HttpHeaders.RetryAfter])
        assertEquals(RecipeLinks.PER_WINDOW, net.asked.size, "the refused ask fetched nothing")

        assertEquals(HttpStatusCode.OK, http.read(site, token = "bob").status, "another account's limit is its own")

        now = now.plus(RecipeLinks.WINDOW)
        assertEquals(HttpStatusCode.OK, http.read(site).status, "the window has passed")
    }

    @Test
    fun aServerSetNotToReadLinksSaysSoAndFetchesNothing() = testApplication {
        val http = start(links = null)
        val response = http.read(site)
        assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
        assertEquals(RecipeLinkReason.OFF, response.body<Map<String, String>>()["reason"])
    }

    @Test
    fun linksAreReadUnlessTheSettingIsOff() {
        assertTrue(ServerConfig.fromEnv(emptyMap()).readLinks)
        assertTrue(ServerConfig.fromEnv(mapOf("MEALPLANNER_READ_LINKS" to "on")).readLinks)
        for (off in listOf("off", "OFF", "false", "0", " off ")) assertFalse(ServerConfig.fromEnv(mapOf("MEALPLANNER_READ_LINKS" to off)).readLinks, off)
        assertFalse(ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null).readLinks, "off in tests, so none reaches a site")
        assertNull(RecipeLinks.ofSetting(false))
    }
}
