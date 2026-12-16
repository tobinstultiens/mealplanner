package dev.tobins.mealplanner.app.ingredients

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlinx.serialization.Serializable

/** What a scan came to (issue 356); kept for a re-created activity by the screen that started the scan (Log food, issue 521). */
@Serializable
sealed interface ScanResult {
    /** The [digits] of a barcode (EAN-13, EAN-8 or UPC-A, check digit right), the first one the camera saw. */
    @Serializable
    data class Read(val digits: String) : ScanResult

    /** The camera's permission was refused. */
    @Serializable
    data object Refused : ScanResult

    /** The camera could not be opened. */
    @Serializable
    data object Unavailable : ScanResult
}

/**
 * Reads a barcode with the camera, for the product form's lookup. Only the digits leave the scanner: no picture is kept.
 * Closing the scanner without a barcode gives no result.
 */
interface BarcodeScanner {
    /**
     * Where what a scan came to goes: set by the screen while it is shown, so that a scan still open after the phone was
     * turned (the screen is made again) reaches the new screen.
     */
    var onResult: ((ScanResult) -> Unit)?

    /**
     * Whether the camera is allowed now. Read from Compose state, and read again when the app is resumed (the person may
     * have allowed the camera in the system settings), so that a screen showing a refusal sees it is no longer true.
     */
    val cameraAllowed: Boolean

    /** Asks for the camera's permission when it is first needed, opens the scanner and gives [onResult] what it came to. */
    fun scan()

    /** Opens this app's page in the system's settings, where the camera can be allowed after a refusal. */
    fun openSettings()

    /**
     * Asks for the camera's permission when it is not given yet, for the diary's scanner (issue 523), which shows the camera
     * itself ([Picture]); [onAnswer] with whether it may be used. A scanner that asks nothing answers [cameraAllowed].
     */
    fun askCamera(onAnswer: (Boolean) -> Unit) = onAnswer(cameraAllowed)

    /**
     * The camera's live picture filling [modifier], for the diary's scanner (issue 523), once the camera is allowed: while
     * [reading], each barcode it reads goes to [onRead] (again and again while one stays in view); [torch] lights the torch,
     * and [onTorch] says whether the phone has one once the camera is open; [onUnavailable] when it could not be opened. A
     * scanner without a camera to show (a test, a picture) draws nothing.
     */
    @Composable
    fun Picture(modifier: Modifier, reading: Boolean, torch: Boolean, onRead: (String) -> Unit, onTorch: (Boolean) -> Unit, onUnavailable: () -> Unit)
}

/**
 * The scanner of this platform, or null where there is none (the browser, a phone without a camera): the form then has
 * no scan button and the barcode is typed.
 */
@Composable
expect fun rememberBarcodeScanner(): BarcodeScanner?
