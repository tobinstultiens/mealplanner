package dev.tobins.mealplanner.server.recipes

import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.pricing.Pricing
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.ingredients.Catalogue
import dev.tobins.mealplanner.server.serverToday
import java.time.LocalDate

/**
 * One account's recipes: their stores ([RecipeStore], and [PickStore] for the week's picks) and the classes with their rules,
 * built together as they call each other. The account's id goes to the stores alone, so every rule reads and writes that
 * account's recipes and picks and no other.
 * [RecipePictures] is built by `UserScope` with this store, as it needs the folder of the pictures too.
 * See docs/architecture.md for what each class does.
 */
class RecipeScope(
    db: Database,
    /** The catalogue the recipes' lines mean ingredients of. */
    ingredients: Catalogue,
    userId: Long,
    /** Today as the household sees it: this week's prices, and which planned weeks are over. */
    today: () -> LocalDate = ::serverToday,
    /** The stores the account shops at: the week's picks and the ranking count their offers. */
    shops: () -> Set<Store> = { Store.entries.toSet() },
    /** The prices and best offers of the week starting on a date, at some stores ([WeekOffers.of]). */
    weekOffers: (LocalDate, Set<Store>) -> WeekOffers = { _, _ -> WeekOffers.NONE },
    /** The recipes deleted lately on this server, which Undo brings back ([RecipeDeletions]); the server keeps one for all accounts. */
    deleted: DeletedRecipes = DeletedRecipes(),
    /** Prices with the offers valid between two dates. */
    pricing: (LocalDate, LocalDate) -> Pricing = { _, _ -> Pricing.NONE },
) {
    val store = RecipeStore(db, userId)
    val view = RecipeView(store, ingredients, today, pricing)
    val candidates = RecipeCandidates(store, ingredients)
    val mine = MyRecipes(store, view, ingredients, today)
    val edits = RecipeEdits(store, view, mine, candidates, ingredients)
    val bankSync = BankSync(store)
    val toppings = RecipeToppings(store, ingredients, view, candidates)
    val servings = RecipeServings(store, mine, ingredients, today, shops, weekOffers)
    private val pickStore = PickStore(db, userId)
    val picks = Picks(pickStore, mine, servings)
    val deletions = RecipeDeletions(store, pickStore, mine, view, deleted.of(userId))
}
