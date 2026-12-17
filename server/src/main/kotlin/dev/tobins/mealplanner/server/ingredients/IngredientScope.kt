package dev.tobins.mealplanner.server.ingredients

import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.ingredients.products.ProductFoods
import dev.tobins.mealplanner.server.ingredients.products.ProductVerdictStore
import dev.tobins.mealplanner.server.ingredients.products.ProductVerdicts

/**
 * One account's ingredients: their store ([IngredientStore]) and the classes with their rules, built together as they
 * call each other, among them the account's foods that the compared products already are ([ProductFoods]), and the
 * account's verdicts on the compared products on their own store ([ProductVerdictStore]). The account's id goes to the
 * stores alone, so every rule reads and writes that account's rows and no other. The NEVO foods and the compared products
 * are shared by every account and built once ([NevoFoods]). See docs/architecture.md for what each class does.
 */
class IngredientScope(db: Database, foods: NevoFoods, userId: Long) {
    private val store = IngredientStore(db, userId)
    private val edits = IngredientEdits(store, foods)
    val catalogue = Catalogue(store, foods, edits)
    val mappings = TextMappings(store, catalogue, edits, foods)
    val productVerdicts = ProductVerdicts(ProductVerdictStore(db, userId))
    val productFoods = ProductFoods(store)
}
