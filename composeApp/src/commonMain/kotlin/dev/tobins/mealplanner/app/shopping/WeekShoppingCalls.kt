package dev.tobins.mealplanner.app.shopping

import dev.tobins.mealplanner.api.ShoppingAlways
import dev.tobins.mealplanner.api.ShoppingAlwaysInput
import dev.tobins.mealplanner.api.ShoppingCheck
import dev.tobins.mealplanner.api.ShoppingExtraInput
import dev.tobins.mealplanner.api.ShoppingProductInput
import dev.tobins.mealplanner.api.ShoppingRowKey
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.app.ApiClient
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType

/*
 * The server calls of the shopping list of the week's picks (issues 474, 475 and 782): the list, its ticks, own items, the
 * suggestions to stock up on and the foods probably at home put on the list. Each answers the week's list. They are extensions of [ApiClient], which keeps the address,
 * the login, the errors and the retries for all of them.
 */

suspend fun ApiClient.weekShopping(weekStart: String): WeekShopping = http.get("api/shopping/$weekStart").body()

/** Ticks a row off or back on; [shown] is what the phone showed of the row as it was ticked. */
suspend fun ApiClient.setWeekShoppingChecked(weekStart: String, key: String, checked: Boolean, shown: ShoppingCheck.Shown? = null): WeekShopping =
    http.put("api/shopping/$weekStart") {
        contentType(ContentType.Application.Json)
        setBody(ShoppingCheck(key, checked, shown = shown))
    }.body()

/** Ticks a ticked row again for what it needs now (issue 816): the rest is bought too; [shown] is what the phone showed of the row. */
suspend fun ApiClient.tickWeekShoppingAgain(weekStart: String, key: String, shown: ShoppingCheck.Shown? = null): WeekShopping =
    http.put("api/shopping/$weekStart/again") {
        contentType(ContentType.Application.Json)
        setBody(ShoppingRowKey(key, shown))
    }.body()

/** Puts an own item such as "Coffee" on the list from [weekStart] on. */
suspend fun ApiClient.addWeekShoppingExtra(weekStart: String, name: String): WeekShopping =
    http.post("api/shopping/$weekStart/extras") {
        contentType(ContentType.Application.Json)
        setBody(ShoppingExtraInput(name))
    }.body()

/** Takes the own item [id] (the number in its key `x:<id>`) off the list for good. */
suspend fun ApiClient.removeWeekShoppingExtra(weekStart: String, id: Long): WeekShopping =
    http.delete("api/shopping/$weekStart/extras/$id").body()

/** Takes [product] for the food [ingredientId] on the list, every week from now on (issue 711). */
suspend fun ApiClient.chooseShoppingProduct(weekStart: String, ingredientId: Long, product: ShoppingProductInput): WeekShopping =
    http.put("api/shopping/$weekStart/product/$ingredientId") {
        contentType(ContentType.Application.Json)
        setBody(product)
    }.body()

/** Clears the product taken for the food [ingredientId]: its row is the plain food again. */
suspend fun ApiClient.clearShoppingProduct(weekStart: String, ingredientId: Long): WeekShopping =
    http.delete("api/shopping/$weekStart/product/$ingredientId").body()

/** Puts the suggestion to stock up on [ingredientId] on the list, as an own item. */
suspend fun ApiClient.putStockUpOnList(weekStart: String, ingredientId: Long): WeekShopping =
    http.put("api/shopping/$weekStart/stock-up/$ingredientId").body()

/** Puts the food [ingredientId], which is probably at home, on the list as one to buy that week; with [toBuy] false undoes that (issue 782). */
suspend fun ApiClient.setToBuy(weekStart: String, ingredientId: Long, toBuy: Boolean): WeekShopping {
    val path = "api/shopping/$weekStart/to-buy/$ingredientId"
    return (if (toBuy) http.put(path) else http.delete(path)).body()
}

/** Sets the food [ingredientId] to always at home or always to buy, every week; with null the rule decides again (issue 784). */
suspend fun ApiClient.setAlways(weekStart: String, ingredientId: Long, always: ShoppingAlways?): WeekShopping {
    val path = "api/shopping/$weekStart/always/$ingredientId"
    if (always == null) return http.delete(path).body()
    return http.put(path) {
        contentType(ContentType.Application.Json)
        setBody(ShoppingAlwaysInput(always))
    }.body()
}
