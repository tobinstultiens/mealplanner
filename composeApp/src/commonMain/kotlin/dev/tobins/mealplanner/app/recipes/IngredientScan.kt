package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.FoundProduct
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ingredients.BarcodeCameraState
import dev.tobins.mealplanner.app.ingredients.CameraAccess
import dev.tobins.mealplanner.app.ingredients.IngredientsMsg
import dev.tobins.mealplanner.app.ingredients.ProductDraft
import kotlinx.serialization.Serializable

/*
 * Scanning a pack to add it to a recipe (issue 640): the camera opened from the search sheet "Add an ingredient", which
 * the recipe editor's state holds while it is open ([RecipeEditorState.scan]), and what a store's product becomes. The
 * camera is the diary's (`ingredients/ScanCamera.kt`); what a barcode is looked up for is the editor's.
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

/**
 * The account's food a store's [found] product, read from [barcode], would be saved as: as the new-food form fills itself
 * with it (its name, its values per 100 g or 100 ml, its pack as a portion) and with the barcode, so that the next scan
 * finds it among the account's foods. Named as no other food of [catalogue] is (the server refuses a name twice). Null when
 * it cannot be counted as it is: without its values, without saying per what they are, or without its kcal; the person
 * then makes it a new food by hand.
 */
internal fun scannedProduct(found: FoundProduct, barcode: String, catalogue: List<Ingredient>, t: Strings): IngredientInput? {
    val pack = t(if (found.pack?.single == true) IngredientsMsg.PORTION_ITEM else IngredientsMsg.PORTION_PACK)
    val draft = ProductDraft().filledWith(found, pack, t.locale)
    if (!draft.canSave || draft.label()?.per100?.kcal == null) return null
    return draft.input().copy(name = freeName(draft.name.trim(), catalogue), barcode = barcode)
}

/** [name], or with a number from 2 on after it as long as another ingredient of [catalogue] has it (without regard to case). */
internal fun freeName(name: String, catalogue: List<Ingredient>): String {
    val taken = catalogue.mapTo(HashSet()) { it.name.lowercase() }
    return (sequenceOf(name) + generateSequence(2) { it + 1 }.map { "$name ($it)" }).first { it.lowercase() !in taken }
}
