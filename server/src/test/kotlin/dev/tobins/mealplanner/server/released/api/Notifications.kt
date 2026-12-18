// Frozen from v0.1.20 (1c3583ef094991e8c1ac0691e7435a6bdf949502) by scripts/freeze-api.sh. Do not edit: freeze again after a release.
package dev.tobins.mealplanner.released.api

import kotlinx.serialization.Serializable

/**
 * `GET /api/notifications`: what the calling account's data says is due on the server's today, for the
 * Android app's notifications (issue 225). Facts, not sentences: the conditions are tested once, on the
 * server, and the app words them in its own language and decides by its switches and the hour whether to
 * post them. Each field is null when its condition does not hold. The facts of the features issue 479 removed (offers
 * ending, planning next week, tonight's dinner, the meals to mark, prepped batches, requests for an account) are no longer
 * sent: the installed apps that know them have a default for each, which reads as nothing due.
 */
@Serializable
data class NotificationFacts(
    /** The server's today (ISO), the day these facts are for and what the app remembers telling them on. */
    val date: String,
    /** The newest weigh-in, when it is 7 or more days old and the account has a profile; null otherwise. */
    val weighIn: WeighInDue? = null,
    /**
     * The day the app asked about (`?today=`, the phone's own day, ISO) when that day has no weighing and the account has a
     * profile: the daily weigh-in reminder (issue 513). Null otherwise, and always without the parameter, which is how an
     * app before it asks; those keep [weighIn].
     */
    val weighInDay: String? = null,
)

/** The newest weigh-in ([NotificationFacts.weighIn]): its ISO date and how many days before today it was. */
@Serializable
data class WeighInDue(val lastDate: String, val daysAgo: Int)
