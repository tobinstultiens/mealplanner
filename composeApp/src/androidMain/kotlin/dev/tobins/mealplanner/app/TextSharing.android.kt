package dev.tobins.mealplanner.app

import android.app.Activity
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

@Composable
internal actual fun rememberPlatformSharing(): TextSharing {
    val context = LocalContext.current
    val window = LocalWindowInfo.current
    val sharing = remember(context, window) { AndroidSharing(context, window) }
    DisposableEffect(sharing) { onDispose { sharing.close() } }
    return sharing
}

/**
 * Android's share sheet (`ACTION_SEND` through the chooser, which says through [ShareChoice] when an app was chosen) and clipboard. Android 10 and up give the clipboard only to the
 * app that has the focus, which a window gets a moment after it came to the front: [read] waits for it, a few seconds at
 * most, and reads nothing without it. It looks at what kind of clip it is first, which shows no notice, and reads only text.
 */
private class AndroidSharing(private val context: Context, private val window: WindowInfo) : TextSharing {
    private val clipboard: ClipboardManager? get() = context.getSystemService(ClipboardManager::class.java)

    override val readsClipboardByItself = true
    override val canShare = true

    private val choice = ShareChoice(context)

    /** Ends the wait for a choice when the screen goes. */
    fun close() = choice.stop()

    override fun share(text: String, onChosen: () -> Unit) {
        val send = Intent(Intent.ACTION_SEND).setType(ClipDescription.MIMETYPE_TEXT_PLAIN).putExtra(Intent.EXTRA_TEXT, text)
        val chooser = Intent.createChooser(send, null, choice.sender(onChosen))
        if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(chooser) }.isFailure) choice.stop()
    }

    override suspend fun copy(text: String): Boolean =
        runCatching { clipboard!!.setPrimaryClip(ClipData.newPlainText(CLIP_LABEL, text)) }.isSuccess

    override suspend fun read(): String? {
        withTimeoutOrNull(FOCUS_WAIT) { snapshotFlow { window.isWindowFocused }.first { it } } ?: return null
        return runCatching {
            val board = clipboard ?: return null
            if (board.primaryClipDescription?.hasMimeType("text/*") != true) return null
            board.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
        }.getOrNull()
    }

    private companion object {
        /** What Android may show of the clip, not the text itself. */
        const val CLIP_LABEL = "Recipe request"
        val FOCUS_WAIT = 3.seconds
    }
}
