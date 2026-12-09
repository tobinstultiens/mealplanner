package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.WeightEntry
import dev.tobins.mealplanner.app.FakeBackend
import kotlinx.serialization.encodeToString

/* The tracking's part of [FakeBackend]: the weights. */

/**
 * `PUT` and `DELETE /api/weights/{date}`: the log with that day set or removed (a trend of its own is
 * not worked out: the reading stands for it), and the profile's weight following the newest weigh-in,
 * as on the server. Returns the log.
 */
internal fun FakeBackend.changeWeights(method: String, date: String, sent: String): String {
    changes += "$method /api/weights/$date $sent"
    val others = weights.entries.filter { it.date != date }
    val entries = if (method == "PUT") (others + sent.trim().toDouble().let { WeightEntry(date, it, it) }).sortedBy { it.date } else others
    weights = weights.copy(entries = entries)
    entries.lastOrNull()?.let { newest -> profile = profile?.copy(weightKg = newest.kg) }
    return json.encodeToString(weights)
}
