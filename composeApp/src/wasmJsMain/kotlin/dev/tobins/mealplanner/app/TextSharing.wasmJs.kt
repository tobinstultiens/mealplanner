package dev.tobins.mealplanner.app

import androidx.compose.runtime.Composable
import kotlinx.coroutines.await
import kotlin.js.Promise

@JsFun("() => typeof navigator.share === 'function'")
private external fun shareAvailable(): Boolean

@JsFun("(text) => { navigator.share({ text: text }).catch(() => {}); }")
private external fun shareText(text: String)

@JsFun("(text) => navigator.clipboard.writeText(text)")
private external fun writeClipboard(text: String): Promise<JsAny?>

/**
 * The browser's share (`navigator.share`, where it has one: phones, and some desktops) and its clipboard, written only.
 * A page cannot read the clipboard without a press (it would ask for a permission, or be refused), so the browser never
 * looks by itself: the way back is "Paste a recipe".
 */
private object BrowserSharing : TextSharing {
    override val readsClipboardByItself = false
    override val canShare: Boolean get() = runCatching { shareAvailable() }.getOrDefault(false)

    override fun share(text: String, onChosen: () -> Unit) {
        runCatching { shareText(text) }
        onChosen()
    }

    /** False where the page has no clipboard (an address that is not https or localhost) or the browser refused. */
    override suspend fun copy(text: String): Boolean = try {
        writeClipboard(text).await<JsAny?>()
        true
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Throwable) {
        false
    }

    override suspend fun read(): String? = null
}

@Composable
internal actual fun rememberPlatformSharing(): TextSharing = BrowserSharing
