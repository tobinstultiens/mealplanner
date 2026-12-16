package dev.tobins.mealplanner.app

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Tells when the person chose an app in the share sheet (issue 576). Android says nothing when the sheet is closed without a
 * choice, and closing it brings the app to the front like any return; the one signal it gives is the chooser's
 * `IntentSender`, which it sends with `EXTRA_CHOSEN_COMPONENT` once an app was picked (API 22 and up; the app's minimum is 26).
 *
 * The receiver is registered in code, only for the sheet that is open, not in the manifest: it is not exported (nothing but
 * this app can reach it), and the broadcast is addressed to this app's package with an action of its own. The pending intent
 * carries nothing of the request. It is mutable because the chooser has to add the chosen component to it; since Android 14
 * Android only accepts a mutable pending intent whose intent names its target, which the package does. Before Android 12
 * pending intents have no flag for it and are always mutable.
 */
internal class ShareChoice(private val context: Context) {
    private var receiver: BroadcastReceiver? = null
    private var opened = 0

    /** An `IntentSender` for the chooser: [onChosen] is called once, on the main thread, when an app is chosen. */
    fun sender(onChosen: () -> Unit): android.content.IntentSender {
        stop()
        val action = "${context.packageName}.SHARE_CHOSEN.${++opened}"
        val listening = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.getParcelableExtraComponent() == null) return
                stop()
                onChosen()
            }
        }
        ContextCompat.registerReceiver(context, listening, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        receiver = listening
        val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val broadcast = Intent(action).setPackage(context.packageName)
        return PendingIntent.getBroadcast(context, opened, broadcast, PendingIntent.FLAG_UPDATE_CURRENT or mutable).intentSender
    }

    /** Stops listening: a sheet closed without a choice never calls back, so the screen leaving or the next share ends it. */
    fun stop() {
        receiver?.let { runCatching { context.unregisterReceiver(it) } }
        receiver = null
    }

    @Suppress("DEPRECATION")
    private fun Intent.getParcelableExtraComponent(): Any? =
        if (Build.VERSION.SDK_INT >= 33) getParcelableExtra(Intent.EXTRA_CHOSEN_COMPONENT, android.content.ComponentName::class.java)
        else getParcelableExtra(Intent.EXTRA_CHOSEN_COMPONENT)
}
