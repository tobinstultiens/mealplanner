package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.server.accounts.Profiles
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.ingredients.Catalogue
import dev.tobins.mealplanner.server.recipes.MyRecipes
import dev.tobins.mealplanner.server.recipes.Picks
import dev.tobins.mealplanner.server.recipes.RecipeServings
import java.time.LocalDate

/**
 * What one account ate and weighed: its store ([TrackingStore]) and the classes with its rules. The account's id goes to
 * the store only, so every rule reads and writes that account's log and weights and no other. See docs/architecture.md
 * for what each class does.
 */
class TrackingScope(
    db: Database,
    userId: Long,
    profiles: Profiles,
    ingredients: Catalogue,
    /** A serving of a recipe, and of a pick of the week, as the diary logs it eaten (issue 471). */
    servings: RecipeServings,
    picks: Picks,
    /** My recipes, whose foods put in lately the recipe editor lists first ([UsedLately]). */
    mine: MyRecipes,
    /** The entries the account removed lately, which "Undo" brings back ([RemovedEntries]). */
    removed: RemovedEntries.Of,
    today: () -> LocalDate,
) {
    val store = TrackingStore(db, userId)
    val diary = Diary(store, profiles)
    val usual = Usual(store)
    val diaryWeeks = DiaryWeeks(diary, profiles)
    val combos = Combos(store, ingredients)
    val foodLog = FoodLogging(store, ingredients, diary, combos)
    val weights = Weights(store, profiles, today)
    val eaten = EatenServings(store, diary, servings, picks)
    val scanning = Scanning(store, ingredients)
    val changes = DiaryChanges(store, diary, removed)
    val usedLately = UsedLately(diary, mine)
}
