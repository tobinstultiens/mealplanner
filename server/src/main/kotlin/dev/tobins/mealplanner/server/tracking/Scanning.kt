package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.api.ScannedFood
import dev.tobins.mealplanner.server.ingredients.Catalogue
import dev.tobins.mealplanner.server.ingredients.products.ProductFinder

/**
 * The food of a scanned barcode, when it is the account's own (issue 523): the diary's scanner logs it at once in the amount
 * of last time, where a product new to the account goes to the new-food form. The account's foods are asked first, and a
 * store only for a food saved from AH before its barcode was kept: AH tells the product's id, which that food's label names.
 * Only the account's foods are read ([Catalogue] and [TrackingStore] are built for it).
 */
class Scanning(private val store: TrackingStore, private val ingredients: Catalogue) {
    /** The account's food of [code] (8 to 14 digits, else a 400) with how it was logged; [products] is asked only when the account's foods do not have it. */
    suspend fun food(code: String?, products: ProductFinder): ScannedFood {
        val barcode = ProductFinder.barcodeOf(code)
        val food = ingredients.byBarcode(barcode) ?: products.ahIdOf(barcode)?.let(ingredients::byAhProduct) ?: return ScannedFood()
        val last = store.lastOf(food.id)
        return ScannedFood(food, store.timesLogged(food.id).toInt(), last?.amount, last?.unit)
    }
}
