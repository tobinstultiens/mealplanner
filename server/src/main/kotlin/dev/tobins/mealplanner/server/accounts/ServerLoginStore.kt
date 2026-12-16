package dev.tobins.mealplanner.server.accounts

import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.db.ServerLogin
import dev.tobins.mealplanner.server.writing

/**
 * The server's own logins in the database (`serverLogin`, `ServerLogin.sq`, issue 578). Rows in, values out, and no
 * rule: what a token is, when a login runs out and whose it is are [ServerLogins]'. A login is found by its selector
 * before its account is known, so the store is built once for the server, as [AccountStore] is, and names the account
 * where a change is one's.
 */
class ServerLoginStore(private val db: Database) {
    private val q = db.serverLoginQueries

    /** The login whose token has [selector]; null when there is none (never made, ended or run out). */
    fun bySelector(selector: String): ServerLogin? = q.selectBySelector(selector).executeAsOneOrNull()

    fun insert(userId: Long, selector: String, secretHash: ByteArray, group: String?, at: Long) = db.writing {
        q.insertLogin(userId, selector, secretHash, group, at, at)
    }

    /** Sets login [id]'s last use to [now], only while it was last used at or after [unusedSince] and before [now]. */
    fun renew(id: Long, userId: Long, now: Long, unusedSince: Long) = db.writing {
        q.renewLogin(now = now, id = id, userId = userId, unusedSince = unusedSince)
    }

    fun delete(id: Long, userId: Long) = db.writing { q.deleteLogin(id, userId) }

    /** Deletes every account's logins last used before [time] (epoch seconds), and says how many. */
    fun deleteUnusedSince(time: Long): Long = db.writing { q.deleteUnusedSince(time).value }
}
