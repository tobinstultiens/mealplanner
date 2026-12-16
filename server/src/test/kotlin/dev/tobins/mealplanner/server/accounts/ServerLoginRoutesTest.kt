package dev.tobins.mealplanner.server.accounts

import dev.tobins.mealplanner.api.LoginToken
import dev.tobins.mealplanner.api.Me
import dev.tobins.mealplanner.server.ServerConfig
import dev.tobins.mealplanner.server.module
import dev.tobins.mealplanner.server.openDatabase
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.time.Duration
import java.time.Instant
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * The server's own login (issue 578) end to end, with access tokens signed by a provider on localhost and checked as the
 * server checks Authelia's: made from one, it goes on without the provider for 90 days since its last use.
 */
class ServerLoginRoutesTest {
    private val provider = LocalProvider()

    /** The server's time for its logins; a test moves it. */
    private var now = Instant.now()

    @AfterTest
    fun stop() = provider.close()

    private fun ApplicationTestBuilder.start(group: String? = null): HttpClient {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null, oidcIssuer = provider.issuer, oidcGroup = group)
        application {
            module(
                config, openDatabase(config.databaseUrl).second, offerSources = emptyList(), priceSource = null,
                verifier = OidcVerifier(provider.issuer, config.oidcClientId), now = { now },
            )
        }
        return createClient { install(ContentNegotiation) { json() } }
    }

    private suspend fun HttpClient.logIn(accessToken: String = provider.token()): LoginToken =
        post("/api/auth/login") { bearerAuth(accessToken) }.also { assertEquals(HttpStatusCode.OK, it.status) }.body()

    private suspend fun HttpClient.me(token: String) = get("/api/me") { bearerAuth(token) }

    @Test
    fun aLoginOfTheServerGoesOnAfterTheProviderWouldNoLongerRenewIt() = testApplication {
        val http = start()
        val login = http.logIn()
        assertEquals(90, login.days)
        assertEquals("tobins", http.me(login.token).body<Me>().username)

        // The provider is gone (its refresh token ran out, or it is down): its access tokens no longer pass, and are not needed.
        provider.close()
        assertEquals(HttpStatusCode.Unauthorized, http.me(provider.token(expires = Instant.now().minusSeconds(120))).status)
        assertEquals(HttpStatusCode.OK, http.me(login.token).status)
        // Used every few weeks, for most of a year.
        repeat(3) {
            now += Duration.ofDays(89)
            assertEquals("tobins", http.me(login.token).body<Me>().username)
        }
        // Ninety days without a use, and an hour more: it has ended.
        now += Duration.ofDays(90) + Duration.ofHours(1) + Duration.ofSeconds(1)
        assertEquals(HttpStatusCode.Unauthorized, http.me(login.token).status)
    }

    @Test
    fun logOutEndsTheLoginOfThatDeviceOnly() = testApplication {
        val http = start()
        val phone = http.logIn().token
        val browser = http.logIn().token
        assertTrue(phone != browser, "each device has a login of its own")

        assertEquals(HttpStatusCode.NoContent, http.delete("/api/auth/login") { bearerAuth(phone) }.status)
        assertEquals(HttpStatusCode.Unauthorized, http.me(phone).status)
        assertEquals(HttpStatusCode.Unauthorized, http.delete("/api/auth/login") { bearerAuth(phone) }.status, "ended once")
        assertEquals(HttpStatusCode.OK, http.me(browser).status, "the account's other device stays logged in")

        // Called with the provider's access token, as an app from before this does not: there is no login of the server to end.
        assertEquals(HttpStatusCode.NoContent, http.delete("/api/auth/login") { bearerAuth(provider.token()) }.status)
        assertEquals(HttpStatusCode.OK, http.me(browser).status)
    }

    @Test
    fun onlyAFreshAccessTokenOfTheProviderMakesALogin() = testApplication {
        val http = start()
        // An access token still valid, but issued twenty minutes ago: found somewhere, it gives what it gave before, no more.
        val old = provider.token(issued = Instant.now().minusSeconds(20 * 60))
        assertEquals(HttpStatusCode.OK, http.me(old).status)
        assertEquals(HttpStatusCode.Conflict, http.post("/api/auth/login") { bearerAuth(old) }.status)
        // A forged one is refused as always, and a login of the server makes no other.
        assertEquals(HttpStatusCode.Unauthorized, http.post("/api/auth/login") { bearerAuth(provider.token(signer = LocalProvider.newKeys())) }.status)
        val login = http.logIn().token
        assertEquals(HttpStatusCode.Conflict, http.post("/api/auth/login") { bearerAuth(login) }.status)
    }

    @Test
    fun theLengthOfALoginIsASettingOfWholeDays() {
        assertEquals(Duration.ofDays(90), ServerConfig.fromEnv(emptyMap()).loginLifetime)
        assertEquals(Duration.ofDays(90), ServerConfig.fromEnv(mapOf("MEALPLANNER_LOGIN_DAYS" to " ")).loginLifetime, "blank is unset")
        assertEquals(Duration.ofDays(30), ServerConfig.fromEnv(mapOf("MEALPLANNER_LOGIN_DAYS" to " 30 ")).loginLifetime)
        for (wrong in listOf("0", "-1", "1.5", "90d")) {
            assertFailsWith<IllegalArgumentException>(wrong) { ServerConfig.fromEnv(mapOf("MEALPLANNER_LOGIN_DAYS" to wrong)) }
        }
    }

    @Test
    fun theServersGroupIsCheckedWhenTheLoginIsMade() = testApplication {
        val http = start(group = "mealplanner")
        val outside = http.post("/api/auth/login") { bearerAuth(provider.token { withArrayClaim("groups", arrayOf("family")) }) }
        assertEquals(HttpStatusCode.Forbidden, outside.status)
        assertTrue("not_in_group" in outside.body<String>())
        val member = http.logIn(provider.token { withArrayClaim("groups", arrayOf("mealplanner")) }).token
        provider.close()
        assertEquals(HttpStatusCode.OK, http.me(member).status, "a member's login goes on without the provider")
    }
}
