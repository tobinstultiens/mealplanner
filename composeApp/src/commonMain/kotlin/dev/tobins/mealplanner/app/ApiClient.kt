package dev.tobins.mealplanner.app

import dev.tobins.mealplanner.api.LoginRefusal
import dev.tobins.mealplanner.app.accounts.Session
import dev.tobins.mealplanner.app.ui.failedFrom
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.plugins.HttpResponseValidator
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.auth.Auth
import io.ktor.client.plugins.auth.providers.BearerTokens
import io.ktor.client.plugins.auth.providers.bearer
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** A 403 the server answered to the login itself, not to what was asked: the access token it was sent with, and why. */
private class LoginRefused(val token: String?, val reason: String, val detail: String?)

/**
 * The [LoginRefused] of [cause]; null for any other failure. The reason is in the body, as
 * `{"error": "...", "reason": "not_in_group"}`, with an optional `detail` ([LoginRefusal.WAITING_FOR_APPROVAL]).
 */
private suspend fun loginRefusal(cause: Throwable): LoginRefused? {
    if (cause !is ClientRequestException || cause.response.status != HttpStatusCode.Forbidden) return null
    val failed = failedFrom(cause)
    val reason = failed.reason?.takeIf { it == LoginRefusal.NOT_IN_GROUP || it == LoginRefusal.NO_GROUPS } ?: return null
    return LoginRefused(cause.response.call.request.headers[HttpHeaders.Authorization]?.removePrefix("Bearer "), reason, failed.detail)
}

/** Gives this request [ApiClient.LONG_ANSWER_LIMIT] in place of the usual one: a call whose job takes a minute or two before it answers. */
internal fun HttpRequestBuilder.longJob() = timeout {
    requestTimeoutMillis = ApiClient.LONG_ANSWER_LIMIT.inWholeMilliseconds
    socketTimeoutMillis = ApiClient.LONG_ANSWER_LIMIT.inWholeMilliseconds
}

/** Where the server is. */
data class ServerSettings(val url: String)

/**
 * Ktor's default JSON settings, but tolerant of what this app version does not know, so the server
 * can grow a response without breaking installed apps: a field it does not know is skipped
 * (`ignoreUnknownKeys`), and an enum value it does not know becomes the field's default
 * (`coerceInputValues`). A field of an enum type without a default still fails on an unknown
 * value, and so does an enum inside a list or a map, which coercion does not reach: enum fields
 * added from now on need a default (or are nullable, `= null`), and a new value of an enum that
 * is already in use waits for a release (README, "API compatibility").
 */
private val lenientJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    encodeDefaults = true
    isLenient = true
    allowSpecialFloatingPointValues = true
    allowStructuredMapKeys = true
    prettyPrint = false
    useArrayPolymorphism = false
}

/**
 * Talks to the meal planner server as the logged-in account. Calls throw on network errors (an
 * IOException on every platform), on no answer within [ANSWER_LIMIT] and on non-2xx responses. An expired access token is renewed with
 * [refresh], which is told the access token the server refused, and the call retried. A login the
 * server refuses as such ([LoginRefusal], a 403) is told to [loginRefused], with the access token it
 * was refused for, the reason and its detail, if any; the call fails all the same.
 */
class ApiClient(
    settings: ServerSettings,
    session: Session? = null,
    engine: HttpClientEngine? = null,
    loginRefused: suspend (refused: String?, reason: String, detail: String?) -> Unit = { _, _, _ -> },
    refresh: suspend (refused: String?) -> Session? = { null },
) {
    private val setUp: HttpClientConfig<*>.() -> Unit = {
        expectSuccess = true
        HttpResponseValidator {
            handleResponseExceptionWithRequest { cause, _ ->
                // A request that cannot reach the server fails as an IOException on every platform, the
                // lost connection the screens catch; the login's renewal fails through here too (connectionFailure).
                connectionFailure(cause)?.let { throw it }
                // Told with the token the request was sent with, which a renewal meanwhile may have replaced.
                loginRefusal(cause)?.let { loginRefused(it.token, it.reason, it.detail) }
            }
        }
        install(ContentNegotiation) { json(lenientJson) }
        install(HttpTimeout) {
            // One limit for the whole call and, on Android, for OkHttp's reading, which would cut it at 10 s; connecting has
            // its own, shorter one (CONNECT_LIMIT).
            requestTimeoutMillis = ANSWER_LIMIT.inWholeMilliseconds
            connectTimeoutMillis = CONNECT_LIMIT.inWholeMilliseconds
            socketTimeoutMillis = ANSWER_LIMIT.inWholeMilliseconds
        }
        if (session != null) {
            install(Auth) {
                bearer {
                    loadTokens { BearerTokens(session.accessToken, session.refreshToken) }
                    refreshTokens { refresh(oldTokens?.accessToken)?.let { BearerTokens(it.accessToken, it.refreshToken) } }
                    sendWithoutRequest { true }
                }
            }
        }
        defaultRequest { url(settings.url.trimEnd('/') + "/") }
    }

    /** What every call of a feature's package (`PlanCalls.kt`, ...) is made with; they are extensions of this class. */
    internal val http = if (engine == null) HttpClient(setUp) else HttpClient(engine, setUp)

    /**
     * What [request] answers, or null when the server has no such route: a server from before it
     * answers 404 without an error, as Ktor does for any path it does not know, where the route's own
     * 404 says what was not found. The caller then does what it did before the route.
     */
    internal suspend fun <T : Any> unlessUnknown(request: suspend () -> T): T? = try {
        request()
    } catch (e: ClientRequestException) {
        if (e.response.status != HttpStatusCode.NotFound || saysWhy(e.response.bodyAsText())) throw e
        null
    }

    /** Whether [body] is the server's own explanation of an error, `{"error": "..."}`. */
    private fun saysWhy(body: String): Boolean =
        runCatching { (Json.parseToJsonElement(body) as? JsonObject)?.containsKey("error") == true }.getOrDefault(false)

    fun close() = http.close()

    companion object {
        /**
         * How long a call waits for the server's answer, on Android and on the web alike (issue 437, the owner's "30 s"): a
         * server that was only slow or stopped for a while is waited for, and a change that still gets no answer in that time
         * fails as [HttpRequestTimeoutException][io.ktor.client.plugins.HttpRequestTimeoutException], which the screens tell
         * apart from a server that could not be reached ([dev.tobins.mealplanner.app.ui.Load.Failed.timedOut]).
         */
        val ANSWER_LIMIT: Duration = 30.seconds

        /**
         * How long a call may take to connect to the server, on Android (the web's fetch has no limit of its own for it): the
         * 10 s OkHttp had. It must stay below [ANSWER_LIMIT], which starts first: a server that cannot be connected to then
         * fails as a `ConnectTimeoutException`, which is said as "could not be reached" as nothing was sent. With the two
         * alike the call's limit would run out first, and the app would say the change may have been saved.
         */
        val CONNECT_LIMIT: Duration = 10.seconds

        /** The limit of the few calls that do a long job before they answer: writing a recipe, fetching the stores, syncing the cooking site. */
        val LONG_ANSWER_LIMIT: Duration = 4.minutes
    }
}
