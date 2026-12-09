package dev.tobins.mealplanner.android

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import dev.tobins.mealplanner.app.DueNotification
import dev.tobins.mealplanner.app.NotificationKind
import dev.tobins.mealplanner.app.Strings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What Android's tray holds once the update is told (one notification, which a newer release's replaces), and the channels left. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NotificationPostTest {
    private val context = RuntimeEnvironment.getApplication()
    private val manager = context.getSystemService(NotificationManager::class.java)

    private fun update(version: String) = DueNotification(NotificationKind.UPDATE, "Version $version is out", "Open the app to update", version)

    private fun shown(): List<Pair<String?, String>> =
        manager.activeNotifications.map { it.tag to it.notification.extras.getCharSequence("android.title").toString() }

    @Test
    fun aNewerUpdateReplacesTheOlderInTheTray() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        post(context, update("1.4.0"), Strings.English)
        post(context, update("1.5.0"), Strings.English)

        assertEquals(listOf(null to "Version 1.5.0 is out"), shown())
        assertEquals(NotificationKind.UPDATE.ordinal + 1, manager.activeNotifications.single().id)
    }

    @Test
    fun theChannelsOfTheRemovedKindsAreDeletedAndTheUpdatesKept() {
        for (id in listOf("updates", "offersEnding", "planNextWeek", "weighIn", "dinnerToday", "mealsToMark", "throwAway", "accountRequests")) {
            manager.createNotificationChannel(NotificationChannel(id, id, NotificationManager.IMPORTANCE_DEFAULT))
        }

        deleteRemovedChannels(context)

        assertEquals(listOf("updates"), manager.notificationChannels.map { it.id })
    }

    @Test
    fun nothingIsPostedWithoutThePermission() {
        shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

        assertFalse(post(context, update("1.5.0"), Strings.English))

        assertEquals(emptyList<Pair<String?, String>>(), shown())
    }
}
