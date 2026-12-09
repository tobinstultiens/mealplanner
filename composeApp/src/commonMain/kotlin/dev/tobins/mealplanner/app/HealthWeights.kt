package dev.tobins.mealplanner.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.StateFlow
import kotlin.time.Instant

/*
 * Weighings from Health Connect (issue 506, Android only): the switch in Settings and what the platform says of it. What is
 * imported, and which days are left alone, is `tracking.HealthWeightImport`. The app only ever reads weight; it writes
 * nothing to Health Connect and asks for no other permission than reading weight and, where Health Connect offers it, reading in the background.
 */

/** What Health Connect lets the app do with weight now. */
enum class HealthAccess {
    /** Health Connect cannot be used on this phone: Android before 9, a work profile, or its app is missing or too old. */
    Missing,

    /** Health Connect is there, but the app may not read weight: not asked yet, refused, or taken back in Health Connect. */
    NotAllowed,

    Allowed,
}

/** Whether the app may read Health Connect while it is not open (the reminder's check in the background, issue 513). */
enum class HealthBackground {
    /** Health Connect gave the permission to read in the background. */
    Given,

    /** The phone offers it, but it is not given: not asked yet, refused, or taken back in Health Connect. */
    NotGiven,

    /** This phone's Health Connect does not offer reading in the background: weighings are read while the app is open only. */
    NotOffered,
}

/** One weighing as Health Connect holds it: the moment it was taken and its mass in kilograms. */
data class HealthWeighing(val at: Instant, val kg: Double)

/** What the Settings switch and the import need of Health Connect, which only Android has. */
interface HealthWeightSource {
    /**
     * What Health Connect allows now. Read again whenever the app comes back to the front and when [ask] is answered, so that a
     * permission given or taken back in Health Connect shows at once.
     */
    val access: StateFlow<HealthAccess>

    /**
     * Whether weighings may be read in the background. Read again together with [access], and, like it, followed by [ask]'s answer.
     * Weight is read while the app is open whatever this says.
     */
    val background: StateFlow<HealthBackground>

    /**
     * Opens Health Connect's own screen that asks for the permission to read weight, and, where the phone offers it, to read in
     * the background; [access] and [background] follow the answer.
     */
    fun ask()

    /** Opens Health Connect's settings, where a refusal is undone. */
    fun openSettings()

    /** The weighings taken at [from] or later, in any order. Throws when Health Connect cannot be read. */
    suspend fun weighingsSince(from: Instant): List<HealthWeighing>
}

/** What the Settings card shows of the switch. */
enum class HealthWeightStatus {
    /** Switched off, or not asked for yet. */
    Off,

    /** Switched on and allowed: the import runs. */
    On,

    /** Switched on, but Health Connect does not allow reading weight: the card says so and offers Health Connect's settings. */
    Refused,

    /** There is no Health Connect to read from: the card says so and the switch cannot be turned on. */
    Missing,
}

/**
 * The switch of the Settings card (kept per device, off until switched on) and what it comes to together with what
 * [source] says. Turning it on asks for the permission only where Health Connect does not allow reading weight yet, or does
 * not give reading in the background where that is offered; a
 * refusal leaves the switch as the person set it and the card as [Refused][HealthWeightStatus.Refused], so that granting the
 * permission later in Health Connect's settings is enough.
 */
class HealthWeightSettings(val storage: SettingsStorage, val source: HealthWeightSource) {
    /** Whether the person switched it on; read by the composition, so what depends on it follows. */
    var wanted: Boolean by mutableStateOf(storage.healthWeightOn())
        private set

    /** What the card shows, given what Health Connect [access] allows. */
    fun status(access: HealthAccess): HealthWeightStatus = when {
        access == HealthAccess.Missing -> HealthWeightStatus.Missing
        !wanted -> HealthWeightStatus.Off
        access == HealthAccess.Allowed -> HealthWeightStatus.On
        else -> HealthWeightStatus.Refused
    }

    /** The person turned the switch on or off. */
    fun switchTo(on: Boolean) {
        storage.saveHealthWeightOn(on)
        wanted = on
        if (on && (source.access.value == HealthAccess.NotAllowed || source.background.value == HealthBackground.NotGiven)) source.ask()
    }

    /**
     * Whether the card says that weighings are read only while the app is open: the import is on, but the reminder's check in
     * the background may not read ([background] is not [Given][HealthBackground.Given]), so a weighing from the scale comes in
     * when the app is opened.
     */
    fun readsOnlyWhileOpen(access: HealthAccess, background: HealthBackground): Boolean =
        status(access) == HealthWeightStatus.On && background != HealthBackground.Given
}

private const val HEALTH_WEIGHT_KEY = "healthWeight.on"
private const val HEALTH_WEIGHT_DAYS_KEY = "healthWeight.days"

/** Whether the person switched on reading weight from Health Connect; per device, as the other settings are. */
fun SettingsStorage.healthWeightOn(): Boolean = get(HEALTH_WEIGHT_KEY) == "true"

fun SettingsStorage.saveHealthWeightOn(on: Boolean) = set(HEALTH_WEIGHT_KEY, on.toString())

/**
 * The days (ISO dates) whose weighing in Health Connect was dealt with already: brought in, or left alone because the
 * day had a weighing. Such a day is never read again, which is how a weighing the person removed stays removed.
 */
fun SettingsStorage.healthWeightDaysDone(): Set<String> =
    get(HEALTH_WEIGHT_DAYS_KEY)?.split(',')?.filter { it.isNotBlank() }?.toSet() ?: emptySet()

fun SettingsStorage.saveHealthWeightDaysDone(days: Set<String>) = set(HEALTH_WEIGHT_DAYS_KEY, days.sorted().joinToString(","))

/** Forgets the days dealt with: they belong to the account that is logging out. */
fun SettingsStorage.clearHealthWeightDaysDone() = remove(HEALTH_WEIGHT_DAYS_KEY)
