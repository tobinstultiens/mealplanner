package dev.tobins.mealplanner.server.accounts

import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.writing
import kotlinx.serialization.json.Json
import java.time.LocalDate

/**
 * What [Profiles] reads and writes in the database for one account: its profile, stored as one JSON value among the
 * account's small settings (`userMeta`), and beside it the day the account's own save of the profile last moved the
 * calorie target in use. Values in, values out, and no rule. Unlike [AccountStore] it is built for the
 * account [userId], so a caller never names one, and every statement it runs names that account.
 */
class ProfileStore(private val db: Database, private val userId: Long) {
    // Defaults are written out, so that a profile keeps what was saved if a default changes later.
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /**
     * Runs [body] in a transaction that holds the write lock ([writing]); inside another one on this thread it joins
     * that one.
     */
    fun <T> writing(body: () -> T): T = db.writing(body)

    /** The account's profile; null before it saved one. */
    fun profile(): Profile? =
        db.userQueries.selectUserMeta(userId, KEY).executeAsOneOrNull()?.let { json.decodeFromString<Profile>(it) }

    fun save(profile: Profile) = db.userQueries.upsertUserMeta(userId, KEY, json.encodeToString(profile))

    fun targetSetOn(): LocalDate? =
        db.userQueries.selectUserMeta(userId, TARGET_SET_KEY).executeAsOneOrNull()?.let(LocalDate::parse)

    fun saveTargetSetOn(day: LocalDate) = db.userQueries.upsertUserMeta(userId, TARGET_SET_KEY, day.toString())

    private companion object {
        const val KEY = "profile"
        const val TARGET_SET_KEY = "kcalTargetSetOn"
    }
}
