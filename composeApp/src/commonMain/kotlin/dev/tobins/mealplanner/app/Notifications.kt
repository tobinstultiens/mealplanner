package dev.tobins.mealplanner.app

import kotlinx.coroutines.flow.StateFlow
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/*
 * The Android app's notification (issue 225): a newer release of the app. What decides whether to tell is here, in common
 * code, so that it is tested without Android: the switch, what was told already and the hour. Android only schedules the
 * check, asks, and posts. The notifications of what the server said was due today (the plan, preps, offers ending, the
 * weigh-in, requests for an account) went with the screens they opened (issue 478).
 */

/**
 * The kinds of notification, each with its own switch in Settings ([defaultOn] until the user touches it)
 * and its own Android notification channel ([channel]), so that the system's settings list the same kinds.
 * The update's channel keeps the id it had before the others came, and with it what the user set for it.
 * [fromHour] is when on the device's clock the kind's window opens; all close at [QUIET_FROM].
 */
enum class NotificationKind(val key: String, val channel: String, val defaultOn: Boolean, val fromHour: Int, val title: Msg, val hint: Msg) {
    UPDATE("update", "updates", true, 8, AppMsg.NOTIFY_UPDATE, AppMsg.NOTIFY_UPDATE_HINT),
    ;

    companion object {
        /** The hour from which nothing is posted until the next morning's windows open. */
        const val QUIET_FROM = 22
    }
}

/** Whether the switch of [kind] is on; per device, as the other settings are. */
fun SettingsStorage.notificationOn(kind: NotificationKind): Boolean = get("notify.${kind.key}")?.let { it == "true" } ?: kind.defaultOn

fun SettingsStorage.saveNotificationOn(kind: NotificationKind, on: Boolean) = set("notify.${kind.key}", on.toString())

/** What was last told of [kind]: the version, as [DueNotification.toldAs] says; null when nothing was. */
private fun SettingsStorage.told(kind: NotificationKind): String? = get("notified.${kind.key}")?.takeIf { it.isNotBlank() }

/**
 * A notification to post: its [kind], its [title] and [text] in the app's language, and what is remembered of it once it
 * is posted, so it is told once: the version. A tap opens the app as it is, which offers the update.
 */
data class DueNotification(val kind: NotificationKind, val title: String, val text: String, val toldAs: String)

/**
 * Decides which notifications a run of the background check posts: those whose switch is on, whose window
 * the device's [clock] is in, and that were not told already (once per version). Nothing between
 * [NotificationKind.QUIET_FROM] and 08:00.
 */
@OptIn(ExperimentalTime::class)
class NotificationPlanner(
    private val storage: SettingsStorage,
    private val clock: Clock = Clock.System,
    private val zone: TimeZone = TimeZone.currentSystemDefault(),
) {
    /** Whether a run now could post [kind]: its switch is on and the hour is in its window. */
    fun wanted(kind: NotificationKind): Boolean {
        val hour = clock.now().toLocalDateTime(zone).hour
        return storage.notificationOn(kind) && hour >= kind.fromHour && hour < NotificationKind.QUIET_FROM
    }

    /** The notifications to post now, for the newer release [update] (null when there is none, or it is unknown), in [strings]. */
    fun due(update: AppUpdate?, strings: Strings): List<DueNotification> =
        listOfNotNull(update?.let { updateNotification(it, strings) }).filter { wanted(it.kind) && storage.told(it.kind) != it.toldAs }

    /** Remembers that [posted] was posted, so that [due] does not offer it again. */
    fun told(posted: DueNotification) = storage.set("notified.${posted.kind.key}", posted.toldAs)

    /**
     * Takes over what was told of [kind] before this planner kept it ([toldAs], as [DueNotification.toldAs]), unless
     * something was told since: the daily update check this replaces kept the version it told elsewhere, and an
     * update told then must not be told again after the upgrade.
     */
    fun toldBefore(kind: NotificationKind, toldAs: String) {
        if (storage.told(kind) == null) storage.set("notified.${kind.key}", toldAs)
    }
}

private fun updateNotification(update: AppUpdate, t: Strings) =
    DueNotification(NotificationKind.UPDATE, t(AppMsg.UPDATE_NOTIFICATION_TITLE, update.version), t(AppMsg.UPDATE_NOTIFICATION_TEXT), update.version)

/** What the Notifications card needs of the platform (Android only): whether the app may post, and asking for it. */
interface NotificationAccess {
    /**
     * Whether the system lets the app post notifications. Read again whenever the app comes back to the front
     * and when an [ask] is answered, so that a permission given or taken in the system's settings shows at once.
     */
    val allowed: StateFlow<Boolean>

    /** Asks for the permission where the system needs asking; [allowed] follows the answer. */
    fun ask()

    /** Opens the system's notification settings of the app, where a refusal is undone. */
    fun openSettings()
}

/** What the Notifications card shows and changes: the switches in [storage] and the platform's [access]. */
class NotificationSettings(val storage: SettingsStorage, val access: NotificationAccess)
