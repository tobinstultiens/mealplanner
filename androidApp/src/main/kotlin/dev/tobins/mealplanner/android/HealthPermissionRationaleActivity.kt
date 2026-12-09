package dev.tobins.mealplanner.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.tobins.mealplanner.app.HealthPermissionRationale

/**
 * Where Health Connect shows why the app reads weight, from its permission screen or from the app's entry in Android's
 * privacy settings; it refuses to ask for the permission of an app with no such place (issue 506). Nothing to do on it:
 * back leaves it.
 */
class HealthPermissionRationaleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val storage = settingsStorage(this)
        setContent { HealthPermissionRationale(storage) }
    }
}
