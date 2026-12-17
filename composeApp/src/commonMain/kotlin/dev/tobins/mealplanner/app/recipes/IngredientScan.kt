package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.app.ingredients.BarcodeCameraState
import dev.tobins.mealplanner.app.ingredients.CameraAccess
import kotlinx.serialization.Serializable

/*
 * Scanning a pack to add it to a recipe (issue 640): the camera opened from the search sheet "Add an ingredient", which
 * the recipe editor's state holds while it is open ([RecipeEditorState.scan]), and what a store's product becomes
 * (`ingredients/ProductFood.kt`). The camera is the diary's (`ingredients/ScanCamera.kt`); what a barcode is looked up for is the editor's.
 */

/**
 * The camera of the search sheet while it is open: whether it may be used, the torch, the number being typed, and the
 * barcode being looked up. It reads while the camera is allowed and nothing is being looked up or typed.
 */
internal class IngredientScan(place: Place = Place()) : BarcodeCameraState(place.refused, place.typing, read = null) {
    /**
     * What a re-created activity keeps of it: the number being typed, and a refused camera, which a turn of the phone does
     * not ask again. A lookup on its way is not kept: the camera reads again.
     */
    @Serializable
    data class Place(val typing: Boolean = false, val refused: Boolean = false)

    val place: Place get() = Place(typing, camera == CameraAccess.REFUSED)

    override val reading: Boolean get() = camera == CameraAccess.ON && !looking && !typing

    /** [digits] are being looked up: the camera stops reading and says so; the field of the number closes. */
    fun lookingUp(digits: String) {
        typing = false
        lastRead = digits
        looking = true
    }

    /** The lookup ended without what it found taking the camera's place: it reads again. */
    fun lookedUp() {
        looking = false
        lastRead = null
    }
}
