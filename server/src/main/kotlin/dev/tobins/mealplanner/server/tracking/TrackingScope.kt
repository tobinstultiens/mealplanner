package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.server.accounts.Profiles
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.ingredients.Catalogue
import dev.tobins.mealplanner.server.plan.WeekMeals

/**
 * What one account ate and weighed: its store ([TrackingStore]) and the classes with its rules. The account's id goes to
 * the store only, so every rule reads and writes that account's log and weights and no other. See docs/architecture.md
 * for what each class does.
 */
class TrackingScope(db: Database, userId: Long, weekMeals: WeekMeals, profiles: Profiles, ingredients: Catalogue) {
    val store = TrackingStore(db, userId)
    val diary = Diary(store, profiles)
    val combos = Combos(store, ingredients)
    val foodLog = FoodLogging(store, weekMeals, profiles, ingredients, diary, combos)
    val weights = Weights(store, profiles)
}
