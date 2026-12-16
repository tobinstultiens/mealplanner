package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.api.NotificationFacts
import dev.tobins.mealplanner.api.WeighInDue
import dev.tobins.mealplanner.server.accounts.Profiles
import dev.tobins.mealplanner.server.serverToday
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * What one account's data says is due on the server's today, for the Android app's notifications
 * (`GET /api/notifications`, issue 225): the weigh-in, and the daily one of the app's own day (issue 513). The conditions
 * are tested here, once, so that every app agrees; the app words the facts in its own language and decides by its
 * switches and the hour whether to tell. The facts of the features issue 479 removed (offers ending on the plan's list,
 * planning next week, tonight's dinner, the meals to mark, prepped batches past their last day, requests for an account)
 * keep their empty values, which apps that know them read as nothing due.
 */
class DueNotifications(
    /** The day of the newest weighing, when there is one. */
    private val lastWeighed: () -> LocalDate?,
    /** Whether there is a weighing on a day. */
    private val weighedOn: (LocalDate) -> Boolean,
    private val profiles: Profiles,
    private val today: () -> LocalDate = ::serverToday,
) {
    /**
     * The facts of the server's today. [phoneDay] is the day on the app's own clock, which can differ from the server's: the
     * weigh-in reminder is about that day ([NotificationFacts.weighInDay]).
     */
    fun facts(phoneDay: LocalDate? = null): NotificationFacts {
        val day = today()
        return NotificationFacts(
            date = day.toString(),
            weighIn = weighIn(day),
            weighInDay = phoneDay?.takeIf { profiles.profile() != null && !weighedOn(it) }?.toString(),
        )
    }

    /** The newest weigh-in, for apps before the daily reminder: when it is a week old or older and there is a profile its weight goes to. */
    private fun weighIn(day: LocalDate): WeighInDue? {
        if (profiles.profile() == null) return null
        val last = lastWeighed() ?: return null
        val days = ChronoUnit.DAYS.between(last, day)
        return if (days >= WEIGH_IN_AFTER_DAYS) WeighInDue(last.toString(), days.toInt()) else null
    }

    companion object {
        /** A weigh-in this many days old is due again. */
        const val WEIGH_IN_AFTER_DAYS = 7L
    }
}
