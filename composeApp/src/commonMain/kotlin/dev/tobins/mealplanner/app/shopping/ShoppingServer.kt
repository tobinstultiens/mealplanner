package dev.tobins.mealplanner.app.shopping

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.MappingRequest
import dev.tobins.mealplanner.api.OfferExclusions
import dev.tobins.mealplanner.api.ShoppingAlways
import dev.tobins.mealplanner.api.ShoppingCheck
import dev.tobins.mealplanner.api.ShoppingProductInput
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.Msg
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ingredients
import dev.tobins.mealplanner.app.linkText
import dev.tobins.mealplanner.app.prices.ExclusionChange
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.load
import dev.tobins.mealplanner.app.ui.plainReason

/** What the shopping list needs from the server; failures come back as [Load.Failed], never thrown. */
internal interface ShoppingServer {
    suspend fun list(weekStart: String): Load<WeekShopping>

    /** [shown]: what the phone showed of the row as it was ticked. */
    suspend fun check(weekStart: String, key: String, checked: Boolean, shown: ShoppingCheck.Shown? = null): Load<WeekShopping>

    /** Says that the rest of a ticked row that needs more is bought too (issue 816); [shown] as in [check]. */
    suspend fun tickAgain(weekStart: String, key: String, shown: ShoppingCheck.Shown?): Load<WeekShopping>

    suspend fun addExtra(weekStart: String, name: String): Load<WeekShopping>

    suspend fun removeExtra(weekStart: String, id: Long): Load<WeekShopping>

    /** Puts the suggestion to stock up on [ingredientId] on the list, as an own item. */
    suspend fun addStockUp(weekStart: String, ingredientId: Long): Load<WeekShopping>

    /** Puts the food [ingredientId], probably at home, on the list as one to buy; with [toBuy] false undoes that (issue 782). */
    suspend fun setToBuy(weekStart: String, ingredientId: Long, toBuy: Boolean): Load<WeekShopping>

    /** Sets the food [ingredientId] to always at home or always to buy, every week; with null the rule decides again (issue 784). */
    suspend fun setAlways(weekStart: String, ingredientId: Long, always: ShoppingAlways?): Load<WeekShopping>

    /** Takes [product] for the food [ingredientId], every week (issue 683). */
    suspend fun chooseProduct(weekStart: String, ingredientId: Long, product: ShoppingProductInput): Load<WeekShopping>

    /** Clears the product taken for the food [ingredientId]. */
    suspend fun clearProduct(weekStart: String, ingredientId: Long): Load<WeekShopping>

    /** The account's foods, to choose which one a row is (issue 795). */
    suspend fun foods(): Load<List<Ingredient>>

    /** Links the text of a line to the food [ingredientId], for every recipe with that text; the list is not in the answer. */
    suspend fun linkText(text: String, ingredientId: Long): Load<Ingredient>

    /** Takes the link of [text] away. */
    suspend fun unlinkText(text: String): Load<Unit>

    /** Makes or takes back one "Not this ingredient" ([ExclusionChange]); the answer is the account's list of them. */
    suspend fun setExcluded(change: ExclusionChange): Load<OfferExclusions>

    /** The account's "Not this ingredient" list. */
    suspend fun exclusions(): Load<OfferExclusions>
}

internal fun ApiClient.shoppingServer(): ShoppingServer = object : ShoppingServer {
    override suspend fun list(weekStart: String) = load { weekShopping(weekStart) }

    override suspend fun check(weekStart: String, key: String, checked: Boolean, shown: ShoppingCheck.Shown?) =
        load { setWeekShoppingChecked(weekStart, key, checked, shown) }

    override suspend fun tickAgain(weekStart: String, key: String, shown: ShoppingCheck.Shown?) = load { tickWeekShoppingAgain(weekStart, key, shown) }

    override suspend fun addExtra(weekStart: String, name: String) = load { addWeekShoppingExtra(weekStart, name) }

    override suspend fun removeExtra(weekStart: String, id: Long) = load { removeWeekShoppingExtra(weekStart, id) }

    override suspend fun addStockUp(weekStart: String, ingredientId: Long) = load { putStockUpOnList(weekStart, ingredientId) }

    override suspend fun setToBuy(weekStart: String, ingredientId: Long, toBuy: Boolean) =
        load { (this@shoppingServer).setToBuy(weekStart, ingredientId, toBuy) }

    override suspend fun setAlways(weekStart: String, ingredientId: Long, always: ShoppingAlways?) =
        load { (this@shoppingServer).setAlways(weekStart, ingredientId, always) }

    override suspend fun chooseProduct(weekStart: String, ingredientId: Long, product: ShoppingProductInput) =
        load { chooseShoppingProduct(weekStart, ingredientId, product) }

    override suspend fun clearProduct(weekStart: String, ingredientId: Long) = load { clearShoppingProduct(weekStart, ingredientId) }

    override suspend fun foods() = load { ingredients() }

    override suspend fun linkText(text: String, ingredientId: Long) = load { (this@shoppingServer).linkText(MappingRequest(text, ingredientId)) }

    override suspend fun unlinkText(text: String) = load { (this@shoppingServer).unlinkText(text) }

    override suspend fun setExcluded(change: ExclusionChange) = load { setOfferExcluded(change.request, change.excluded) }

    override suspend fun exclusions() = load { offerExclusions() }
}

/**
 * Something to tell the user in a snackbar the next time the list shows: [msg] filled in with
 * [detail]. [technical] is an exception's own text that goes with it, kept behind "Details".
 */
internal class Notice(val msg: Msg, val detail: String, val technical: String? = null)

/** The notice that [msg] failed because of [failed]: a plain sentence, and the exception's text behind "Details". */
internal fun noticeFor(msg: Msg, failed: Load.Failed): Notice =
    if (failed.technical) Notice(msg, plainReason(failed), failed.message) else Notice(msg, failed.message)

