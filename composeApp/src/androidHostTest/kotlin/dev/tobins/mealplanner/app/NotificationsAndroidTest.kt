package dev.tobins.mealplanner.app

import android.Manifest
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import dev.tobins.mealplanner.app.accounts.NotificationsCard
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The permission of the notifications (issue 225), as the screen sees it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NotificationsAndroidTest {
    @Test
    fun thePermissionIsReadAgainWhenTheScreenResumes() {
        val screen = Robolectric.buildActivity(ComponentActivity::class.java).create()
        val access = AndroidNotificationAccess(screen.get())
        screen.start().resume()
        assertFalse(access.allowed.value, "Android 15 asks first")

        // Given in the system's settings while the app was behind them, or in their own question.
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        screen.pause().resume()
        assertTrue(access.allowed.value)
        shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        screen.pause().resume()
        assertFalse(access.allowed.value)
    }
}

/** The Notifications card follows what the platform reports, while it is open. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NotificationsCardTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theRefusalLineGoesOnceThePermissionIsGiven() {
        val allowed = MutableStateFlow(false)
        val access = object : NotificationAccess {
            override val allowed = allowed

            override fun ask() = Unit

            override fun openSettings() = Unit
        }
        compose.setContent { NotificationsCard(NotificationSettings(MemorySettingsStorage(), access)) }
        val line = "Android does not let the app post notifications."
        compose.waitUntil(timeoutMillis = 5_000) { compose.onAllNodesWithText(line).fetchSemanticsNodes().isNotEmpty() }
        allowed.value = true
        compose.waitUntil(timeoutMillis = 5_000) { compose.onAllNodesWithText(line).fetchSemanticsNodes().isEmpty() }
    }
}
