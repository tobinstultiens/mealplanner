package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.server.accounts.Profiles
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.ingredients.Catalogue
import dev.tobins.mealplanner.server.ingredients.StockKeeping
import dev.tobins.mealplanner.server.plan.PlanScope
import dev.tobins.mealplanner.server.prices.IngredientPrices
import dev.tobins.mealplanner.server.prices.PriceHistory
import dev.tobins.mealplanner.server.prices.PriceStore
import dev.tobins.mealplanner.server.recipes.RecipeScope
import dev.tobins.mealplanner.server.recipes.WeekOffers
import dev.tobins.mealplanner.server.serverToday
import java.time.LocalDate

/**
 * One account's shopping list: the classes with its rules, built together as they call each other, on its [store].
 * The account's id goes to the store alone, so every rule reads and writes that account's list and no other. See
 * docs/architecture.md for what each class does.
 */
class ShoppingScope(
    /**
     * The account's [ShoppingStore], built by `UserScope`: the stores the account shops at ([ShopChoice]) are read
     * through it by the plan and the recipes, which the list's rules need before they can be built.
     */
    val store: ShoppingStore,
    db: Database,
    plan: PlanScope,
    recipes: RecipeScope,
    profiles: Profiles,
    ingredients: Catalogue,
    stock: StockKeeping,
    /** The prices and offers of the account's ingredients, which are shared. */
    prices: IngredientPrices,
    sections: ShopSections,
    /** The stores the account shops at: only their offers count for the advice and for what a tick saves. */
    shops: () -> Set<Store>,
    /** Offers with the price verdicts on them, for the stock-up advice. */
    withVerdicts: (List<Offer>) -> List<Offer>,
    /** On how many days from the first date to the second each food was logged in the diary, by ingredient id. */
    daysLogged: (LocalDate, LocalDate) -> Map<Long, Int>,
    /** Today as the household sees it: the day a tick's saving is worked out for, and the last day counted for eating often. */
    today: () -> LocalDate = ::serverToday,
) {
    private val ticks = WeekTicks(store)
    val needs = WeekNeeds(store, plan.weekMeals, plan.shortfalls, recipes.candidates, ingredients, sections::byIngredient)
    val buyingAhead = BuyingAhead(plan.weekMeals, plan.costs, recipes.candidates, profiles, stock)
    val advice = ListAdvice(store, buyingAhead, ingredients, shops, sections::keepsByIngredient, withVerdicts)
    val view = ShoppingListView(
        ticks, needs, advice, ingredients, stock,
        offersByIngredient = { from, until -> prices.offers(ingredients, from, until) },
        regularPerKg = { prices.perKg(ingredients) },
        productImages = { prices.productImages(ingredients) },
    )
    val ownItems = OwnItems(store, view)
    val ticking = Ticking(store, view, ticks, ownItems, stock, shops, PriceHistory(PriceStore(db))::offered, today)

    /**
     * The list of the week's picks (issue 474), which keeps its ticks and own items with the list above, and suggests what the
     * account eats often to stock up on (issue 475).
     */
    val week = WeekShoppingView(
        store, ticks, recipes.picks, recipes.candidates, ingredients, sections::byIngredient, shops,
        weekOffers = { start, stores -> WeekOffers.of(prices, ingredients, start, stores) },
        productImages = { prices.productImages(ingredients) },
        eatenOften = EatenOften(ingredients, daysLogged, today),
    )
    val weekChanges = WeekShoppingChanges(store, week, ticking, ownItems, ingredients)
}
