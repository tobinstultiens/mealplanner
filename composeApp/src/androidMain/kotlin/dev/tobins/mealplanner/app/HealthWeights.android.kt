package dev.tobins.mealplanner.app

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.health.connect.client.HealthConnectClient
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
 * the permission to read weight: no history and no background reading, so Health Connect gives what was taken in the 30 days
 * before the permission was first given, and everything since, and the import runs only while the app is open.
 */

/** The one permission the app asks Health Connect for. */
private val READ_WEIGHT = HealthPermission.getReadPermission(WeightRecord::class)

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

    private val request = activity.registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { readAgain() }

    init {
        activity.lifecycle.addObserver(
            LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_CREATE || event == Lifecycle.Event.ON_RESUME) readAgain() },
        )
    }

    private fun readAgain() {
        activity.lifecycleScope.launch { state.value = currentAccess() }
    }

    private suspend fun currentAccess(): HealthAccess {
        if (HealthConnectClient.getSdkStatus(activity) != HealthConnectClient.SDK_AVAILABLE) return HealthAccess.Missing
        return try {
            val granted = HealthConnectClient.getOrCreate(activity).permissionController.getGrantedPermissions()
            if (READ_WEIGHT in granted) HealthAccess.Allowed else HealthAccess.NotAllowed
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Health Connect did not answer: as good as not allowed until the next time it is asked.
            HealthAccess.NotAllowed
        }
    }

    override fun ask() {
        request.launch(setOf(READ_WEIGHT))
    }

    override fun openSettings() {
        activity.startActivity(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS))
    }

    override suspend fun weighingsSince(from: Instant): List<HealthWeighing> {
        val client = HealthConnectClient.getOrCreate(activity)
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
}
