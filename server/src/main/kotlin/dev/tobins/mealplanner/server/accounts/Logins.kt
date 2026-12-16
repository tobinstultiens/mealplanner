package dev.tobins.mealplanner.server.accounts

import dev.tobins.mealplanner.server.db.AppUser
import java.time.Instant

/** Who a valid access token belongs to, as the identity provider describes them. */
data class Identity(
    /** The token's `sub`: stable for the account, never reused. */
    val subject: String,
    val username: String? = null,
    val displayName: String? = null,
    /** The token's `groups` claim; null when it has none at all, which is not the same as being in no group. */
    val groups: List<String>? = null,
    /** When the provider issued the token (`iat`); null when it does not say. */
    val issuedAt: Instant? = null,
)

/** A logged-in account: the principal of every authenticated call. */
data class Account(
    val id: Long,
    val subject: String,
    val username: String?,
    val displayName: String?,
    /** The server's own login the call was made with ([ServerLogins], issue 578); null for an access token of the provider. */
    val login: Long? = null,
    /** When the provider issued the access token the call was made with ([Identity.issuedAt]); null for a server login. */
    val issuedAt: Instant? = null,
)

/** Logging in: an identity the provider vouched for becomes an account of this server, made on its first login. */
class Logins(private val store: AccountStore) {
    /**
     * The account for [identity], created on its first login. The data from before accounts
     * existed (an unclaimed account) goes to [owner] if that username is set, otherwise to
     * whoever logs in first. [onCreated] runs once for a new account, e.g. to seed its catalogue.
     */
    // One at a time: an app's first requests arrive together, and must not claim or create twice.
    @Synchronized
    fun resolve(identity: Identity, owner: String? = null, onCreated: (Long) -> Unit = {}): Account {
        // Every call asks this. A known account whose names are as they were writes nothing, so it does not
        // wait for the write lock, which another account's plan change or the price lookup may hold.
        store.bySubject(identity.subject)?.takeUnless { renamed(it, identity) }?.let { row ->
            return accountOf(row, identity)
        }
        return store.writing { resolveForWriting(identity, owner, onCreated) }
    }

    /** Whether [identity] is an account already: one that is not is asked its names before [resolve] makes it. */
    fun isKnown(identity: Identity): Boolean = store.bySubject(identity.subject) != null

    /** Whether [identity] names the account [row] otherwise than it is stored. */
    private fun renamed(row: AppUser, identity: Identity) =
        identity.username != null && (row.username != identity.username || row.displayName != identity.displayName)

    private fun accountOf(row: AppUser, identity: Identity) =
        Account(row.id, identity.subject, identity.username ?: row.username, identity.displayName ?: row.displayName, issuedAt = identity.issuedAt)

    /** [resolve] for an account that is new or renamed: read again under the write lock, so that what is read is what gets written over. */
    private fun resolveForWriting(identity: Identity, owner: String?, onCreated: (Long) -> Unit): Account {
        store.bySubject(identity.subject)?.let { row ->
            if (renamed(row, identity)) store.updateNames(row.id, identity.username, identity.displayName)
            return accountOf(row, identity)
        }
        val unclaimed = store.unclaimed()
        val id = if (unclaimed != null && (owner.isNullOrBlank() || owner.equals(identity.username, ignoreCase = true))) {
            store.claim(unclaimed.id, identity.subject, identity.username, identity.displayName)
            unclaimed.id
        } else {
            store.insert(identity.subject, identity.username, identity.displayName, Instant.now().toString())
        }
        return Account(id, identity.subject, identity.username, identity.displayName, issuedAt = identity.issuedAt).also { onCreated(id) }
    }

    companion object {
        /** The account that holds the data from before accounts existed: the owner's, claimed by [resolve]'s `owner` or the first login. */
        const val OWNER_ID = 1L
    }
}
