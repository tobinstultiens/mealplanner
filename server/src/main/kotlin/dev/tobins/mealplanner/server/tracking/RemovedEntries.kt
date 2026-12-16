package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.server.db.FoodLog
import java.security.SecureRandom
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/** An entry as the removal found it, its row with the name of the group it was in, which "Undo" writes back. */
internal class KeptEntry(val row: FoodLog, val groupName: String?)

/**
 * The diary's entries removed in the last [window] on this server, of every account, kept in memory for "Undo" (issue 524),
 * as the recipes deleted are ([dev.tobins.mealplanner.server.recipes.DeletedRecipes]). Each removal is kept under a key
 * the server makes: random and not to be guessed, not an id of any row. Only that key brings it back, only for the account
 * that removed it, only once and only within the window: the client never says what is written. A restart of the server
 * forgets them all, as an "Undo" too late. Built once for the server; each account reaches only its own through [of].
 */
class RemovedEntries(
    private val window: Duration = WINDOW,
    private val now: () -> Instant = Instant::now,
) {
    private val random = SecureRandom()

    /** What each removal kept, by account and key, with when it was removed. */
    private val kept = ConcurrentHashMap<Pair<Long, String>, Pair<List<KeptEntry>, Instant>>()

    /** The removals of account [userId] alone: another account's are not there for it. */
    fun of(userId: Long): Of = Of(userId)

    inner class Of internal constructor(private val userId: Long) {
        /** Keeps [entries], removed now, for "Undo"; those removed before the window are let go. The key that brings them back. */
        internal fun keep(entries: List<KeptEntry>): String {
            val oldest = now() - window
            kept.values.removeIf { (_, removed) -> removed < oldest }
            val key = newKey()
            kept[userId to key] = entries to now()
            return key
        }

        /**
         * Takes away what the removal [key] kept, with when it was removed, so that only one "Undo" at a time gets it; null when
         * there is none, or it is too late. One that cannot be written back is given back ([giveBack]).
         */
        internal fun take(key: String): Pair<List<KeptEntry>, Instant>? = kept.remove(userId to key)?.takeIf { (_, at) -> at >= now() - window }

        /** Gives back what [take] took under [key] and could not be written back, for the rest of its window. */
        internal fun giveBack(key: String, taken: Pair<List<KeptEntry>, Instant>) {
            kept[userId to key] = taken
        }
    }

    /** 128 random bits, as URL-safe text. */
    private fun newKey(): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    companion object {
        /** How long a removal can be undone: longer than the app's bar, for a slow answer or a phone turned meanwhile. */
        val WINDOW: Duration = Duration.ofMinutes(5)
    }
}
