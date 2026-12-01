package dev.tobins.mealplanner.server.accounts

import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.writing
import dev.tobins.mealplanner.server.db.AccountRequest as RequestRow

/**
 * What [Registrations] reads and writes in the database: the requests for an account that wait for the owner
 * (`accountRequest`, `Registration.sq`), and whether an account of this server has a user name. Rows in, values out,
 * and no rule. A request belongs to no account, so it is built once for the server, as [AccountStore] is, and names
 * none.
 */
class RegistrationStore(private val db: Database) {
    private val q = db.registrationQueries

    /**
     * Runs [body] in a transaction that holds the write lock ([writing]); inside another one on this thread it joins
     * that one.
     */
    fun <T> writing(body: () -> T): T = db.writing(body)

    /** The requests that wait, oldest first. */
    fun requests(): List<RequestRow> = q.selectRequests().executeAsList()

    /** The request of [username], in lower case; null when none waits. */
    fun request(username: String): RequestRow? = q.selectRequest(username).executeAsOneOrNull()

    /** How many requests wait. */
    fun count(): Long = q.countRequests().executeAsOne()

    /** The user names of the requests made before [instant] (as `requestedAt` holds it), oldest first. */
    fun requestedBefore(instant: String): List<String> = q.selectRequestedBefore(instant).executeAsList()

    fun insert(username: String, displayName: String, email: String, requestedAt: String) =
        q.insertRequest(username, displayName, email, requestedAt)

    fun delete(username: String) = q.deleteRequest(username)

    /** How many accounts of this server have the user name [username], in any case. */
    fun accountsNamed(username: String): Long = q.countAccountsNamed(username).executeAsOne()
}
