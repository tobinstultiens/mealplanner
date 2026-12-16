package dev.tobins.mealplanner.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** What the share sheet tells the app (issue 576): a choice is told once, a closed sheet says nothing and arms nothing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ShareChoiceTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    /** What the chooser does when an app is picked: sends the pending intent with the chosen component added. */
    private fun choose(sender: android.content.IntentSender) {
        val chosen = Intent().putExtra(Intent.EXTRA_CHOSEN_COMPONENT, ComponentName("com.example.chat", "com.example.chat.Share"))
        sender.sendIntent(context, 0, chosen, null, null)
        shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    @Test
    fun aChosenAppIsToldOnceAndNothingOfTheRequestTravelsWithIt() {
        var told = 0
        val share = ShareChoice(context)
        val sender = share.sender { told++ }
        choose(sender)
        assertEquals(1, told)
        choose(sender)
        assertEquals(1, told, "once: the receiver is gone after the first choice")
    }

    @Test
    fun aSheetClosedWithoutAChoiceTellsNothing() {
        var told = 0
        val share = ShareChoice(context)
        val before = shadowOf(RuntimeEnvironment.getApplication()).registeredReceivers.size
        share.sender { told++ }
        assertEquals(before + 1, shadowOf(RuntimeEnvironment.getApplication()).registeredReceivers.size)
        share.stop()
        assertEquals(0, told)
        assertEquals(before, shadowOf(RuntimeEnvironment.getApplication()).registeredReceivers.size, "no receiver is left listening")
    }

    @Test
    fun aBroadcastWithoutAChosenComponentIsNoChoice() {
        var told = 0
        val share = ShareChoice(context)
        val sender = share.sender { told++ }
        sender.sendIntent(context, 0, Intent(), null, null)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(0, told)
    }
}
