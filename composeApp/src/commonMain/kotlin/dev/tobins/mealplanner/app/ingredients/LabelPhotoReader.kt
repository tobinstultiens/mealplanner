package dev.tobins.mealplanner.app.ingredients

import androidx.compose.runtime.Composable
import dev.tobins.mealplanner.nutrition.LabelReading

/** What taking and reading a photo of a nutrition table came to (issue 470). */
sealed interface PhotoResult {
    /** The photo was taken and is being read: a new reading has begun, so what the last one filled in goes. */
    data object Reading : PhotoResult

    /** What the table of the photo gave; no values at all when the photo had no table that could be read. */
    data class Read(val reading: LabelReading) : PhotoResult

    /** The camera's permission was refused. */
    data object Refused : PhotoResult

    /** The camera could not be opened or the photo not taken. */
    data object Unavailable : PhotoResult

    /** The photo was taken but the recogniser failed on it. */
    data object Failed : PhotoResult
}

/**
 * Takes a photo of a nutrition table with the camera and reads it on the phone, for the new-food form. The photo stays in
 * memory only for the reading: it is not saved to the gallery or to a file, and nothing leaves the phone. Closing the
 * camera without a photo gives no result.
 */
interface LabelPhotoReader {
    /** Where what a photo came to goes: set by the screen while it is shown, so that a reading still running after the phone was turned reaches the new screen. */
    var onResult: ((PhotoResult) -> Unit)?

    /** Whether the camera is allowed now; read again when the app is resumed, as the camera may have been allowed in the settings. */
    val cameraAllowed: Boolean

    /** Asks for the camera's permission when it is first needed, opens the camera and gives [onResult] [PhotoResult.Reading] once a photo is taken, then what it read. */
    fun photograph()

    /** Opens this app's page in the system's settings, where the camera can be allowed after a refusal. */
    fun openSettings()
}

/** The reader of this platform, or null where there is none (the browser, a phone without a camera): the form then offers no photo. */
@Composable
expect fun rememberLabelPhotoReader(): LabelPhotoReader?
