package dev.tobins.mealplanner.app.recipes

import androidx.compose.runtime.Composable

/** Why no photo came from the camera or the phone's pictures. */
enum class PhotoProblem {
    /** The camera's permission was refused. */
    CAMERA_REFUSED,

    /** The camera could not be opened, or the photo not taken. */
    CAMERA_UNAVAILABLE,

    /** The picture chosen could not be read. */
    UNREADABLE,
}

/**
 * Takes a photo of a dish with the camera, or chooses one of the phone's pictures, as a recipe's photo (issue 538). It is
 * handed on as a JPEG of at most [PHOTO_LONGEST_SIDE] pixels on its longest side, upright, made on the phone: so a picture
 * of any kind the phone reads arrives as one the server takes, and a phone's connection carries less. The server makes it
 * smaller still. Closing the camera or the pictures without one gives nothing.
 */
interface RecipePhotoPicker {
    /** Whether the phone has a camera: without one, only a picture of its own is chosen. */
    val canPhotograph: Boolean

    /** Asks for the camera's permission when it is first needed, and opens the camera. */
    fun photograph()

    /** Opens the phone's pictures, to choose one. */
    fun choose()
}

/** The longest side of the photo the phone sends: twice what the server keeps, so that the server's copy is sharp. */
const val PHOTO_LONGEST_SIDE = 1600

/**
 * The picker of this platform, which hands [onPicked] the photo's JPEG and [onProblem] why there was none; null where there
 * is none (the browser): the recipe's page then offers no photo, and shows the one a recipe has.
 */
@Composable
expect fun rememberRecipePhotoPicker(onPicked: (ByteArray) -> Unit, onProblem: (PhotoProblem) -> Unit): RecipePhotoPicker?
