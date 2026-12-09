package dev.tobins.mealplanner.app

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/*
 * The Android side of the notifications (issue 225) that the screen needs: the permission. Kept here rather than in the
 * Android app so that Robolectric tests reach it.
 */

/** Whether the system lets the app post: the permission (Android 13+), and the app's notifications not turned off in its settings. */
fun notificationsAllowed(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) return false
    return context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
}

/**
 * The Notifications card's way to the permission. Made with [activity], before it starts, as Android requires
 * of a permission request: also as a field of the activity, so it touches no context until the activity is
 * created (Android attaches the activity's context only after constructing it). [allowed] is read when the
 * activity is created and again each time it resumes, which it does after the system's question and after the
 * system's settings, and when the app comes back to the front.
 */
class AndroidNotificationAccess(private val activity: ComponentActivity) : NotificationAccess {
    /** False until the activity is created: nothing draws the card before then. */
    private val state = MutableStateFlow(false)
    override val allowed: StateFlow<Boolean> = state.asStateFlow()

    private val request = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { readAgain() }

    init {
        activity.lifecycle.addObserver(
            LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_CREATE || event == Lifecycle.Event.ON_RESUME) readAgain() },
        )
    }

    private fun readAgain() {
        state.value = notificationsAllowed(activity)
    }

    override fun ask() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        ) return readAgain()
        request.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    override fun openSettings() {
        activity.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName))
    }
}
