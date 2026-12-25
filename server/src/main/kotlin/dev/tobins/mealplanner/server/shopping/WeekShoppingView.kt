package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.ShoppingAlways
import dev.tobins.mealplanner.api.ShoppingGroup
import dev.tobins.mealplanner.api.ShoppingItem
import dev.tobins.mealplanner.api.ShoppingMeasure
import dev.tobins.mealplanner.api.ShoppingPacks
import dev.tobins.mealplanner.api.ShoppingProduct
import dev.tobins.mealplanner.api.ShoppingRest
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.api.ShoppingSeasoning
import dev.tobins.mealplanner.api.StockUpSuggestion
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.server.ingredients.Catalogue
import dev.tobins.mealplanner.server.ingredients.ShoppingKey
import dev.tobins.mealplanner.server.prices.RegularPack
import dev.tobins.mealplanner.server.recipes.Picks
import dev.tobins.mealplanner.server.recipes.RecipeCandidates
import dev.tobins.mealplanner.server.recipes.WeekOffers
import dev.tobins.mealplanner.server.recipes.parseWeek
import dev.tobins.mealplanner.shopping.ProbablyAtHome
import dev.tobins.mealplanner.shopping.ShopSection
import dev.tobins.mealplanner.shopping.bestOffer
import java.time.LocalDate

/**
 * The shopping list of the week's picks (issue 474) as the app shows it ([WeekShopping]), which every change of it
 * answers ([WeekShoppingChanges]): what the picks need for all their servings, added up per ingredient ([shoppingNeeds]),
 * and the account's own items, with their ticks ([WeekTicks]) and the week's offers at those of the account's stores that
 * are worth a stop ([stops], issue 786), and what the account eats often that is on offer, to stock up on ([EatenOften], issue 475).
 * Nothing is known of what is at home, so nothing is taken off for it: a row of so little that it is probably there says so
 * ([ProbablyAtHome], issue 782), and stays in its group, as an app from before then shows it there. What the account set
 * for a food, that it always has it at home or always buys it ([AlwaysChoices], issue 784), goes before that guess.
 * Each row to buy says what it costs by the stored prices ([priceOf], issue 787), and the groups and the list the sum.
 */
