package dev.tobins.mealplanner.api

import kotlinx.serialization.Serializable

/**
 * The shopping list of the week's picks (`GET /api/shopping/{weekStart}`, issue 474): what the recipes picked for the
 * week starting on Monday [weekStart] (ISO) need for all their servings, the same ingredient of several picks added up,
 * and the account's own items. Nothing is taken off for what is at home, which is not known. The rows are in [groups], one per store with
 * the offers they go by and then "Any store"; [saving] is what this week's offers save on the list, the sum of the
 * groups' savings. A store that saves too little more than the others ([ShopsSetting.leastSaving], issue 786) is no stop, and
 * its offers put no row in a group.
 *
 * A row to buy says what it costs ([ShoppingRow.price], issue 787), and [price] is the sum of those, per group too
 * ([ShoppingGroup.price]); [unpriced] counts the rows to buy without a known price, which the sum leaves out.
 *
 * A row is ticked with a [ShoppingCheck] (`PUT /api/shopping/{weekStart}`), ticked again for what it needs now with a
 * [ShoppingRowKey] (`PUT .../again`), and own items are added with a [ShoppingExtraInput] (`POST .../extras`) and deleted
 * (`DELETE .../extras/{id}`); each answers the list.
 *
 * [stockUp] suggests what the account eats often and is on offer this week (issue 475): a suggestion is put on the list
 * as an own item (`PUT .../stock-up/{ingredientId}`) or dismissed for the week (`DELETE .../stock-up/{ingredientId}`),
 * each answering the list.
 *
 * A row can be of so little that it is probably at home ([ShoppingRow.atHome], issue 782), and [seasonings] are the foods
 * that only season, which are no rows. Either is put on the list as to buy that week (`PUT .../to-buy/{ingredientId}`),
 * which makes it a row like the others, and back (`DELETE .../to-buy/{ingredientId}`), each answering the list.
 *
 * A food can have a product the account takes for it (issue 711): a [ShoppingProductInput] chooses or changes it
 * (`PUT .../product/{ingredientId}`) and `DELETE .../product/{ingredientId}` clears it, each answering the list. It is kept
 * with the food for every week, and its row names it ([ShoppingRow.product]).
 *
 * A food can be set to be always at home or always to buy (issue 784), whatever its amount: a [ShoppingAlwaysInput] sets or
 * changes it (`PUT .../always/{ingredientId}`) and `DELETE .../always/{ingredientId}` leaves it to the rule again, each
 * answering the list. It is kept for every week, and the food's row or seasoning says it ([ShoppingRow.always],
 * [ShoppingSeasoning.always]).
 *
 * It took the place of the list of the plan's days, which issue 479 removed. Its ticks and own items are kept where that
 * list kept them, so a row ticked there was still ticked here for the same week.
 */
@Serializable
data class WeekShopping(
    val weekStart: String,
    val groups: List<ShoppingGroup>,
    /**
     * Always empty since issue 784, and kept for the installed apps: a staple ([Ingredient.isStaple]) is always at home
     * ([ShoppingAlways.AT_HOME]), so it is a row or a seasoning that says so.
     */
    val staples: List<String> = emptyList(),
    /** Seasoning and garnish the picks use "to taste", without an amount. */
    val toTaste: List<String> = emptyList(),
    /**
     * Euros this week's offers save on the rows, the sum of [ShoppingGroup.saving]; 0 when nothing is known to be saved.
     * Rows probably at home ([ShoppingRow.atHome]) count too, as an app that does not set them apart shows this sum with
     * them on its list; one that does adds up the rows it shows.
     */
    val saving: Double = 0.0,
    /** What the account eats often that is on offer this week and not on the list, the most days first, then by name. */
    val stockUp: List<StockUpSuggestion> = emptyList(),
    /**
     * Euros the rows with a chosen product cost at it, the sum of [ShoppingGroup.productsPrice]; 0 without one. The other
     * rows have no price on the list, so this is not what the whole list costs.
     */
    val productsPrice: Double = 0.0,
    /**
     * The foods the picks use that only season (garam masala, baking powder, salt or a pinch of pepper without an amount),
     * in walking order: probably at home, and no row unless put on the list as to buy, always to buy or ticked off. Not
     * among them are a food that has a row, water, a fresh food "to taste" (parsley to garnish) unless it is always at home,
     * and a line linked to no food.
     */
    val seasonings: List<ShoppingSeasoning> = emptyList(),
    /**
     * Euros the list costs as far as that is known (issue 787): the sum of [ShoppingGroup.price], to the cent the sum of
     * the rows' [ShoppingRow.price]. Ticking a row does not change it. Null when no row says a price, and from a server
     * before this field.
     */
    val price: Double? = null,
    /**
     * How many rows to buy, ticked ones and own items too, say no price, so that [price] is without them: the sum of
     * [ShoppingGroup.unpriced]. What is probably at home and bought rows no pick needs are no rows to buy.
     */
    val unpriced: Int = 0,
)

