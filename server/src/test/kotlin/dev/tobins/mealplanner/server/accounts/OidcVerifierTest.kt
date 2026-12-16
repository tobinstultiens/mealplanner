package dev.tobins.mealplanner.server.accounts

import com.auth0.jwt.JWTCreator
import kotlinx.coroutines.runBlocking
import java.security.KeyPair
import java.time.Instant
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The real token check against a tiny OpenID Connect provider: a discovery document and a
 * JWKS served over HTTP, and tokens signed with its key, as Authelia issues them.
 */
class OidcVerifierTest {
    private val provider = LocalProvider()
    private val other: KeyPair = LocalProvider.newKeys()
    private val issuer = provider.issuer

    @AfterTest
    fun stop() = provider.close()

    private fun token(
        signer: KeyPair? = null,
        iss: String = issuer,
        clientId: String = "mealplanner",
        expires: Instant = Instant.now().plusSeconds(300),
        claims: JWTCreator.Builder.() -> Unit = {},
    ): String = provider.token(signer, iss, clientId = clientId, expires = expires, claims = claims)

    @Test
    fun acceptsOnlyValidTokensForThisApp() = runBlocking {
        val verifier = OidcVerifier(issuer, "mealplanner")

        assertEquals("user-1", verifier.verify(token())?.subject)
        val issued = Instant.now().minusSeconds(60).truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
        assertEquals(issued, verifier.verify(provider.token(issued = issued))?.issuedAt, "when it was issued, for a login of the server (issue 578)")
        assertNull(verifier.verify(token(signer = other)), "signed with another key")
        assertNull(verifier.verify(token(iss = "https://elsewhere.example.org")), "another issuer")
        assertNull(verifier.verify(token(clientId = "homeassistant")), "issued to another app")
        assertNull(verifier.verify(token(expires = Instant.now().minusSeconds(120))), "expired")
        assertNull(verifier.verify("not a token"))
    }

    @Test
    fun namesComeFromUserinfoAndClientsGetTheEndpoints() = runBlocking {
        val verifier = OidcVerifier(issuer, "mealplanner")
        assertEquals(Identity("user-1", "tobins", "Tobin"), verifier.userinfo(token()))

        val config = verifier.clientConfig()
        assertEquals("$issuer/api/oidc/authorization", config.authorizationEndpoint)
        assertEquals("$issuer/api/oidc/token", config.tokenEndpoint)
        assertEquals("mealplanner", config.clientId)
    }

    @Test
    fun theGroupsComeFromTheSignedToken() = runBlocking {
        val verifier = OidcVerifier(issuer, "mealplanner")
        // As Authelia writes it with the groups scope and a claims policy that puts it in the access token.
        assertEquals(listOf("family", "mealplanner"), verifier.verify(token { withArrayClaim("groups", arrayOf("family", "mealplanner")) })?.groups)
        assertEquals(emptyList(), verifier.verify(token { withArrayClaim("groups", arrayOf<String>()) })?.groups)
        assertEquals(emptyList(), verifier.verify(token { withNullClaim("groups") })?.groups, "an empty list written as null is no groups")
        assertEquals(listOf("mealplanner"), verifier.verify(token { withClaim("groups", "mealplanner") })?.groups, "a single group as a string")
        // A token from before the scope was asked for, or without the claims policy: nothing to tell.
        assertNull(verifier.verify(token())?.groups)
        assertEquals("user-1", verifier.verify(token())?.subject)
        // The claim is read only from a token whose signature holds.
        assertNull(verifier.verify(token(signer = other) { withArrayClaim("groups", arrayOf("mealplanner")) }))
    }
}
