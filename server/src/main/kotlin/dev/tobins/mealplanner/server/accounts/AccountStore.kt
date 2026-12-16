package dev.tobins.mealplanner.server.accounts

import dev.tobins.mealplanner.server.db.AppUser
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.writing

/**
 * What the accounts are in the database: who they are (`appUser`) and their small settings by account (`userMeta`,
 * both `User.sq`). Rows in, values out, and no rule. The accounts belong to no account, so it is built once for the
 * server and names an account where a setting is one's: [Logins] makes an identity an account with it, and the cooking
 * sites' sync reads and writes every account's settings. An account's own profile is [ProfileStore]'s.
 */
class AccountStore(private val db: Database) {
    private val q = db.userQueries

    /**
     * Runs [body] in a transaction that holds the write lock ([writing]); inside another one on this thread it joins
     * that one.
     */
    fun <T> writing(body: () -> T): T = db.writing(body)

    /** Account [id]; null when there is none. */
    fun byId(id: Long): AppUser? = q.selectUser(id).executeAsOneOrNull()

    /** The account of the token subject [subject]; null when there is none yet. */
    fun bySubject(subject: String): AppUser? = q.selectBySubject(subject).executeAsOneOrNull()

    /** The first account no login has claimed: the data from before accounts existed; null when there is none. */
    fun unclaimed(): AppUser? = q.selectUnclaimed().executeAsOneOrNull()

    /** Account [id] becomes the account of [subject], under these names. */
    fun claim(id: Long, subject: String, username: String?, displayName: String?) = q.claimUser(subject, username, displayName, id)

    /** Writes a new account of [subject] and gives its id. */
    fun insert(subject: String, username: String?, displayName: String?, createdAt: String): Long {
        q.insertUser(subject, username, displayName, createdAt)
        return q.lastUserId().executeAsOne()
    }

    fun updateNames(id: Long, username: String?, displayName: String?) = q.updateNames(username, displayName, id)

    /** Every account's id, the oldest first. */
    fun all(): List<Long> = q.selectAllUsers().executeAsList().map { it.id }

    fun meta(userId: Long, key: String): String? = q.selectUserMeta(userId, key).executeAsOneOrNull()

    fun setMeta(userId: Long, key: String, value: String?) = setMeta(userId, mapOf(key to value))

    /** Sets each of [values]' keys to its value, null removing it, in one transaction: what one change of the account says. */
    fun setMeta(userId: Long, values: Map<String, String?>): Unit = db.writing {
        for ((key, value) in values) {
            if (value == null) q.deleteUserMeta(userId, key) else q.upsertUserMeta(userId, key, value)
        }
    }

    /** Every account with a value for [key], with that value. */
    fun withMeta(key: String): Map<Long, String> = q.selectMetaForAll(key).executeAsList().associate { it.userId to it.value_ }
}
