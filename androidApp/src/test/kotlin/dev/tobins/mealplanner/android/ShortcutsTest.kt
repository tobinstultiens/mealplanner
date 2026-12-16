package dev.tobins.mealplanner.android

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import dev.tobins.mealplanner.app.tracking.Shortcut
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.xmlpull.v1.XmlPullParser
import org.robolectric.annotation.Config
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull

/** What the activity makes of the intents that reach it: the two shortcuts' fixed actions, and nothing else (issue 526). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ShortcutsTest {
    @Test
    fun eachOfTheTwoActionsIsItsShortcut() {
        assertEquals(Shortcut.SCAN, Intent("dev.tobins.mealplanner.action.SCAN").shortcut())
        assertEquals(Shortcut.LOG_FOOD, Intent("dev.tobins.mealplanner.action.LOG_FOOD").shortcut())
    }

    @Test
    fun anyOtherIntentIsNoShortcutWhateverItCarries() {
        assertNull(Intent(Intent.ACTION_MAIN).shortcut())
        assertNull(Intent().shortcut())
        assertNull(Intent("dev.tobins.mealplanner.action.SCAN_ALL").shortcut())
        assertNull(Intent(Intent.ACTION_VIEW, Uri.parse("dev.tobins.mealplanner://scan")).putExtra("shortcut", "SCAN").shortcut())
    }

    /** The intents of the packaged `res/xml/shortcuts.xml`, as the launcher reads them: what Android has after the build, not the source. */
    private fun packagedIntents(): List<Map<String, String>> {
        val xml = RuntimeEnvironment.getApplication().resources.getXml(R.xml.shortcuts)
        val android = "http://schemas.android.com/apk/res/android"
        val found = mutableListOf<Map<String, String>>()
        while (xml.next() != XmlPullParser.END_DOCUMENT) {
            if (xml.eventType == XmlPullParser.START_TAG && xml.name == "intent") {
                found += listOf("action", "targetPackage", "targetClass").associateWith { xml.getAttributeValue(android, it).orEmpty() }
            }
        }
        return found
    }

    @Test
    fun theShortcutsSendTheTwoActionsToTheActivityOfThisApplication() {
        val intents = packagedIntents()

        assertEquals(listOf(ACTION_SCAN, ACTION_LOG_FOOD), intents.map { it["action"] })
        val application = RuntimeEnvironment.getApplication().packageName
        intents.forEach { intent ->
            // A placeholder left in the file, or a package or class that is not the app's, would start nothing.
            assertEquals(application, intent["targetPackage"])
            assertEquals(ShortcutActivity::class.java.name, intent["targetClass"])
            val component = ComponentName(intent.getValue("targetPackage"), intent.getValue("targetClass"))
            assertNotNull(RuntimeEnvironment.getApplication().packageManager.getActivityInfo(component, 0))
        }
    }

    @Test
    fun theShortcutsTargetTheApplicationIdOfTheBuild() {
        assertEquals(BuildConfig.APPLICATION_ID, packagedIntents().map { it["targetPackage"] }.distinct().single())
    }
}