/**
 * A food of the account's catalogue ([ingredientId], [name]) that only seasons the picks titled [recipes]
 * ([WeekShopping.seasonings]). [always] is what is set for it: [ShoppingAlways.AT_HOME], or null when the rule put it here.
 */
@Serializable
data class ShoppingSeasoning(
    val ingredientId: Long,
    val name: String,
    val recipes: List<String> = emptyList(),
    val always: ShoppingAlways? = null,
)

/** What an account set for a food, on every week's list and whatever the amount (issue 784): it always has it at home, or always buys it. */
@Serializable
enum class ShoppingAlways { AT_HOME, BUY }

/** `PUT /api/shopping/{weekStart}/always/{ingredientId}`: what to set for the food (issue 784); `DELETE` there leaves it to the rule again. */
@Serializable
data class ShoppingAlwaysInput(val always: ShoppingAlways)

/**
 * The rows of a [WeekShopping] to buy at one [store]: those whose [ShoppingRow.offer] is that store's, and those whose
 * chosen product ([ShoppingRow.product]) is. [store] is null for "Any store", which comes last: the rows without either, and
 * those whose offers are all at stores that are no stop ([ShoppingRow.offerElsewhere]), which save nothing;
 * the stores come in the order of [Store]. A group without rows is left out. [saving] is the sum of its rows'
 * [ShoppingRow.saving], [productsPrice] of their [ShoppingProduct.price], those probably at home ([ShoppingRow.atHome]) too.
 * [price] and [unpriced] are of its rows as [WeekShopping.price] and [WeekShopping.unpriced] are of the list's, without
 * what is probably at home.
 */
@Serializable
data class ShoppingGroup(
    val store: Store? = null,
    val rows: List<ShoppingRow>,
    val saving: Double = 0.0,
    val productsPrice: Double = 0.0,
    val price: Double? = null,
    val unpriced: Int = 0,
)

/**
 * One thing to buy on a [WeekShopping], in walking order within its group: by shop section ([category]), then by name.
 * [key] ticks it off and on as on the list of the plan's days: `i<id>` for an ingredient of the catalogue, `t:<text>` for
 * a recipe line linked to none, `x:<id>` for an own item, which has no amounts and no recipes.
 */