class WeekShoppingView(
    private val store: ShoppingStore,
    private val weekTicks: WeekTicks,
    private val picks: Picks,
    private val recipes: RecipeCandidates,
    private val ingredients: Catalogue,
    /** The shop section of each of the account's ingredients, by id. */
    private val sections: () -> Map<Long, ShopSection>,
    /** The stores the account shops at: only their offers count. */
    private val shops: () -> Set<Store>,
    /** Euros an extra store must save on top of the other stops to be one too ([stops]). */
    private val leastSaving: () -> Double,
    /** The prices and best offers of the week starting on a date, at some stores ([WeekOffers.of]). */
    private val weekOffers: (LocalDate, Set<Store>) -> WeekOffers,
    /** The picture of the product each of the account's ingredients is priced with, by id. */
    private val productImages: () -> Map<Long, String>,
    /** The pack of the product each of the account's ingredients is priced with, by id. */
    private val regularPacks: () -> Map<Long, RegularPack>,
    /** What the account eats often, suggested to stock up on by the week's offers. */
    private val eatenOften: EatenOften,
    /** The products the account takes for its foods, by ingredient id ([ChosenProducts.byFood]). */
    private val chosen: () -> Map<Long, ChosenProduct>,
    /** The foods the account always has at home or always buys, by ingredient id ([AlwaysChoices.byFood]). */
    private val alwaysSet: () -> Map<Long, ShoppingAlways>,
    /** The word the night's fetch asks the stores for each food, by ingredient id ([FoodsInUse.words]): a row's "Compare". */
    private val compareWords: () -> Map<Long, String> = { emptyMap() },
) {
    /**
     * A row of the list: [item] says it with its amounts, recipes, tick and regular price, which a tick remembers and what
     * the phone showed is bounded by ([Ticking.insertTick]); with the [offer] it shows, what that
     * saves on it ([saving]), the [store] whose group it is in, the best offer at a store that is no stop where it has none
     * at one that is ([offerElsewhere]), whether no pick needs it any more ([noLongerNeeded]),
     * the [product] the account takes for its food, the packs to [pickUp] for it ([packsToPickUp]),
     * what its amounts share ([measure]), what it takes of a pack sold by volume ([neededMillilitres]), whether it is probably at home ([atHome]), and whether it would be, or
     * would be no row, had the account not put it on the list as to buy ([addedToBuy]), and what is [stillToBuy] of it once ticked.
     * [toBuy] says whether it counts towards the list's price, which [price] is its part of: not what is probably at home,
     * ticked or not, so that a tick leaves the sum as it is.
     */
    internal class ListedRow(
        val item: ShoppingItem,
        val offer: Offer?,
        val saving: Double?,
        val store: Store?,
        val noLongerNeeded: Boolean,
        val product: ShoppingProduct? = null,
        val atHome: Boolean = false,
        val addedToBuy: Boolean = false,
        val pickUp: ShoppingPacks? = null,
        val allPieces: Boolean = false,
        val measure: ShoppingMeasure? = null,
        val neededMillilitres: Double? = null,
        val stillToBuy: ShoppingRest? = null,
        val offerElsewhere: Offer? = null,
        val toBuy: Boolean = false,
        val price: RowPrice? = null,
    ) {
        /** The id of the row's food; null for an own item and a line linked to no food. */
        val foodId: Long? get() = (ShoppingKey.parseOrNull(item.key) as? ShoppingKey.Ingredient)?.id

        /** What the row saves as it is ticked now, which its tick keeps: [saving], with its offer's store when that is above 0. */
        fun savingNow(): Saving = (saving ?: 0.0).let { euros -> Saving(euros, offer?.store?.takeIf { euros > 0 }) }
    }

    /**
     * The list of the week starting [start] before it is put in groups: its rows, the foods that only season and are no row
     * ([seasonings]), the "to taste" names, the suggestions to stock up, and what is set for the account's foods for every
     * week ([always]). [onList] holds the ingredients of its rows by id, [ownItems] its own items' names
     * ([EatenOften.ownItemKey]): what [EatenOften] leaves out.
     */
    internal class Listed(
        val start: LocalDate,
        val rows: List<ListedRow>,
        val seasonings: List<ShoppingNeed>,
        val toTaste: List<String>,
        val stockUp: List<StockUpSuggestion>,
        val always: Map<Long, ShoppingAlways>,
        private val onList: Set<Long>,
        private val ownItems: Set<String>,
    ) {
        /** Whether the list has a row of [ingredient] already: one of what the picks need, a bought one, or an own item of its name. */
        fun has(ingredient: Ingredient): Boolean = ingredient.id in onList || EatenOften.ownItemKey(ingredient.name) in ownItems

        /** Whether the picks use [ingredient], as a row or as what only seasons: what can be put on the list as to buy. */
        fun picksUse(ingredient: Ingredient): Boolean {
            val key = ShoppingKey.Ingredient(ingredient.id)
            return rows.any { !it.noLongerNeeded && it.item.key == key.toString() } || seasonings.any { it.key == key }
        }
    }

    /** The list of the week starting [weekStart], a Monday (any other date is a 400). */
    fun get(weekStart: String): WeekShopping = get(parseWeek(weekStart))

    internal fun get(start: LocalDate): WeekShopping = list(start).answer(compareWords())

    /** The list of the week starting [start] before it is put in groups, for a change to check a suggestion to stock up by. */
    internal fun listed(start: LocalDate): Listed = list(start)

    /** The row of what the picks need under [key] as the list has it now; null for an own item, or a key no pick needs. */
    internal fun neededRow(start: LocalDate, key: ShoppingKey): ListedRow? {
        if (key !is ShoppingKey.Ingredient && key !is ShoppingKey.Text) return null
        return list(start).rows.firstOrNull { !it.noLongerNeeded && it.item.key == key.toString() }
    }

    /**
     * The rows: what the picks need and the own items in walking order, and after them the bought rows no pick needs any
     * more ([bought]). A row whose ingredient has an offer this week at one of the [stops], with a deal that can be valued,
     * shows the best one there by the shared rule ([bestOffer]), is in its store's group and saves what that takes off its
     * amount ([savingOn]). With offers at other stores only, it is under "Any store" as a row without an offer, for what it
     * saves and what to pick up too, as nobody goes there for it; it names the best one apart ([ListedRow.offerElsewhere]). An own item has no amount, so its offer saves nothing known. The
     * suggestions to stock up go by the offers of all the account's stores, and leave out what has a row
     * ([EatenOften.suggestions]).
     *
     * A row of a food with a chosen product (issue 711) goes by that product instead, also where another store's offer
     * or the price lookup's product is cheaper: it names the product, costs what the product costs for its amount
     * ([ChosenProduct.on]), and is in the product's store's group. It shows no offer and saves nothing: the week's offers
     * are matched to the food by its names, not to a product, so whether one is on the chosen product is not known.
     *
     * What only seasons is no row, unless the account put it on the list as to buy ([ShoppingKey.ToBuy]), always buys it or
     * ticked it off: bought, it stays a row, also when it is no longer to buy.
     *
     * What the account set for a food ([AlwaysChoices]) goes before the rule, and what it put on this week's list as to buy
     * before a food being always at home.
     */
    private fun list(start: LocalDate): Listed {
        val picked = picks.toShopFor(start)
        val lines = recipes.linesWithIngredients(picked.map { it.recipeId })
        val sectionOf = sections()
        val resolve = ingredients.resolver()
        val always = alwaysSet()
        val needs = shoppingNeeds(picked.map { PlannedRecipe(it.recipeId, it.title, it.servings.toDouble()) }, lines, sectionOf, resolve, always.keys)
        val ownRows = store.ownItemsOf(start)
        val week = weekOffers(start, shops())
        val ticks = weekTicks.of(start)
        // Only own items on this week's list come back, so one with a week it was bought in was ticked off in this one.
        val ticked = ticks.keys + ownRows.filter { it.boughtWeek != null }.map { ShoppingKey.Extra(it.id) }
        val toBuy = ticks.keys.mapNotNullTo(HashSet()) { (it as? ShoppingKey.ToBuy)?.id }
        val (seasoningRows, seasonings) = needs.seasonings.partition {
            it.key in ticks || it.ingredient?.id in toBuy || always[it.ingredient?.id] == ShoppingAlways.BUY
        }
        val onlySeason = seasoningRows.mapTo(HashSet()) { it.key }
        val images = productImages()
        val packs = regularPacks()
        val offers = week.offers.mapValues { (_, onOffer) -> onOffer.filter { it.paidShare != null } }
        val products = chosen()
        val listedNeeds = (needs.needs + seasoningRows + ownNeeds(ownRows, sectionOf, ingredients)).sortedWith(walkingOrder)
        val placed = listedNeeds.map { need ->
            val id = need.ingredient?.id
            // Only a row of a food has a product or a setting: not an own item, though it may be named like one.
            val food = (need.key as? ShoppingKey.Ingredient)?.id
            val taken = food?.let { products[it] }
            val product = taken?.on(need)
            // What the row is unless it is put on the list as to buy or ticked off.
            val probablyAtHome = when (food?.let { always[it] }) {
                ShoppingAlways.AT_HOME -> true
                ShoppingAlways.BUY -> false
                null -> need.key in onlySeason || need.isProbablyAtHome(taken?.packGrams(need.ingredient) ?: packs[id]?.grams)
            }
            PlacedNeed(need, taken, product, id?.takeIf { product == null }?.let { offers[it] }.orEmpty(), probablyAtHome, id in toBuy)
        }
        val stops = stops(
            // Whether or not it is ticked: one probably at home is left out also once ticked, or the tick would move other rows.
            placed.filter { !it.probablyAtHome || it.addedToBuy }.map { row -> RowToBuy(row.offers, row.product?.store) { week.prices.savingOn(row.need, it) } },
            shops(), leastSaving(),
        )
        val needed = placed.map { row ->
            val need = row.need
            val id = need.ingredient?.id
            val product = row.product
            val offer = bestOffer(row.offers.filter { it.store in stops })
            val item = need.toItem(need.key, need.key in ticked, listOfNotNull(offer), id?.let { images[it] }, id?.let { week.prices.perKg[it] }, product)
                .withBought(ticks[need.key])
            // A ticked row is bought, whatever its amount.
            val leftAtHome = need.key !in ticked && row.probablyAtHome
            val regular = id?.let { packs[it] }
            val pickUp = packsToPickUp(need, product, offer, regular)
            val toBuy = !row.probablyAtHome || row.addedToBuy
            ListedRow(
                item, offer, offer?.let { week.prices.savingOn(need, it) }, product?.store ?: offer?.store, noLongerNeeded = false, product,
                atHome = leftAtHome && !row.addedToBuy, addedToBuy = leftAtHome && row.addedToBuy,
                pickUp = pickUp, allPieces = need.allPieces, measure = need.measure,
                neededMillilitres = millilitresNeeded(need, row.taken, product?.packSize ?: pickUp?.size),
                stillToBuy = ticks[need.key]?.let { tick ->
                    stillToBuy(need, tick, product != null) { part -> packsToPickUp(part, row.taken?.on(part), offer, regular) }
                },
                offerElsewhere = if (offer == null) bestOffer(row.offers) else null,
                toBuy = toBuy,
                price = if (toBuy) priceOf(need, product, offer, pickUp, regular, id?.let { week.prices.perKg[it] }) else null,
            )
        }
        val rows = needed + bought(ticks, needed.mapTo(HashSet()) { it.item.key }, sectionOf)
        val onList = listedNeeds.mapNotNullTo(HashSet()) { it.ingredient?.id } +
            rows.mapNotNull { it.foodId }
        val ownItems = ownRows.mapTo(HashSet()) { EatenOften.ownItemKey(it.name) }
        val dismissed = ticks.keys.mapNotNullTo(HashSet()) { (it as? ShoppingKey.StockUpDismissed)?.id }
        val stockUp = eatenOften.suggestions(week.best.filterValues { it.paidShare != null }, onList, ownItems, dismissed)
        return Listed(start, rows, seasonings, needs.toTaste, stockUp, always, onList, ownItems)
    }

    /**
     * Whether what the picks need of this is probably at home by the rule ([ProbablyAtHome]), [packGrams] being the weight of the pack
     * it is sold in. Only of a food whose whole amount is known in grams, so not of a line linked to none, an own item, or
     * an amount in bags; Salt is, whatever its amount.
     */
    private fun ShoppingNeed.isProbablyAtHome(packGrams: Double?): Boolean {
        if (key !is ShoppingKey.Ingredient) return false
        if (ProbablyAtHome.isSalt(name)) return true
        return totalGrams?.let { ProbablyAtHome.isLittle(section, it, packGrams) } == true
    }

    /**
     * A [need] with what decides its store, before the [stops] are known: the product [taken] for its food as the row shows
     * it ([product]), else its [offers] at the account's stores that can be valued; and whether it is [probablyAtHome]
     * unless the account put it on this week's list as to buy ([addedToBuy]).
     */
    private class PlacedNeed(
        val need: ShoppingNeed,
        val taken: ChosenProduct?,
        val product: ShoppingProduct?,
        val offers: List<Offer>,
        val probablyAtHome: Boolean,
        val addedToBuy: Boolean,
    )

    /**
     * The ticked rows of what the picks needed that no pick needs any more ([listed] holds the keys of the rows): bought,
     * they stay on the list with what their tick remembers, in the group of the store their tick saved at. Only ticks that
     * remember their row count: one from before ticks did is no row that was bought. Nor is one of water, which had a row
     * until issue 782. In walking order.
     */
    private fun bought(ticks: Map<ShoppingKey, Tick>, listed: Set<String>, sectionOf: Map<Long, ShopSection>): List<ListedRow> =
        ticks.mapNotNull { (key, tick) ->
            val name = tick.name?.takeUnless(ProbablyAtHome::isWater) ?: return@mapNotNull null
            if ((key !is ShoppingKey.Ingredient && key !is ShoppingKey.Text) || key.toString() in listed) return@mapNotNull null
            ShoppingNeed(key, null, name, (key as? ShoppingKey.Ingredient)?.let { sectionOf[it.id] } ?: ShopSection.OTHER)
        }.sortedWith(walkingOrder).map { need ->
            val tick = ticks[need.key]
            val item = need.toItem(need.key, checked = true, offers = emptyList(), productImage = null, perKg = null).withBought(tick)
            ListedRow(item, offer = null, saving = null, store = tick?.saving?.store, noLongerNeeded = true)
        }

    /** The list in its groups: a store's in the order of [Store], then "Any store"; one without rows is left out. */
    private fun Listed.answer(words: Map<Long, String>): WeekShopping {
        val byStore = rows.groupBy { it.store }
        val groups = (Store.entries + null).mapNotNull { store ->
            byStore[store]?.let { rows ->
                ShoppingGroup(
                    store, rows.map { it.answer(words, always) }, rows.sumOf { it.saving ?: 0.0 }, rows.sumOf { it.product?.price ?: 0.0 },
                    price = sumOfPrices(rows.mapNotNull { it.price?.euros }), unpriced = rows.count { it.toBuy && it.price == null },
                )
            }
        }
        return WeekShopping(
            start.toString(), groups, toTaste = toTaste, saving = groups.sumOf { it.saving }, stockUp = stockUp,
            productsPrice = groups.sumOf { it.productsPrice },
            price = sumOfPrices(groups.mapNotNull { it.price }),
            unpriced = groups.sumOf { it.unpriced },
            seasonings = seasonings.mapNotNull { need ->
                need.ingredient?.let { ShoppingSeasoning(it.id, it.name, need.recipes.toList(), always[it.id]) }
            },
        )
    }

    /**
     * The row as the app gets it. Only a row of a food that a pick needs has the word "Compare" searches ([words]), as only
     * such a row can have a product: not an own item, a line linked to no food, or a bought row no pick needs any more. A
     * bought row of a food does say what is set for it ([always]), which is of the food and not of the picks.
     */
    private fun ListedRow.answer(words: Map<Long, String>, always: Map<Long, ShoppingAlways>) = ShoppingRow(
        key = item.key,
        name = item.name,
        category = item.category,
        grams = item.grams,
        knownGrams = item.knownGrams,
        pieces = item.pieces,
        ownPieces = item.ownPieces,
        otherAmounts = item.otherAmounts,
        recipes = item.recipes,
        checked = item.checked,
        noLongerNeeded = noLongerNeeded,
        offer = offer,
        offerElsewhere = offerElsewhere,
        saving = saving,
        imageUrl = item.imageUrl,
        boughtGrams = item.boughtGrams,
        boughtPieces = item.boughtPieces,
        boughtSaving = item.boughtSaving,
        product = product,
        compareWord = foodId?.takeIf { !noLongerNeeded }?.let { words[it] },
        atHome = atHome,
        addedToBuy = addedToBuy,
        pickUp = pickUp,
        allPieces = allPieces,
        measure = measure,
        neededMillilitres = neededMillilitres,
        always = foodId?.let { always[it] },
        stillToBuy = stillToBuy,
        price = price?.euros,
        priceAbout = price?.about == true,
        priceStore = price?.store,
    )
}
