package dev.tobins.mealplanner.app.ingredients

import dev.tobins.mealplanner.api.ComparedProduct
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.FoundProduct
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.LabelSource
import dev.tobins.mealplanner.app.Strings

/*
 * What a store's product becomes as one of the account's foods: the recipe editor's scan (issue 640) and the comparison's
 * "Save to my foods" (issue 680) save it alike, so the form's rules (`ProductDraft`) decide for both.
 */

/**
 * The account's food a store's [found] product would be saved as: as the new-food form fills itself with it (its name, its
 * values per 100 g or 100 ml, its pack as a portion, the weight of one of its pieces where the store counts them: issue
 * 755) and with [barcode] when there is one, so that the next scan finds it among the account's foods. Named as no other
 * food of [catalogue] is (the server refuses a name twice). Null when it cannot be counted as it is: without its values,
 * without saying per what they are, or without its kcal; the person then makes it a new food by hand.
 */
internal fun scannedProduct(found: FoundProduct, barcode: String?, catalogue: List<Ingredient>, t: Strings): IngredientInput? {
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

/**
 * The account's food a product of the comparison would be saved as ([scannedProduct]): its values, its pack as a portion, its
 * barcode where the store gives one (Jumbo does, AH's search does not), and the weight of one piece where it is known, so
 * that a recipe's line counted in pieces weighs it. Where the values came from is kept as the product
 * ([LabelSource.ofProduct]: `ah:<id>`, `jumbo:<sku>`), so that a later comparison knows the food is the product, also
 * without a barcode ([ComparedProduct.ingredientId]). Null as [scannedProduct] is.
 */
internal fun comparedFood(product: ComparedProduct, catalogue: List<Ingredient>, t: Strings): IngredientInput? {
    val source = LabelSource.ofProduct(product.store, product.id)?.toString()
    val found = FoundProduct(
        source = source.orEmpty(), name = product.name, brand = product.brand, basis = product.basis, per100 = product.per100,
        pack = product.pack,
    )
    val input = scannedProduct(found, product.ean?.takeIf { code -> code.length in 8..14 && code.all { it in '0'..'9' } }, catalogue, t) ?: return null
    val pieceGrams = product.piece?.grams?.takeIf { product.basis == FoodBasis.PER_100_G && it > 0 }
    return input.copy(
        label = input.label?.copy(source = source),
        gramsPerPiece = pieceGrams ?: input.gramsPerPiece,
    )
}
