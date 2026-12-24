package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.ingredients.Catalogue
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
    /** The account's [ShoppingStore], built by `UserScope`: the stores the account shops at ([ShopChoice]) are read through it by the recipes too. */
    val store: ShoppingStore,
    db: Database,
    recipes: RecipeScope,
    ingredients: Catalogue,
    /** The prices and offers of the account's ingredients, which are shared. */
    prices: IngredientPrices,
    sections: ShopSections,
    /** The stores the account shops at: only their offers count for the list and for what a tick saves. */
    shops: () -> Set<Store>,
    /** Euros an extra store must save on top of the other stops to be one too ([ShopChoice.leastSaving]). */
    leastSaving: () -> Double,
    /** On how many days from the first date to the second each food was logged in the diary, by ingredient id. */
    daysLogged: (LocalDate, LocalDate) -> Map<Long, Int>,
    /** Today as the household sees it: the day a tick's saving is worked out for, and the last day counted for eating often. */
    today: () -> LocalDate = ::serverToday,
) {
    /** The products the account takes for its foods on the list (issue 711). */
    private val products = ChosenProducts(store, ingredients)
    /** The foods the account always has at home or always buys (issue 784). */
    private val always = AlwaysChoices(store, ingredients)
    /**
     * The list of the week's picks (issue 474), which suggests what the account eats often to stock up on (issue 475).
     */
    val week = WeekShoppingView(
        store, WeekTicks(store), recipes.picks, recipes.candidates, ingredients, sections::byIngredient, shops, leastSaving,
        weekOffers = { start, stores -> WeekOffers.of(prices, ingredients, start, stores) },
        productImages = { prices.productImages(ingredients) },
        regularPacks = { prices.regularPacks(ingredients) },
        eatenOften = EatenOften(ingredients, daysLogged, today),
        chosen = products::byFood,
        alwaysSet = always::byFood,
        compareWords = { FoodsInUse.words(ingredients) },
    )
    /** The foods the account uses, for the night's fetch of their products at the stores ([FoodsInUse], issue 690). */
    val foodsInUse = FoodsInUse(week, ingredients, today)
    private val ticking = Ticking(store, shops, PriceHistory(PriceStore(db))::offered, today)
    val weekChanges = WeekShoppingChanges(store, week, ticking, OwnItems(store), ingredients, products, always)
}
