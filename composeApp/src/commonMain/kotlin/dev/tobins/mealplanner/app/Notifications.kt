package dev.tobins.mealplanner.app

import dev.tobins.mealplanner.api.NotificationFacts
import dev.tobins.mealplanner.app.accounts.LoginExchange
import dev.tobins.mealplanner.app.accounts.Session
import dev.tobins.mealplanner.app.accounts.session
import dev.tobins.mealplanner.app.tracking.HealthWeightImport
import dev.tobins.mealplanner.app.tracking.WeightsServer
import io.ktor.client.engine.HttpClientEngine
import kotlinx.coroutines.flow.StateFlow
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/*
 * The Android app's notifications (issue 225): a newer release of the app, and the reminder to weigh in (issue 504), which
 * the server says is due (`GET /api/notifications`). What decides whether to tell is here, in common code, so that it is
 * tested without Android: the kind's switch, what was told already and the hour. Android only schedules the check, asks,
 * and posts. The other notifications of what the server said was due today (the plan, preps, offers ending, requests for
 * an account) went with the screens they opened (issue 478) and stay gone.
 */

/**
 * The kinds of notification, each with its own switch in Settings ([defaultOn] until the user touches it)
 * and its own Android notification channel ([channel]), so that the system's settings list the same kinds.
 * The update's channel keeps the id it had before the others came, and with it what the user set for it.
 * [fromHour] is when on the device's clock the kind's window opens; all close at [QUIET_FROM].
 */
enum class NotificationKind(val key: String, val channel: String, val defaultOn: Boolean, val fromHour: Int, val title: Msg, val hint: Msg) {
    UPDATE("update", "updates", true, 8, AppMsg.NOTIFY_UPDATE, AppMsg.NOTIFY_UPDATE_HINT),
    WEIGH_IN("weighIn", "weighIn", false, 8, AppMsg.NOTIFY_WEIGH_IN, AppMsg.NOTIFY_WEIGH_IN_HINT),
    ;

    companion object {
        /** The hour from which nothing is posted until the next morning's windows open. */
        const val QUIET_FROM = 22

        /** The kinds the server's facts are about: all but the update, which GitHub tells. */
        val fromServer = entries - UPDATE
    }
}

/**
 * When the background check must run so that every kind's window gets a run, whatever the phase of the periodic
 * check (which Android runs about every four hours, at times of its own choosing). One extra run is due [MARGIN]
 * after each hour a window opens; each run asks for the next one, so the chain goes on while the app is used now and
 * then and the periodic check runs.
 */
@OptIn(ExperimentalTime::class)
object NotificationWindows {
    /** A run waits this long after the hour so that it is surely inside the window, and not at its very edge. */
    val MARGIN: Duration = 5.minutes

    /** The hours at which a window opens, in the order of the day. */
    val openingHours: List<Int> = NotificationKind.entries.map { it.fromHour }.distinct().sorted()

    /** The hour of the window the next run is for, and how long from now on the device's clock until it is due. */
    fun untilNextRun(clock: Clock = Clock.System, zone: TimeZone = TimeZone.currentSystemDefault()): Pair<Int, Duration> {
        val now = clock.now()
        val (hour, due) = nextRun(now, zone)
        return hour to due - now
    }

    /** The run after [now]: the hour of the window it is for, and the instant it is due, on the device's [zone]. */
    fun nextRun(now: Instant, zone: TimeZone): Pair<Int, Instant> {
        val today = now.toLocalDateTime(zone).date
        return (0..1).flatMap { days ->
            val day = today.plus(days, DateTimeUnit.DAY)
            openingHours.map { hour -> hour to LocalDateTime(day, LocalTime(hour, 0)).toInstant(zone) + MARGIN }
        }.first { it.second > now }
    }
}

/** Whether the switch of [kind] is on; per device, as the other settings are. */
fun SettingsStorage.notificationOn(kind: NotificationKind): Boolean = get("notify.${kind.key}")?.let { it == "true" } ?: kind.defaultOn

fun SettingsStorage.saveNotificationOn(kind: NotificationKind, on: Boolean) = set("notify.${kind.key}", on.toString())

/** What was last told of [kind]: the version or the day, as [DueNotification.toldAs] says; null when nothing was. */
private fun SettingsStorage.told(kind: NotificationKind): String? = get("notified.${kind.key}")?.takeIf { it.isNotBlank() }

/**
 * A notification to post: its [kind], its [title] and [text] in the app's language, what tapping it opens ([opening]; null:
 * the app as it is, which offers the update), and what is remembered of it once it is posted, so it is told once: the
 * version, or the phone's day for the weigh-in.
 */
data class DueNotification(val kind: NotificationKind, val title: String, val text: String, val opening: Route?, val toldAs: String)

