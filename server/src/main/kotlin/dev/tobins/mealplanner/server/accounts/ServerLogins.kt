package dev.tobins.mealplanner.server.accounts

import dev.tobins.mealplanner.api.LoginToken
import dev.tobins.mealplanner.server.ConflictException
import dev.tobins.mealplanner.server.DatabaseBusyException
import org.slf4j.LoggerFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import java.time.Instant
import java.util.Base64

/**
 * The server's own logins (issue 578). The provider's refresh token lasts as long as the provider says (Authelia: 90
 * minutes), so an app that depended on it asked to log in again several times a day. Instead the app trades the provider's
 * access token, just after a login or a renewal, for a login of this server for that one device, which lasts [lifetime]
 * since it was last used and is renewed by every use; "Log out" ends it here.
 *
 * A token is `mpl.<selector>.<secret>`, both random. Only the selector and the SHA-256 of the secret are kept: the
 * secret has 256 random bits, so a fast hash is enough (there is nothing to guess), and nothing read from the database
 * or a backup logs in. The row is found by the selector, which tells nothing, and the hashes are compared in constant
 * time, so that how long a refusal takes says nothing about the secret.
 *
 * A login stands for the checks the provider's token passed when it was made: the account, and the server's group
 * ([group], `MEALPLANNER_OIDC_GROUP`), which it remembers. One made while the server let in another group, or any
 * account, ends when it is next used: the group's check applies to it from then on as to a new login. Being taken out
 * of the group at the provider does not end a login made before; the owner ends those (docs/deploy.md).
 */
class ServerLogins(
    private val store: ServerLoginStore,
    private val accounts: AccountStore,
    private val lifetime: Duration,
    private val group: String?,
    private val now: () -> Instant = Instant::now,
) {
    private val log = LoggerFactory.getLogger(ServerLogins::class.java)
    private val random = SecureRandom()

    /**
     * How long a login lasts after its last use was written: [lifetime], and [RENEW_EVERY] more, as the last use may have
     * come up to that long after the last write. So a login lasts at least [lifetime] after it was last used.
     */
    private val unusedFor = lifetime + RENEW_EVERY

    /**
     * A new login of [account] for the device that called, made from the provider's access token the call was made
     * with. Refused (409) for a call made with a server login, so that a stolen one cannot make others that outlive its
     * "Log out"; and for an access token issued more than [FRESH] ago, or that does not say when, so that an old access
     * token found somewhere gives an hour at most, as before, not [lifetime].
     */
    fun start(account: Account): LoginToken {
        if (account.login != null) throw ConflictException("A login of this server makes no other: log in with the login provider")
        val issued = account.issuedAt
        if (issued == null || Duration.between(issued, now()) > FRESH) {
            throw ConflictException("This access token is too old to make a login: renew it first")
        }
        val selector = randomText(SELECTOR_BYTES)
        val secret = randomText(SECRET_BYTES)
        store.insert(account.id, selector, hash(secret), group, now().epochSecond)
        return LoginToken("$PREFIX$selector.$secret", lifetime.toDays().toInt())
    }

    /**
     * The account [token] logs in, as of now, with the login renewed; null for a token that is no login of this server:
     * malformed, never made, ended, run out, of a group the server no longer lets in, or whose secret is not the one
     * made with its selector.
     */
    fun account(token: String): Account? {
        val (selector, secret) = parse(token) ?: return null
        val login = store.bySelector(selector) ?: return null
        if (!MessageDigest.isEqual(hash(secret), login.secretHash)) return null
        val at = now().epochSecond
        if (at - login.lastUsedAt > unusedFor.seconds) return null
        if (group != null && login.oidcGroup != group) {
            store.delete(login.id, login.userId)
            return null
        }
        val user = accounts.byId(login.userId) ?: return null
        renew(login.id, login.userId, login.lastUsedAt, at)
        return Account(user.id, user.subject.orEmpty(), user.username, user.displayName, login = login.id)
    }

    /** Ends login [login] of account [accountId], "Log out" on that device; the account's other logins stay. */
    fun end(accountId: Long, login: Long) = store.delete(login, accountId)

    /** Forgets the logins no device used for [lifetime]: they log in no more, and only take room. */
    fun expire(): Long = store.deleteUnusedSince(now().epochSecond - unusedFor.seconds)

    /**
     * Moves the login's last use to [at] when it was last moved [RENEW_EVERY] or longer ago, so that a device using the
     * app all day writes once an hour, not on every request. A write that cannot get its turn is left for the next
     * request: the login is valid, and the request must not fail for want of a renewal.
     */
    private fun renew(id: Long, userId: Long, lastUsedAt: Long, at: Long) {
        if (at - lastUsedAt < RENEW_EVERY.seconds) return
        try {
            store.renew(id, userId, at, at - unusedFor.seconds)
        } catch (e: DatabaseBusyException) {
            log.warn("A login was not renewed, as the database was busy: ${e.message}")
        }
    }

    /** The selector and secret of a token of this server; null for any other text. */
    private fun parse(token: String): Pair<String, String>? {
        if (!isServerLogin(token)) return null
        val parts = token.removePrefix(PREFIX).split('.')
        if (parts.size != 2 || parts.any { it.isEmpty() || !it.all(::isTokenChar) }) return null
        return parts[0] to parts[1]
    }

    private fun randomText(bytes: Int): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(bytes).also(random::nextBytes))

    private fun hash(secret: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(secret.toByteArray())

    companion object {
        /** What every token of this server starts with; a provider's JWT starts with `eyJ`. */
        private const val PREFIX = "mpl."

        /** 96 bits: enough that two logins never get the same one; it finds the row and is no secret. */
        private const val SELECTOR_BYTES = 12

        /** 256 bits: what guards the login. */
        private const val SECRET_BYTES = 32

        /** How old an access token may be to make a login: the app trades it at once after the login or a renewal. */
        val FRESH: Duration = Duration.ofMinutes(10)

        /** How often a login's last use is written at most. */
        val RENEW_EVERY: Duration = Duration.ofHours(1)

        /** The length of a login when `MEALPLANNER_LOGIN_DAYS` does not say: the owner's choice in issue 578. */
        val LIFETIME: Duration = Duration.ofDays(90)

        /** Whether [token] is meant as a login of this server, not as a provider's access token. */
        fun isServerLogin(token: String) = token.startsWith(PREFIX)

        private fun isTokenChar(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '-' || c == '_'
    }
}
