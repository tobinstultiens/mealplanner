package dev.tobins.mealplanner.android

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import dev.tobins.mealplanner.app.DueNotification
import dev.tobins.mealplanner.app.NotificationInbox
import dev.tobins.mealplanner.app.NotificationKind
import dev.tobins.mealplanner.app.Route
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.Tab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What Android's tray holds once the update or the weigh-in is told (one notification each, which a newer one replaces), what a tap opens, and the channels left. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NotificationPostTest {
    private val context = RuntimeEnvironment.getApplication()
    private val manager = context.getSystemService(NotificationManager::class.java)

    private fun update(version: String) = DueNotification(NotificationKind.UPDATE, "Version $version is out", "Open the app to update", null, version)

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
    fun theWeighInIsPostedOnItsOwnChannelAndATapOpensProgress() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val weighIn = DueNotification(NotificationKind.WEIGH_IN, "Time for a weigh-in", "The last one was 9 days ago", Route.TabRoute(Tab.PROGRESS), "2026-11-21")

        assertTrue(post(context, weighIn, Strings.English))

        val posted = manager.activeNotifications.single()
        assertEquals(NotificationKind.WEIGH_IN.ordinal + 1, posted.id)
        assertEquals("weighIn", posted.notification.channelId)
        assertEquals("Time for a weigh-in", posted.notification.extras.getCharSequence("android.title").toString())
        val tapped = shadowOf(posted.notification.contentIntent).savedIntent
        assertEquals(Route.TabRoute(Tab.PROGRESS), NotificationInbox(null).take(tapped))
    }

    @Test
    fun aTapOnTheUpdateOpensTheAppAsItIs() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        post(context, update("1.5.0"), Strings.English)

        val tapped = shadowOf(manager.activeNotifications.single().notification.contentIntent).savedIntent
        assertNull(NotificationInbox(null).take(tapped))
    }

    @Test
    fun theChannelsOfTheRemovedKindsAreDeletedAndTheOfTheUpdateAndTheWeighInKept() {
        val removed = listOf("offersEnding", "planNextWeek", "dinnerToday", "mealsToMark", "throwAway", "accountRequests")
        for (id in listOf("updates", "weighIn") + removed) {
            manager.createNotificationChannel(NotificationChannel(id, id, NotificationManager.IMPORTANCE_DEFAULT))
        }

        deleteRemovedChannels(context)

        assertEquals(listOf("updates", "weighIn"), manager.notificationChannels.map { it.id }.sorted())
        assertEquals("the other removed kinds' channels are all still deleted", removed.sorted(), removedChannels.sorted())
    }

    @Test
    fun nothingIsPostedWithoutThePermission() {
        shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

        assertFalse(post(context, update("1.5.0"), Strings.English))

        assertEquals(emptyList<Pair<String?, String>>(), shown())
    }
}
