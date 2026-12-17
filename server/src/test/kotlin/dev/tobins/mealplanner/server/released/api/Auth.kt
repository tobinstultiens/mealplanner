// Frozen from v0.1.19 (79dfba64fb35973fadd50aa4b60eff919e7dcd66) by scripts/freeze-api.sh. Do not edit: freeze again after a release.
package dev.tobins.mealplanner.released.api

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

/**
 * How clients log in, from the public `GET /api/auth/config`: the OpenID Connect provider
 * (Authelia) and this app's client there. Clients use the authorization code flow with PKCE.
 */
@Serializable
data class AuthConfig(
    val issuer: String,
    val clientId: String,
    val authorizationEndpoint: String,
    val tokenEndpoint: String,
    val scopes: List<String>,
)

/**
 * The server's own login of one device (issue 578), from `POST /api/auth/login`: [token] is sent as the bearer token
 * from then on instead of the provider's access token, and lasts [days] since it was last used, renewed by every use.
 * It has no refresh token; once the server answers it 401, it has ended. `DELETE /api/auth/login` ends it.
 */
@Serializable
data class LoginToken(val token: String, val days: Int)

/**
 * The machine-readable `reason` next to the `error` sentence of the 403 a server answers to a valid login that may
 * not use it (`MEALPLANNER_OIDC_GROUP`), on every route. The app tells them apart by these, not by the wording.
 */
object LoginRefusal {
    /** The login says which groups the account is in, and the server's group is not among them. */
    const val NOT_IN_GROUP = "not_in_group"

    /**
     * The login says nothing about groups: made before the server asked for them (logging in again fixes it), or
     * the provider does not put them in its access tokens (only its owner can fix that).
     */
    const val NO_GROUPS = "no_groups"
}

/** The logged-in account, from `GET /api/me`. */
@Serializable
data class Me(
    val username: String?,
    val displayName: String?,
)

/**
 * Where an account's recipe bank comes from, set with `PUT /api/sync/cooking/repo`: a repository of its
 * own ([url]), the server's cooking site (no [url]), or nothing at all ([noSite]).
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class CookingRepoSetting(
    /** A git URL (https://… or git@…) of the account's own repository, or null for none of its own. */
    val url: String?,
    /**
     * With no [url]: true for no cooking site at all, false (what apps before it meant by no URL) for the
     * server's own, when it offers one ([CookingSyncStatus.serverSite]). Never sent when false, so a
     * server from before it, which refuses fields it does not know, still takes every other choice.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val noSite: Boolean = false,
)
