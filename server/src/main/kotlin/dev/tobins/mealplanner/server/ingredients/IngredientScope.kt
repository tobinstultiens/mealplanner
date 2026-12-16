package dev.tobins.mealplanner.server.ingredients

import dev.tobins.mealplanner.server.db.Database

/**
 * One account's ingredients: their store ([IngredientStore]) and the classes with their rules, built together as they
 * call each other. The account's id goes to the store alone, so every rule reads and writes that account's ingredients
 * and no other. The NEVO foods are shared by every account and built once ([NevoFoods]). See docs/architecture.md for
 * what each class does.
 */
class IngredientScope(db: Database, foods: NevoFoods, userId: Long) {
    private val store = IngredientStore(db, userId)
    private val edits = IngredientEdits(store, foods)
    val catalogue = Catalogue(store, foods, edits)
    val mappings = TextMappings(store, catalogue, edits, foods)
}
