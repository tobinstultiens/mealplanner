package dev.tobins.mealplanner.android

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * A shortcut pressed on the launcher comes with new task, clear task and task on home; clear task makes the main activity anew
 * with no saved state, which loses what was typed and not saved (issue 526). So the shortcuts land on [ShortcutActivity], whose
 * own task is the one cleared, and it starts [MainActivity] without clear task.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ShortcutActivityTest {
    private val launcherFlags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_TASK_ON_HOME

    private fun press(action: String?): Pair<ShortcutActivity, Intent?> {
        val started = Intent(action).addFlags(launcherFlags).putExtra("other", "data")
        val activity = Robolectric.buildActivity(ShortcutActivity::class.java, started).create().get()
        return activity to shadowOf(activity).nextStartedActivity
    }

    @Test
    fun eachShortcutStartsTheMainActivityWithItsActionAndWithoutClearTask() {
        listOf(ACTION_SCAN, ACTION_LOG_FOOD).forEach { action ->
            val (activity, next) = press(action)

            assertEquals(MainActivity::class.java.name, next?.component?.className)
            assertEquals(action, next?.action)
            assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, next?.flags)
            assertNull("nothing else of the intent goes with it", next?.extras)
            assertTrue(activity.isFinishing)
        }
    }

    @Test
    fun anyOtherIntentStartsNothing() {
        val (activity, next) = press("dev.tobins.mealplanner.action.OTHER")

        assertNull(next)
        assertTrue(activity.isFinishing)
    }
}
