// Frozen from v0.1.20 (1c3583ef094991e8c1ac0691e7435a6bdf949502) by scripts/freeze-api.sh. Do not edit: freeze again after a release.
package dev.tobins.mealplanner.released.api

import kotlinx.serialization.Serializable

/**
 * The shopping list of the week's picks (`GET /api/shopping/{weekStart}`, issue 474): what the recipes picked for the
 * week starting on Monday [weekStart] (ISO) need for all their servings, the same ingredient of several picks added up,
 * and the account's own items. Nothing is taken off for what is at home. The rows are in [groups], one per store with
 * the offers they go by and then "Any store"; [saving] is what this week's offers save on the list, the sum of the
 * groups' savings.
 *
 * A row is ticked with a [ShoppingCheck] (`PUT /api/shopping/{weekStart}`), ticked again for what it needs now with a
 * [ShoppingRowKey] (`PUT .../again`), and own items are added with a [ShoppingExtraInput] (`POST .../extras`) and deleted
 * (`DELETE .../extras/{id}`); each answers the list.
 *
 * [stockUp] suggests what the account eats often and is on offer this week (issue 475): a suggestion is put on the list
 * as an own item (`PUT .../stock-up/{ingredientId}`) or dismissed for the week (`DELETE .../stock-up/{ingredientId}`),
 * each answering the list.
 *
 * A food can have a product the account takes for it (issue 711): a [ShoppingProductInput] chooses or changes it
 * (`PUT .../product/{ingredientId}`) and `DELETE .../product/{ingredientId}` clears it, each answering the list. It is kept
 * with the food for every week, and its row names it ([ShoppingRow.product]).
 *
 * It took the place of the list of the plan's days, which issue 479 removed. Its ticks and own items are kept where that
 * list kept them, so a row ticked there was still ticked here for the same week.
 */
@Serializable
data class WeekShopping(
    val weekStart: String,
    val groups: List<ShoppingGroup>,
    /** Names of staples the picks use, as a reminder to check the cupboard: they are never rows. */
    val staples: List<String> = emptyList(),
    /** Seasoning and garnish the picks use "to taste", without an amount. */
    val toTaste: List<String> = emptyList(),
    /** Euros this week's offers save on the rows, the sum of [ShoppingGroup.saving]; 0 when nothing is known to be saved. */
    val saving: Double = 0.0,
    /** What the account eats often that is on offer this week and not on the list, the most days first, then by name. */
    val stockUp: List<StockUpSuggestion> = emptyList(),
    /**
     * Euros the rows with a chosen product cost at it, the sum of [ShoppingGroup.productsPrice]; 0 without one. The other
     * rows have no price on the list, so this is not what the whole list costs.
     */
    val productsPrice: Double = 0.0,
)

/**
 * The rows of a [WeekShopping] to buy at one [store]: those whose [ShoppingRow.offer] is that store's, and those whose
 * chosen product ([ShoppingRow.product]) is. [store] is null for "Any store", the rows without either, which comes last;
 * the stores come in the order of [Store]. A group without rows is left out. [saving] is the sum of its rows'
 * [ShoppingRow.saving], [productsPrice] of their [ShoppingProduct.price].
 */
@Serializable
data class ShoppingGroup(
    val store: Store? = null,
    val rows: List<ShoppingRow>,
    val saving: Double = 0.0,
    val productsPrice: Double = 0.0,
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
     * The week's best offer of the row's ingredient at the account's stores whose deal can be valued
     * ([Offer.paidShare]): the deal the row shows, and the store whose group it is in. Null for a row without one.
     */
    val offer: Offer? = null,
    /**
     * Euros [offer] saves on what the picks need of it, as the picks count it (each pick's [RecipeOffer.savingPerServing]
     * times its servings); null when it can't be worked out, or saves less than a cent on them.
     */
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
)

/**
 * The product an account takes for a food on its shopping list (issue 711): a store's product ([store], the store's own
 * number [id]) as the comparison of products stored it ([ComparedProduct]). [name], [packSize], [packPrice] and
 * [imageUrl] are what the stored products say of it now, [packPrice] as of [priceKnownAt] (ISO instant); when the
 * stored products no longer hold it ([stored] false) they are the last ones the list showed, and [promotion] is null.
 *
 * [packs] is what the row's amount needs of the pack: its weight by the pack's weight, or its pieces by the pack's
 * pieces, rounded up to whole packs; null when the two can't be compared (a row with amounts that can't be weighed, a
 * pack without a size). [price] is [packs] times [packPrice], one pack when [packs] is null; null without a price. The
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