@Serializable
data class ShoppingRow(
    val key: String,
    val name: String,
    /** The shop section's title ([dev.tobins.mealplanner.shopping.ShopSection.title]); "Other" when unknown. */
    val category: String,
    /** Total weight the picks need, when every use could be converted to grams; as [ShoppingItem.grams]. */
    val grams: Double? = null,
    /** As [ShoppingItem.knownGrams]: the weight of the uses that could be weighed, when [grams] is null for the others. */
    val knownGrams: Double? = null,
    /** As [ShoppingItem.pieces]. */
    val pieces: Double? = null,
    /** As [ShoppingItem.ownPieces]. */
    val ownPieces: Double? = null,
    /** As [ShoppingItem.otherAmounts]: `1 bag`, `250 ml`. */
    val otherAmounts: List<String> = emptyList(),
    /** The titles of the picks that use it. */
    val recipes: List<String> = emptyList(),
    val checked: Boolean = false,
    /**
     * True for a row that was ticked off and that no pick needs any more (its recipe was unpicked, or no longer uses it):
     * bought, it stays on the list, [checked], with what was bought, under the store of
     * the offer its tick saved with, or "Any store" when it saved nothing. Un-ticking it takes it off.
     */
    val noLongerNeeded: Boolean = false,
    /**
     * The week's best offer of the row's ingredient, at the stores that are a stop, whose deal can be valued
     * ([Offer.paidShare]): the deal the row shows, and the store whose group it is in. Null for a row without one there, also
     * when a store that is no stop has one ([offerElsewhere]).
     */
    val offer: Offer? = null,
    /**
     * The best offer of a row whose offers are all at stores that are no stop (issue 786), with that store
     * ([Offer.store]). The row is under "Any store", and [offer] and [saving] are null: nobody goes there for it. An app that
     * shows it must name the store, which the group does not; [offer] is not used for that, as an app from before this field
     * shows that one without its store. Null for every other row.
     */
    val offerElsewhere: Offer? = null,
    /** Euros [offer] saves on what the picks need of it; null when it can't be worked out, or is less than a cent. */
    val saving: Double? = null,
    /** A picture to recognise the row by: [offer]'s, else the product its regular price comes from. */
    val imageUrl: String? = null,
    /** As [ShoppingItem.boughtGrams]: the weight the row said when it was ticked off. */
    val boughtGrams: Double? = null,
    /** As [ShoppingItem.boughtPieces]. */
    val boughtPieces: Double? = null,
    /** As [ShoppingItem.boughtSaving]: what the row's offer saved when it was ticked off, which stays as it was. */
    val boughtSaving: Double? = null,
    /**
     * The product the account takes for the row's food (issue 711), with what the row costs at it; null for a row
     * without one, and for an own item, a line linked to no food and a bought row no pick needs any more. A row with one
     * is in the group of the product's store and has no [offer] and no [saving]: the week's offers are matched to the
     * food, not to a product, so whether one is on this product is not known.
     */
    val product: ShoppingProduct? = null,
    /**
     * The word the night's fetch asks the stores for the row's food (issue 683): what "Compare" on the row searches, so
     * that it is answered from what is stored. Null for a row that cannot have a [product] (an own item, a line linked to
     * no food, a bought row no pick needs any more) and for a food the night does not ask for.
     */
    val compareWord: String? = null,
    /**
     * True for a row of so little of a food that keeps that it is probably at home, and not one to buy (issue 782,
     * [dev.tobins.mealplanner.shopping.ProbablyAtHome]). It is in its group all the same, so that an app that does not know
     * this field shows it as before. Never for a ticked row, one put on the list as to buy, an own item, a line linked to
     * no food, a row no pick needs any more, or one without [grams], except Salt, which is at home whatever its amount.
     * What is set for the food ([always]) goes before that: always at home it is true whatever the amount, also without
     * one, and always to buy it is false.
     */
    val atHome: Boolean = false,
    /**
     * True for a row that is one to buy only because the account put it on the list as to buy (`PUT .../to-buy/{ingredientId}`):
     * undoing that (`DELETE`) makes it [atHome] again, or takes it off the rows to [WeekShopping.seasonings]. So not for a
     * ticked row, nor for one that is to buy anyway: the picks have come to need so much of it, or it is always to buy
     * ([always]). Never together with [atHome].
     */
    val addedToBuy: Boolean = false,
    /**
     * What to pick up for the row's amount (issue 783): packs of the product taken for the food, else of the pack the
     * [offer] names, else of the product the regular price comes from. Null when no pack is known or it can't be compared
     * with the amount; an app then says the amount rounded up ([dev.tobins.mealplanner.shopping.roundedUpGrams]).
     */
    val pickUp: ShoppingPacks? = null,
    /**
     * True when every amount of the row is a bare count of the food ("2 onions", "2 stuks", "2 large"; not "200 g",
     * "3 cloves", "2 cans" or "2 handvol"), so that [pieces] alone says all that is needed ([dev.tobins.mealplanner.shopping.saysPiecesAlone]).
     */
    val allPieces: Boolean = false,
    /**
     * What all the amounts of the row have in common besides their weight (issue 793): a count in one kind of container or
     * part, or a volume. Null when the amounts differ in that, when one of them has none ("to taste"), and for meat and
     * fish, which are asked for by weight.
     */
    val measure: ShoppingMeasure? = null,
    /**
     * What the row's amount takes of its pack, in millilitres and not rounded, when that pack's size is a volume: the
     * taken product's, else that of [pickUp]. However the recipes write it: what is not measured by volume is converted at
     * the density the packs were counted with, which an app does not have. Null for another pack, without one, when the
     * weight is not known whole and the amounts are not all volumes, and for meat and fish.
     */
    val neededMillilitres: Double? = null,
    /**
     * What the account set for the row's food for every week (issue 784); null when nothing is set and the rule decides, and
     * for an own item and a line linked to no food. It says what is set and not where the row is: a ticked row, and one put
     * on this week's list as to buy ([addedToBuy]), are not at home though the food is set to be always there.
     */
    val always: ShoppingAlways? = null,
    /**
     * What is still to buy of a ticked row (issue 816): the picks have come to need more than was bought of it. Null when what
     * was bought covers the need, as far as the tick remembers it, and for a row that is not ticked, an own item and a row no
     * pick needs any more. The row stays [checked], as an app from before this shows it; one that knows it counts the row as
     * still to get, and ticks the rest off with a [ShoppingRowKey] (`PUT .../again`).
     */
    val stillToBuy: ShoppingRest? = null,
    /**
     * Euros what the row asks for costs, in whole cents (issue 787): the packs to pick up ([pickUp]) at the offer's price
     * where the row is under an offer's store and they meet what the offer asks, else at the regular price; for a row
     * with a [product] its [ShoppingProduct.price], so that an app says one of the two; without packs the weight at the
     * price per kilo ([priceAbout]). Of a ticked row it is what the whole need costs, also with [stillToBuy]. It is the
     * stored prices' answer, so it need not add up with [saving], which is of the need's weight and not of whole packs.
     * Null when no price is known, and for a row that is not one to buy: probably at home, also once ticked, or bought
     * with no pick needing it.
     */
    val price: Double? = null,
    /** True when [price] is not of the packs one takes home but of a weight, or of one pack of an unknown number: "about". */
    val priceAbout: Boolean = false,
    /**
     * The store whose price [price] is: the offer's, the [product]'s, or that of the regular price (Albert Heijn's), also
     * in part, as for the packs an offer of another store does not cover. An app names it where it is not the store of the
     * row's group, "Any store" included. Null without a [price] and for a price the account set by hand, which is no store's.
     */
    val priceStore: Store? = null,
)

