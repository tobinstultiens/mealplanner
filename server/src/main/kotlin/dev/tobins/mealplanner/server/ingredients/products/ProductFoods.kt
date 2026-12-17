package dev.tobins.mealplanner.server.ingredients.products

import dev.tobins.mealplanner.api.ComparedProduct
import dev.tobins.mealplanner.api.LabelSource
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.server.db.SelectProductFoods
import dev.tobins.mealplanner.server.ingredients.IngredientStore

/**
 * Which of one account's foods each of the stores' products already is (issue 715), so that the app takes that food rather
 * than make a second one of the same product. The comparison and the scan are shared and stored for every account
 * ([ProductComparisons], [ProductScans]); the food is added to their answer here, for the account asking, and never stored
 * with it.
 *
 * A food is a product when its label's values came from that product ([LabelSource]: `ah:<id>`, changed by hand or not), or
 * when it has the product's barcode: one it was saved with, or the Open Food Facts label it was made from
 * (`off:<barcode>`), as a scan finds the account's food. A food of the same name alone is not: a name is the account's own
 * word, and two products may share one. Of several foods, the one made first.
 */
class ProductFoods(private val store: IngredientStore) {
    /** [products], each with the account's food it already is ([ComparedProduct.ingredientId]); one read for all of them. */
    fun marked(products: List<ComparedProduct>): List<ComparedProduct> {
        if (products.isEmpty()) return products
        val foods = FoodsByProduct(store.productFoods())
        return products.map { it.copy(ingredientId = foods.of(it)) }
    }
}

/** The account's foods by what names a product: the store's product its label came from, and its barcodes. */
private class FoodsByProduct(rows: List<SelectProductFoods>) {
    /** By the label's source without its "changed by hand", so that a food corrected by hand is still the product. */
    private val bySource = HashMap<LabelSource, Long>()
    private val byBarcode = HashMap<String, Long>()

    init {
        // The rows come the first made first, so the first food of a source or a barcode is the one kept.
        for (row in rows) {
            val source = LabelSource.parse(row.labelSource)?.copy(changedByHand = false)
            source?.let { bySource.putIfAbsent(it, row.id) }
            if (source?.origin == LabelSource.Origin.OPEN_FOOD_FACTS) barcodeOf(source.reference)?.let { byBarcode.putIfAbsent(it, row.id) }
            barcodeOf(row.barcode)?.let { byBarcode.putIfAbsent(it, row.id) }
        }
    }

    /** The first made of the foods that are [product], by its store's number or by its barcode; null for none. */
    fun of(product: ComparedProduct): Long? = listOfNotNull(
        product.store?.labelOrigin()?.let { bySource[LabelSource(it, product.id)] },
        barcodeOf(product.ean)?.let { byBarcode[it] },
    ).minOrNull()
}

/**
 * The origin a food's label has when it was made from this store's product. Only AH's can be named ([LabelSource]); a Jumbo
 * product saved as a food keeps its barcode, which Jumbo's list gives, and is found by that.
 */
private fun Store.labelOrigin(): LabelSource.Origin? = when (this) {
    Store.AH -> LabelSource.Origin.AH
    Store.JUMBO, Store.LIDL -> null
}

/** [text] as the account's barcodes are kept ([ProductFinder.barcodeOf]); null when it is no barcode, so it matches nothing. */
private fun barcodeOf(text: String?): String? = text?.takeIf { it.length in 8..14 && it.isDigits() }?.let(ProductFinder::barcodeOf)
