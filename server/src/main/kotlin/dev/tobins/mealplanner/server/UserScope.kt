package dev.tobins.mealplanner.server

import dev.tobins.mealplanner.server.accounts.ProfileStore
import dev.tobins.mealplanner.server.accounts.Profiles
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.ingredients.Catalogue
import dev.tobins.mealplanner.server.ingredients.IngredientScope
import dev.tobins.mealplanner.server.ingredients.NevoFoods
import dev.tobins.mealplanner.server.ingredients.TextMappings
import dev.tobins.mealplanner.server.plan.DueNotifications
import dev.tobins.mealplanner.server.plan.PlanScope
import dev.tobins.mealplanner.server.plan.StandardMealRepository
import dev.tobins.mealplanner.server.prices.DealVerdictRepository
import dev.tobins.mealplanner.server.prices.ExcludedOffers
import dev.tobins.mealplanner.server.prices.IngredientPrices
import dev.tobins.mealplanner.server.prices.OfferExclusionStore
import dev.tobins.mealplanner.server.prices.PriceStore
import dev.tobins.mealplanner.server.prices.WeeklyOffers
import dev.tobins.mealplanner.server.recipes.DeletedRecipes
import dev.tobins.mealplanner.server.recipes.GenerationService
import dev.tobins.mealplanner.server.recipes.RecipePictures
import dev.tobins.mealplanner.server.recipes.RecipeScope
import dev.tobins.mealplanner.server.recipes.WeekOffers
import dev.tobins.mealplanner.server.recipes.generation.RecipeGenerator
import dev.tobins.mealplanner.server.shopping.ShopChoice
import dev.tobins.mealplanner.server.shopping.ShopSections
import dev.tobins.mealplanner.server.shopping.ShoppingScope
import dev.tobins.mealplanner.server.shopping.ShoppingStore
import dev.tobins.mealplanner.server.tracking.RemovedEntries
import dev.tobins.mealplanner.server.tracking.TrackingScope
import java.io.File
import java.time.Instant
import java.time.LocalDate

/**
 * The stores of one account and the classes with their rules. Built per request; they hold no state of their own (the
 * recipes deleted lately and the diary's entries removed lately are kept by the server and handed in), so this is cheap.
 * Everything a route reads or writes for a user goes through here,
 * which is what keeps one account's data away from another's.
 */
class UserScope(
    val accountId: Long,
    db: Database,
    foods: NevoFoods,
    offers: WeeklyOffers,
    prices: IngredientPrices,
    generator: RecipeGenerator?,
    /** Where recipe pictures are kept, for every account (see [RecipePictures]). */
    imageDir: File,
    /** Today as the household sees it; a test may set the day. */
    today: () -> LocalDate = ::serverToday,
    /** The recipes deleted lately, which Undo brings back: the server's one keeper of them for every account ([DeletedRecipes]). */
    deletedRecipes: DeletedRecipes = DeletedRecipes(),
    /** The diary's entries removed lately, which "Undo" brings back: the server's one keeper of them for every account ([RemovedEntries]). */
    removedEntries: RemovedEntries = RemovedEntries(),
) {
    /** The ingredients' and the stock's stores and the classes with their rules ([IngredientScope]). */
    private val ingredientScope = IngredientScope(db, foods, accountId)
    /** The account's ingredient catalogue, as every feature reads it ([Catalogue]). */
    val ingredients = ingredientScope.catalogue
    /** The texts of my recipes that the account links to an ingredient by hand ([TextMappings]). */
    val mappings = ingredientScope.mappings
    val stock = ingredientScope.stock
    /**
     * The shopping list's store, built before the list's rules: the stores the account shops at ([shops]) are read
     * through it, and the recipes, the plan and the deal verdicts need those first.
     */
    private val shoppingStore = ShoppingStore(db, accountId)
    /** The stores the account shops at ([ShopChoice]). */
    val shops = ShopChoice(shoppingStore)
    /** The recipes' store and the classes with their rules ([RecipeScope]). */
    val recipes = RecipeScope(
        db, ingredients, accountId, today,
        shops = shops::inUse,
        weekOffers = { start, stores -> WeekOffers.of(prices, ingredients, start, stores) },
        pricing = { from, until -> prices.pricing(ingredients, from, until, shops.inUse()) },
        deleted = deletedRecipes,
    )
    /** The account's profile, with the targets and portions every feature reads ([Profiles]). */
    val profiles = Profiles(ProfileStore(db, accountId))
    val pictures = RecipePictures(recipes.store, imageDir, accountId)
    val sections = ShopSections(ingredients, prices)
    val dealVerdicts = DealVerdictRepository(PriceStore(db), offers, ingredients, shops::inUse)
    /** The verdicts on today's offers, judged once for the request: the shopping list's advice and its answer share them. */
    val judgement by lazy { dealVerdicts.judgement(Instant.now()) }
    val offerExclusions = ExcludedOffers(OfferExclusionStore(db, accountId), ingredients)
    /** The plan's store and the classes with its rules ([PlanScope]). */
    val plan by lazy {
        PlanScope(
            db, accountId, recipes, profiles, stock,
            offersByIngredient = { from, until -> prices.offers(ingredients, from, until) },
            pricing = { from, until -> prices.pricing(ingredients, from, until, shops.inUse()) },
            shops = shops::inUse,
            freshPacks = { prices.freshPacks(ingredients, sections.keepsByIngredient(sections.byIngredient())) },
            today = today,
        )
    }
    val standardMeals by lazy { StandardMealRepository(plan.store, recipes.candidates, recipes.mine, ingredients, stock, plan.changes, plan.keptMeals, profiles) }
    /** The classes with the shopping list's rules, on its store ([ShoppingScope]). */
    val shopping by lazy {
        ShoppingScope(
            shoppingStore, db, plan, recipes, profiles, ingredients, stock, prices, sections,
            shops = shops::inUse,
            withVerdicts = { judgement.onOffers(it) },
            // The days each food was logged, handed over from the diary, so that the list does not use the tracking.
            daysLogged = { from, until -> tracking.diary.daysLogged(from, until) },
            today = today,
        )
    }
    /** The tracking's store and the classes with its rules ([TrackingScope]). */
    val tracking by lazy { TrackingScope(db, accountId, plan.weekMeals, profiles, ingredients, recipes.servings, recipes.picks, removedEntries.of(accountId)) }
    val notifications by lazy { DueNotifications(shopping.view, plan.weekMeals, plan.spares, tracking.weights::lastWeighed, tracking.weights::weighedOn, profiles, shops::inUse, today) }
    val generation by lazy { generator?.let { GenerationService(it, recipes.edits, recipes.view, recipes.mine, ingredients, stock, profiles, plan.weekMeals, offers, shops::inUse) } }
}