/**
 * Decides which notifications a run of the background check posts: those whose switch is on, whose window
 * the device's [clock] is in, and that were not told already (once per version, or the weigh-in once a day).
 * Nothing between [NotificationKind.QUIET_FROM] and 08:00.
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

    /** Today on the device's clock (ISO): the day the weigh-in reminder is about, which the server's day may differ from. */
    fun today(): String = clock.now().toLocalDateTime(zone).date.toString()

    /** Whether a run now could post anything from the server's facts, so that it is worth asking. */
    fun wantsFacts(): Boolean = NotificationKind.fromServer.any(::wanted)

    /** The notifications to post now, for the newer release [update] and the server's [facts] (each null when unknown), in [strings]. */
    fun due(facts: NotificationFacts?, update: AppUpdate?, strings: Strings): List<DueNotification> =
        (listOfNotNull(update?.let { updateNotification(it, strings) }) + facts?.let { dueNotifications(it, strings) }.orEmpty())
            .filter { wanted(it.kind) && !alreadyTold(it) }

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

    private fun alreadyTold(due: DueNotification) = storage.told(due.kind) == due.toldAs
}

private fun updateNotification(update: AppUpdate, t: Strings) =
    DueNotification(NotificationKind.UPDATE, t(AppMsg.UPDATE_NOTIFICATION_TITLE, update.version), t(AppMsg.UPDATE_NOTIFICATION_TEXT), null, update.version)

/** The server's [facts] as notifications, one for each kind that is due; whether to post them is [NotificationPlanner.due]'s. */
private fun dueNotifications(facts: NotificationFacts, t: Strings): List<DueNotification> = listOfNotNull(
    facts.weighInDay?.let { day ->
        DueNotification(NotificationKind.WEIGH_IN, t(AppMsg.WEIGH_IN_NOTIFICATION_TITLE), t(AppMsg.WEIGH_IN_NOTIFICATION_TEXT), Route.TabRoute(Tab.PROGRESS), day)
    },
)

/**
 * [askWhatIsDue], but only when [planner] says a run now could post something from the answer: otherwise nothing is sent.
 * [healthWeights] makes the Health Connect settings (null when the import is off) and is called only then, so that a run
 * that will post nothing does not read Health Connect (issue 519).
 */
suspend fun askWhatIsDueIfWanted(
    planner: NotificationPlanner,
    storage: SettingsStorage,
    logins: LoginExchange,
    settings: ServerSettings,
    engine: HttpClientEngine? = null,
    healthWeights: suspend () -> HealthWeightSettings? = { null },
): NotificationFacts? =
    if (planner.wantsFacts()) askWhatIsDue(storage, logins, settings, engine, planner.today(), healthWeights()?.let(::importInBackground) ?: {}) else null

/**
 * What the server says is due today, asked in the background with the stored login; null when logged out,
 * when there is no answer, and when the session changed while asking (logged out, or logged in again,
 * perhaps as someone else). It never shows anything and never ends a session: a failure tells nothing and
 * the next run asks again. Renewals go through [logins], one at a time with the screens' own, and quietly
 * ([LoginExchange.renew]), so call this on the thread [logins] runs on (the main one). [today] is the device's own day (ISO), which
 * the weigh-in reminder is about; without it the server answers as it did before that day was asked for. [beforeAsking] runs first, with
 * the weight log, and may fail without stopping the check.
 */
internal suspend fun askWhatIsDue(
    storage: SettingsStorage,
    logins: LoginExchange,
    settings: ServerSettings,
    engine: HttpClientEngine? = null,
    today: String? = null,
    beforeAsking: suspend (WeightsServer) -> Unit = {},
): NotificationFacts? = askWhatIsDue(storage, logins, settings.url, beforeAsking) { session, renew -> dueServer(settings, session, engine, today, renew) }

/** [askWhatIsDue] asking the server [open] makes for the stored session, which it renews through [renew]; the server is closed afterwards. */
internal suspend fun askWhatIsDue(
    storage: SettingsStorage,
    logins: LoginExchange,
    serverUrl: String,
    beforeAsking: suspend (WeightsServer) -> Unit = {},
    open: (Session, renew: suspend (refused: String?) -> Session?) -> DueServer,
): NotificationFacts? {
    var used = storage.session() ?: return null
    val server = open(used) { refused -> logins.renew(serverUrl, refused, quietly = true)?.also { used = it } }
    return try {
        runCatching { beforeAsking(server.weights) }.onFailure { if (it is CancellationException) throw it }
        server.due().takeIf { storage.session()?.accessToken == used.accessToken }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    } finally {
        server.close()
    }
}

/**
 * The import of Health Connect's weighings as the background check runs it before it asks what is due (issue 513), so that a
 * weighing of today the app was not opened for still counts: the same import as when the app opens, only where Health Connect
 * gave the permission to read in the background. Without it nothing is read, and the check goes on as it would without Health Connect.
 */
internal fun importInBackground(settings: HealthWeightSettings): suspend (WeightsServer) -> Unit = { weights ->
    if (settings.source.background.value == HealthBackground.Given) HealthWeightImport(settings, weights).run()
}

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
