package dev.tobins.mealplanner.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * A text handed to another app and the clipboard, as the platform has them (issue 539): the share sheet, copying, and
 * reading the clipboard. A screen gets it from [rememberTextSharing] and hands its state only what it read, so that the
 * state is tested without the platform.
 */
internal interface TextSharing {
    /**
     * Whether the app may look at the clipboard without a press. Android lets an app in front read it (and shows a notice
     * that it did); a browser asks for a permission or refuses without a press, so the browser never looks by itself.
     */
    val readsClipboardByItself: Boolean

    /** Whether there is a share sheet: always on Android, in a browser only where it has `navigator.share`. */
    val canShare: Boolean

    /**
     * Opens the share sheet with [text]; a sheet the person closes, or one that cannot open, does nothing. [onChosen] is
     * called once when the text was really handed to an app, never when the sheet was closed without a choice (issue 576):
     * only then does the app look at the clipboard on its return. A browser does not say, and calls it at once, which
     * changes nothing there because it never looks.
     */
    fun share(text: String, onChosen: () -> Unit)

    /** Puts [text] on the clipboard; whether that worked. */
    suspend fun copy(text: String): Boolean

    /** The text on the clipboard; null where there is none or it cannot be read, which is never said. */
    suspend fun read(): String?
}

/** What a test puts in place of the platform's [TextSharing]; null in the app. */
internal val LocalTextSharing = staticCompositionLocalOf<TextSharing?> { null }

/** The [TextSharing] of this platform, or of the test ([LocalTextSharing]). */
@Composable
internal fun rememberTextSharing(): TextSharing = LocalTextSharing.current ?: rememberPlatformSharing()

/** The share sheet and the clipboard of the platform. */
@Composable
internal expect fun rememberPlatformSharing(): TextSharing
