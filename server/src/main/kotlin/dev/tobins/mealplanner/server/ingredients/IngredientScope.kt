package dev.tobins.mealplanner.server.ingredients

import dev.tobins.mealplanner.server.db.Database

/**
 * One account's ingredients and stock: their stores ([IngredientStore], [StockStore]) and the classes with their rules,
 * built together as they call each other. The account's id goes to the stores alone, both the same, so every rule reads
 * and writes that account's ingredients and stock and no other. The NEVO foods are shared by every account and built
 * once ([NevoFoods]). See docs/architecture.md for what each class does.
 */
class IngredientScope(db: Database, foods: NevoFoods, userId: Long) {
    private val store = IngredientStore(db, userId)
    private val edits = IngredientEdits(store, foods)
    val catalogue = Catalogue(store, foods, edits)
    val mappings = TextMappings(store, catalogue, edits, foods)
    val stock = StockKeeping(StockStore(db, userId), catalogue)
}