/**
 * What is still to buy of a ticked row ([ShoppingRow.stillToBuy]), in what the row says its own amount in: packs ([pickUp]),
 * a count or a volume ([measure]), [pieces], beside their weight for meat and fish, or [grams], none of them rounded but the
 * packs and the counts, which are whole ones. All null when more is needed but how much can't be told, as part of the row's
 * amount has no weight ("200 g + 2 bags" after "200 g + 1 bag"): an app then says the row's whole amount.
 */
@Serializable
data class ShoppingRest(
    val pickUp: ShoppingPacks? = null,
    val measure: ShoppingMeasure? = null,
    val pieces: Double? = null,
    val grams: Double? = null,
)

/**
 * [amount] of [unit], not rounded: millilitres ([dev.tobins.mealplanner.shopping.MILLILITRES]), or a count of the
 * [dev.tobins.mealplanner.shopping.BuyingUnit] with that key, or, with [asWritten], of a word the server does not know, to
 * be said as it stands. [drink] is true for a volume of what one buys by the volume,
 * which is then said so also without a pack. An app that does not know a unit that is not [asWritten] says the row
 * without it.
 */
@Serializable
data class ShoppingMeasure(val amount: Double = 0.0, val unit: String = "", val drink: Boolean = false, val asWritten: Boolean = false)

/** [count] packs of [size], the pack's size as the store writes it ("250 g", "6 stuks"): what to pick up for a row. */
@Serializable
data class ShoppingPacks(val count: Int = 1, val size: String = "")

/**
 * The product an account takes for a food on its shopping list (issue 711): a store's product ([store], the store's own
 * number [id]) as the comparison of products stored it ([ComparedProduct]). [name], [packSize], [packPrice] and
 * [imageUrl] are what the stored products say of it now, [packPrice] as of [priceKnownAt] (ISO instant); when the
 * stored products no longer hold it ([stored] false) they are the last ones the list showed, and [promotion] is null.
 *
 * [packs] is what the row's amount needs of the pack: its weight by the pack's weight, or its pieces by the pack's
 * pieces where every amount counts whole ones of the food, rounded up to whole packs; null when the two can't be compared
 * (a row with an amount in bags, or partly by weight and partly counted, or a pack without a size). [price] is [packs] times [packPrice], one pack when [packs] is null; null without a price. The
 * row's price is the product's regular price: [promotion], the store's text of an offer on it, is named and not counted.
 */
@Serializable
data class ShoppingProduct(
    /** Null only to an app that does not know the store, a later one (README, "API compatibility"). */
    val store: Store? = null,
    val id: String,
    val name: String,
    val packSize: String? = null,
    val packPrice: Double? = null,
    val priceKnownAt: String? = null,
    val stored: Boolean = true,
    val packs: Int? = null,
    val price: Double? = null,
    val promotion: String? = null,
    val imageUrl: String? = null,
)

/**
 * The product to take for a food on the shopping list (`PUT /api/shopping/{weekStart}/product/{ingredientId}`, issue 711):
 * [store]'s product [id], one the comparison of products stored.
 */
@Serializable
data class ShoppingProductInput(val store: Store, val id: String)

/**
 * A food of the account's catalogue ([ingredientId], [name]) logged in the diary on [days] of the last [ofDays] days, that
 * has an [offer] this week at one of the account's stores: the deal and the store, as a row of it would show
 * ([ShoppingRow.offer]). Suggested to stock up on while it is cheap, until it is on the list or dismissed for the week.
 */
@Serializable
data class StockUpSuggestion(
    val ingredientId: Long,
    val name: String,
    val days: Int,
    val ofDays: Int,
    val offer: Offer,
)
