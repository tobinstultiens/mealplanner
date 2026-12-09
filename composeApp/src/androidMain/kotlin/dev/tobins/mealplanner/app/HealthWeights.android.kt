package dev.tobins.mealplanner.app

import android.content.Context
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/*
 * The Android side of the weighings from Health Connect (issue 506): the permission to read weight, and the weighings.
 * Kept here rather than in the Android app so that Robolectric tests reach it. The app only reads, and asks for nothing but
 * the permission to read weight and, where Health Connect offers it, to read in the background (issue 513, so that the
 * reminder's check can bring in a weighing of today): no history, so Health Connect gives what was taken in the 30 days
 * before the permission was first given, and everything since.
 */

/** The permission to read weight, which the import needs. */
private val READ_WEIGHT = HealthPermission.getReadPermission(WeightRecord::class)

/** The permission to read while the app is not open, which only some Health Connects offer ([backgroundOffered]). */
private const val READ_IN_BACKGROUND = HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND

/** What Health Connect allows now, read from [client]: weight, and reading in the background where that is offered. */
private suspend fun readAccess(client: HealthConnectClient): Pair<HealthAccess, HealthBackground> {
    val granted = client.permissionController.getGrantedPermissions()
    val access = if (READ_WEIGHT in granted) HealthAccess.Allowed else HealthAccess.NotAllowed
    val background = when {
        !backgroundOffered(client) -> HealthBackground.NotOffered
        READ_IN_BACKGROUND in granted -> HealthBackground.Given
        else -> HealthBackground.NotGiven
    }
    return access to background
}

private fun backgroundOffered(client: HealthConnectClient): Boolean =
    client.features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE

/** The weighings [client] holds from [from] on, in any order. */
@OptIn(ExperimentalTime::class)
private suspend fun readWeighings(client: HealthConnectClient, from: Instant): List<HealthWeighing> {
    val range = TimeRangeFilter.after(java.time.Instant.ofEpochMilli(from.toEpochMilliseconds()))
    val weighings = mutableListOf<HealthWeighing>()
    var page: String? = null
    do {
        val answer = client.readRecords(ReadRecordsRequest<WeightRecord>(timeRangeFilter = range, pageToken = page))
        answer.records.mapTo(weighings) { HealthWeighing(Instant.fromEpochMilliseconds(it.time.toEpochMilli()), it.weight.inKilograms) }
        page = answer.pageToken
    } while (page != null)
    return weighings
}

/**
 * Health Connect as the reminder's background check reads it, with no screen to ask on: [access] and [background] are what
 * Health Connect says when this is made, [ask] and [openSettings] do nothing. A Health Connect that does not answer is as
 * good as one that allows nothing.
 */
@OptIn(ExperimentalTime::class)
class BackgroundHealthWeightSource private constructor(
    private val context: Context,
    access: HealthAccess,
    background: HealthBackground,
) : HealthWeightSource {
    override val access: StateFlow<HealthAccess> = MutableStateFlow(access)
    override val background: StateFlow<HealthBackground> = MutableStateFlow(background)

    override fun ask() = Unit

    override fun openSettings() = Unit

    override suspend fun weighingsSince(from: Instant): List<HealthWeighing> = readWeighings(HealthConnectClient.getOrCreate(context), from)

    companion object {
        suspend fun of(context: Context): BackgroundHealthWeightSource {
            val (access, background) = try {
                if (HealthConnectClient.getSdkStatus(context) != HealthConnectClient.SDK_AVAILABLE) {
                    HealthAccess.Missing to HealthBackground.NotOffered
                } else {
                    readAccess(HealthConnectClient.getOrCreate(context))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                HealthAccess.NotAllowed to HealthBackground.NotGiven
            }
            return BackgroundHealthWeightSource(context, access, background)
        }
    }
}

/**
 * Health Connect as the Settings switch and the import use it. Made with [activity], before it starts, as Android requires of a
 * permission request: also as a field of the activity, so it touches no context until the activity is created. [access] is
 * read when the activity is created and again each time it resumes, which it does after Health Connect's screen and after its
 * settings, and when the app comes back to the front.
 */
@OptIn(ExperimentalTime::class)
class AndroidHealthWeightSource(private val activity: ComponentActivity) : HealthWeightSource {
    /** Missing until the activity is created: nothing draws the card before then. */
    private val state = MutableStateFlow(HealthAccess.Missing)
    override val access: StateFlow<HealthAccess> = state.asStateFlow()
    private val backgroundState = MutableStateFlow(HealthBackground.NotOffered)
    override val background: StateFlow<HealthBackground> = backgroundState.asStateFlow()

    private val request = activity.registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { readAgain() }

    init {
        activity.lifecycle.addObserver(
            LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_CREATE || event == Lifecycle.Event.ON_RESUME) readAgain() },
        )
    }

    private fun readAgain() {
        activity.lifecycleScope.launch {
            val (access, background) = currentAccess()
            state.value = access
            backgroundState.value = background
        }
    }

    private suspend fun currentAccess(): Pair<HealthAccess, HealthBackground> {
        if (HealthConnectClient.getSdkStatus(activity) != HealthConnectClient.SDK_AVAILABLE) return HealthAccess.Missing to HealthBackground.NotOffered
        return try {
            readAccess(HealthConnectClient.getOrCreate(activity))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Health Connect did not answer: as good as not allowed until the next time it is asked.
            HealthAccess.NotAllowed to HealthBackground.NotGiven
        }
    }

    override fun ask() {
        // The background permission is asked together with weight, but only where it is offered: Health Connect refuses to ask for what it does not know.
        val offered = background.value != HealthBackground.NotOffered
        request.launch(if (offered) setOf(READ_WEIGHT, READ_IN_BACKGROUND) else setOf(READ_WEIGHT))
    }

    override fun openSettings() {
        activity.startActivity(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS))
    }

    override suspend fun weighingsSince(from: Instant): List<HealthWeighing> = readWeighings(HealthConnectClient.getOrCreate(activity), from)
}
