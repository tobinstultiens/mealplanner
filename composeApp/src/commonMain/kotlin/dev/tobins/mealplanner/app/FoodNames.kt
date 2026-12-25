package dev.tobins.mealplanner.app

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.search.folded

/** The names the food is found by, for comparing: its own, and its NEVO food's in either language with its synonym. */
internal fun Ingredient.foldedNames(): List<String> = listOfNotNull(name, food?.nameEn, food?.nameNl, food?.synonym).map(::folded)

/**
 * The account's foods with [query] in one of their names ([foldedNames]), those whose own name starts with it first; none for
 * fewer than two letters. The recipe editor's search and the shopping list's find the same.
 */
internal fun List<Ingredient>.named(query: String): List<Ingredient> {
    val words = folded(query.trim())
    if (words.length < 2) return emptyList()
    return filter { food -> food.foldedNames().any { words in it } }
        .sortedWith(compareBy({ !folded(it.name).startsWith(words) }, { folded(it.name) }))
}
