package dev.tobins.mealplanner.app.shopping

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.ShoppingGroup
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.api.WeekShopping

/** A row as the tests of the list of the picks need it: [key] doubles as its name, 100 g of it for the Soup. */
internal fun row(key: String, checked: Boolean = false) =
    ShoppingRow(key, key, "Vegetables", grams = 100.0, recipes = listOf("Soup"), checked = checked)

/** The list of [week] with [rows] all under "Any store". */
internal fun weekList(week: String, vararg rows: ShoppingRow) = WeekShopping(week, listOf(ShoppingGroup(null, rows.toList())))

/** The list with [row] added to its "Any store" group, which it gets when it has none. */
internal fun WeekShopping.withExtra(row: ShoppingRow): WeekShopping {
    val any = groups.firstOrNull { it.store == null }
    return if (any == null) copy(groups = groups + ShoppingGroup(null, listOf(row)))
    else copy(groups = groups.map { if (it === any) it.copy(rows = it.rows + row) else it })
}

/** The list with [change] made to every row, wherever it is. */
internal fun WeekShopping.mapRows(change: (ShoppingRow) -> ShoppingRow) = copy(groups = groups.map { group -> group.copy(rows = group.rows.map(change)) })

/** A food of the account named [name], without values. */
internal fun food(id: Long, name: String) = Ingredient(id, name, null, null, null, null, null, false)

/** The food a row "Light mayo" is (issue 795). */
internal val mayonnaise = food(21, "Mayonnaise")
