package dev.tobins.mealplanner.app

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import coil3.ImageLoader
import coil3.PlatformContext
import kotlinx.io.IOException

/**
 * Runs [onBack] instead of the platform's default back action while [enabled]. In the browser each
 * back uses up the history entry the handler added; a screen that stays open after it (to ask first)
 * changes [rearm] so that a new entry is added and the next back asks again. Android has no entry to use up.
 */
@Composable
expect fun BackHandler(enabled: Boolean, rearm: Int = 0, onBack: () -> Unit)

/** Makes the status and navigation bar icons readable on a [dark] or light app. */
@Composable
expect fun SystemBars(dark: Boolean)

/** Cryptographically secure random bytes, for the login's PKCE secret and state. */
expect fun secureRandomBytes(size: Int): ByteArray

/** The device's locale as a BCP-47 tag (`nl-NL`), for [FormatLocale]. */
expect fun deviceLocaleTag(): String

/** Whether the device can take the colour scheme from the wallpaper (Android 12 and up). */
expect fun systemColorsAvailable(): Boolean

/** The wallpaper-based colour scheme, or null where [systemColorsAvailable] is false. */
@Composable
expect fun systemColorScheme(dark: Boolean): ColorScheme?

/**
 * Keeps the screen from dimming and locking while [enabled] and this call is part of the
 * composition; leaving the composition (or the app) restores the normal behaviour. The browser
 * takes the Screen Wake Lock where it has one, and otherwise does nothing.
 */
@Composable
expect fun KeepScreenOn(enabled: Boolean)

/**
 * While this call is part of the composition, the on-screen keyboard makes room instead of sliding the window up: on
 * Android the window's soft input mode is "adjust resize", so the keyboard's height comes to the screen as
 * `WindowInsets.ime` (for `imePadding`) and the top bar stays where it is; leaving restores the mode it had. For a
 * screen of many fields (the recipe editor), where the window sliding up hides its top under the status bar and still
 * leaves a field half behind the keyboard. The browser does nothing.
 */
@Composable
expect fun KeyboardMakesRoom()

/**
 * Whether [event] came from an on-screen keyboard (Android sends some keys of it, such as delete, as key events), which
 * is typing in a field, not moving the focus with a keyboard. The browser has none.
 */
internal expect fun fromOnScreenKeyboard(event: androidx.compose.ui.input.key.KeyEvent): Boolean

/**
 * Whether the app is in front: on screen, not behind another app (Android) or in a hidden browser
 * tab. The shopping list keeps itself current only then, and is fetched again when it comes back.
 * The platform keeps the [AppFront] current for as long as this call is part of the composition.
 */
@Composable
internal expect fun rememberAppFront(): AppFront

/**
 * The loader of product pictures. It sends its own User-Agent (Jumbo resets connections that
 * carry OkHttp's default), keeps pictures on disk where the platform has room for that, and
 * ignores the stores' cache headers: AH's bonus pictures say `max-age=0`, yet the shopping list
 * should show them offline in the shop. Recipe photos from our own server use it too, with the
 * login token added per request (see [RecipeImages]).
 */
expect fun productImageLoader(context: PlatformContext): ImageLoader

/**
 * Whether the focused control whose bounds in the window are [left], [right] and [bottom] (pixels) is a text field.
 * The browser knows: it keeps an editable element for every text field, laid over it. Android does not say, and
 * the focus ring is drawn around its text fields as around every control.
 */
internal expect fun isTextField(left: Float, right: Float, bottom: Float): Boolean

/** True in the browser, where a picture can only be drawn when its host sends CORS headers. */
expect fun runsInBrowser(): Boolean

/**
 * [cause] as an [IOException], when it is this platform's HTTP engine saying that a request never
 * reached the server or was cut off; null for anything else. The app catches `Exception`s and counts
 * an [IOException] as a lost connection (see [load]); OkHttp throws those already, but Ktor's browser
 * engine throws a `kotlin.Error`, which is no `Exception`, so on the web it went past every catch (#200).
 */
internal expect fun connectionFailure(cause: Throwable): IOException?

/**
 * Tells, when asked, whether the screen is being taken down to be made again at once: Android makes the activity again
 * when the phone turns, the dark mode or the language changes, and the client and every screen go with it. A screen
 * hands on what it had not sent yet then, and keeps what it offers for the screen made again only then (issue 433);
 * leaving it, it does neither. Never on the web. A test that makes a screen again as Android does provides its own
 * answer through [LocalRecreation].
 */
@Composable
internal fun rememberRecreation(): () -> Boolean = LocalRecreation.current ?: platformRecreation()

/** What a test says of [rememberRecreation]; null in the app, where the platform says it. */
internal val LocalRecreation = staticCompositionLocalOf<(() -> Boolean)?> { null }

/** Whether the activity is being made again (Android's `isChangingConfigurations`); never in the browser. */
@Composable
internal expect fun platformRecreation(): () -> Boolean
