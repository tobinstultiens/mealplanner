package dev.tobins.mealplanner.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.tobins.mealplanner.app.AppUpdates
import dev.tobins.mealplanner.app.BackgroundHealthWeightSource
import dev.tobins.mealplanner.app.DueNotification
import dev.tobins.mealplanner.app.HealthWeightSettings
import dev.tobins.mealplanner.app.NotificationKind
import dev.tobins.mealplanner.app.NotificationPlanner
import dev.tobins.mealplanner.app.NotificationWindows
import dev.tobins.mealplanner.app.ServerSettings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.appLanguage
import dev.tobins.mealplanner.app.askWhatIsDueIfWanted
import dev.tobins.mealplanner.app.deviceLocaleTag
import dev.tobins.mealplanner.app.healthWeightOn
import dev.tobins.mealplanner.app.notificationsAllowed
import dev.tobins.mealplanner.app.putOpening
import dev.tobins.mealplanner.app.serverSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * The one background check (issue 225), every four hours on any network, as often as Android allows, and once just after
 * each window opens ([NotificationWindows]), since the periodic run's times are Android's and may never fall inside a
 * window: the latest release, as the daily update check did before (not in a debug build, which a release cannot
 * replace), and, while logged in and the weigh-in's switch is on, whether the server says a weigh-in is due, after bringing in
 * the weighings Health Connect holds where it allows reading in the background.
 * [NotificationPlanner] decides what to post; this only asks and posts. Without the system's permission it asks nothing;
 * a failure tells nothing, shows nothing and waits for the next run.
 */
class NotificationWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext
        scheduleNextWindowRun(app)
        if (!notificationsAllowed(app)) return Result.success()
        val storage = settingsStorage(app)
        val planner = NotificationPlanner(storage)
        takeOverUpdateCheck(app, planner)
        val update = if (!BuildConfig.DEBUG && planner.wanted(NotificationKind.UPDATE)) {
            runCatching { AppUpdates.check(BuildConfig.VERSION_NAME) }.getOrNull()
        } else {
            null
        }
        // On the main thread, where the login lives: a renewal the screen is making is waited for, not repeated.
        val facts = withContext(Dispatchers.Main) {
            // With the Health Connect import on, a weighing of today it holds is brought in before the server is asked (issue 513).
            val health: suspend () -> HealthWeightSettings? = {
                if (storage.healthWeightOn()) HealthWeightSettings(storage, BackgroundHealthWeightSource.of(app)) else null
            }
            askWhatIsDueIfWanted(planner, storage, AppProcess.logins(app), storage.serverSettings(ServerSettings(BuildConfig.SERVER_URL)), healthWeights = health)
        }
        val strings = Strings.of(storage.appLanguage(), deviceLocaleTag())
        for (due in planner.due(facts, update, strings)) {
            if (post(app, due, strings)) planner.told(due)
        }
        return Result.success()
    }

    /**
     * The version the daily update check told, kept in its own preferences before this worker replaced it: taken
     * over once, so that an update told before the upgrade is not told again.
     */
    private fun takeOverUpdateCheck(context: Context, planner: NotificationPlanner) {
        val old = context.getSharedPreferences(UPDATE_CHECK_PREFERENCES, Context.MODE_PRIVATE)
        val version = old.getString(UPDATE_CHECK_TOLD_KEY, null) ?: return
        planner.toldBefore(NotificationKind.UPDATE, version)
        old.edit().remove(UPDATE_CHECK_TOLD_KEY).apply()
    }

    companion object {
        private const val WORK_NAME = "notifications"

        /** Where the daily update check kept the version it told, and under which key. */
        private const val UPDATE_CHECK_PREFERENCES = "updates"
        private const val UPDATE_CHECK_TOLD_KEY = "notifiedVersion"

        /** The daily update check's schedule, which this one replaces. */
        private const val UPDATE_CHECK_WORK_NAME = "update-check"

        /** The unique work of the run for the window opening at [hour]: one name per window, so a run never replaces itself. */
        private fun windowWorkName(hour: Int) = "$WORK_NAME-window-$hour"

        /**
         * Enqueues the one-off run just after the next window opens, as [NotificationWindows] says, replacing a
         * waiting one of that window. Each run does this first, so the chain goes on; the periodic check and the
         * app's start restart it should it ever break.
         */
        private fun scheduleNextWindowRun(context: Context) {
            val (hour, wait) = NotificationWindows.untilNextRun()
            val request = OneTimeWorkRequestBuilder<NotificationWorker>()
                .setInitialDelay(wait.inWholeMilliseconds, TimeUnit.MILLISECONDS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(windowWorkName(hour), ExistingWorkPolicy.REPLACE, request)
        }

        /** Schedules the check every four hours and the run after the next window opening; keeps an existing periodic schedule. */
        fun schedule(context: Context) {
            deleteRemovedChannels(context)
            scheduleNextWindowRun(context)
            val work = WorkManager.getInstance(context)
            work.cancelUniqueWork(UPDATE_CHECK_WORK_NAME)
            val request = PeriodicWorkRequestBuilder<NotificationWorker>(4, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            work.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}

/**
 * The channels of the kinds that went with the screens they opened (issue 478). An app updated from before keeps them,
 * and the system's settings would list switches that turn nothing on. The weigh-in's channel is not among them: the
 * reminder came back (issue 504).
 */
internal val removedChannels = listOf("offersEnding", "planNextWeek", "dinnerToday", "mealsToMark", "throwAway", "accountRequests")

/** Deletes the [removedChannels], and with them what they still have in the tray; one never made is no matter. */
internal fun deleteRemovedChannels(context: Context) {
    val manager = context.getSystemService(NotificationManager::class.java)
    removedChannels.forEach(manager::deleteNotificationChannel)
}

/**
 * Posts [due] on its kind's channel; tapping it opens its screen (see [MainActivity]). False when the system does not let the
 * app post. The channel is made again each time, which renames it into the app's language of now and keeps what the user
 * set for it.
 */
internal fun post(context: Context, due: DueNotification, strings: Strings): Boolean {
    if (!notificationsAllowed(context)) return false
    val manager = context.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(NotificationChannel(due.kind.channel, strings(due.kind.title), NotificationManager.IMPORTANCE_DEFAULT))
    // Why a tap with the app in front cannot be lost (issue 559): the activity is singleTask and the flags have no clear task, so
    // the running one gets the tap in onNewIntent and is not made anew. Clear task, which the launcher puts on a shortcut, would
    // make a new one start while the old screen still collects [Openings.requests] and takes the tap to lose it with itself.
    val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    due.opening?.let(intent::putOpening)
    // One request code per kind: Android would otherwise hand every notification the extras of the last one.
    val open = PendingIntent.getActivity(context, due.kind.ordinal, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    val notification = Notification.Builder(context, due.kind.channel)
        .setSmallIcon(R.drawable.ic_stat_notification)
        .setContentTitle(due.title)
        .setContentText(due.text)
        .setStyle(Notification.BigTextStyle().bigText(due.text))
        .setContentIntent(open)
        .setAutoCancel(true)
        .build()
    // The kind's id, the update's the one it always had: a newer one replaces the older.
    manager.notify(due.kind.ordinal + 1, notification)
    return true
}
