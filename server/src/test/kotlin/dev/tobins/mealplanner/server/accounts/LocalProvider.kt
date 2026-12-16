package dev.tobins.mealplanner.server.accounts

import com.auth0.jwt.JWT
import com.auth0.jwt.JWTCreator
import com.auth0.jwt.algorithms.Algorithm
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.time.Instant
import java.util.Base64

/**
 * A tiny OpenID Connect provider on localhost, for the real token check: a discovery document, a JWKS and a userinfo
 * endpoint served over HTTP, and access tokens signed with its key as Authelia issues them. [close] when done.
 */
class LocalProvider : AutoCloseable {
    private val keys: KeyPair = newKeys()
    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val issuer = "http://127.0.0.1:${server.address.port}"

    init {
        val publicKey = keys.public as RSAPublicKey
        fun b64(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes.dropWhile { it == 0.toByte() }.toByteArray())
        val jwks = """{"keys":[{"kty":"RSA","kid":"main","use":"sig","alg":"RS256","n":"${b64(publicKey.modulus.toByteArray())}","e":"${b64(publicKey.publicExponent.toByteArray())}"}]}"""
        val discovery = """{"issuer":"$issuer","authorization_endpoint":"$issuer/api/oidc/authorization","token_endpoint":"$issuer/api/oidc/token","userinfo_endpoint":"$issuer/api/oidc/userinfo","jwks_uri":"$issuer/jwks.json"}"""
        fun serve(path: String, body: () -> String) = server.createContext(path) { exchange ->
            val bytes = body().toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(if (path.endsWith("userinfo") && exchange.requestHeaders["Authorization"] == null) 401 else 200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        serve("/.well-known/openid-configuration") { discovery }
        serve("/jwks.json") { jwks }
        serve("/api/oidc/userinfo") { """{"sub":"user-1","preferred_username":"tobins","name":"Tobin"}""" }
        server.start()
    }

    /** An access token for [subject], signed with this provider's key or [signer] (another key: a forgery), as Authelia issues them. */
    fun token(
        signer: KeyPair? = null,
        iss: String = issuer,
        subject: String = "user-1",
        clientId: String = "mealplanner",
        issued: Instant = Instant.now(),
        expires: Instant = Instant.now().plusSeconds(300),
        claims: JWTCreator.Builder.() -> Unit = {},
    ): String = JWT.create()
        .withKeyId("main")
        .withIssuer(iss)
        .withSubject(subject)
        .withAudience(clientId)
        .withClaim("client_id", clientId)
        .withIssuedAt(issued)
        .withExpiresAt(expires)
        .apply(claims)
        .sign((signer ?: keys).let { Algorithm.RSA256(it.public as RSAPublicKey, it.private as RSAPrivateKey) })

    private var stopped = false

    /** Stops answering, as a provider that is down: no discovery, no keys. Once; later calls change nothing. */
    override fun close() {
        if (stopped) return
        stopped = true
        server.stop(0)
    }

    companion object {
        fun newKeys(): KeyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    }
}
