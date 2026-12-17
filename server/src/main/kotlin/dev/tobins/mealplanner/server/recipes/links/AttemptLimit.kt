package dev.tobins.mealplanner.server.recipes.links

import java.time.Duration
import java.time.Instant

/**
 * At most [max] attempts per key in any [window], kept in memory: a restart forgets them, which costs little, as each
 * window is short. Not for two threads at once: [RecipeLinks] asks and takes in one go, and the comparison of products
 * (`ProductComparisons`, issue 678) under its lock. It came with the requests for an account (issue 314), which went
 * (issue 479).
 */
class AttemptLimit(private val max: Int, private val window: Duration) {
    private val attempts = mutableMapOf<String, ArrayDeque<Instant>>()

    /** How long until [key] may try again at [at]; null when it may now. */
    fun wait(key: String, at: Instant): Duration? {
        val recent = recent(key, at)
        return if (recent.size < max) null else Duration.between(at, recent.first().plus(window))
    }

    fun take(key: String, at: Instant) {
        recent(key, at).addLast(at)
    }

    /** [key]'s attempts within the window before [at]; every key's older ones are dropped, so the map stays small. */
    private fun recent(key: String, at: Instant): ArrayDeque<Instant> {
        val since = at.minus(window)
        attempts.values.forEach { it.removeAll { time -> !time.isAfter(since) } }
        attempts.values.removeAll { it.isEmpty() }
        return attempts.getOrPut(key) { ArrayDeque() }
    }
}
