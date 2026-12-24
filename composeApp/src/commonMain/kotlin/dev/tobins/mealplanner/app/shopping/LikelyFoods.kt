package dev.tobins.mealplanner.app.shopping

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.app.foldedNames
import dev.tobins.mealplanner.search.folded

/**
 * The [foods] a line's [text] is likely to mean, the likeliest first: those that share words with it, whether the text's word
 * is part of a name ("mayo", "Mayonnaise") or a name's word part of the text's ("kipfiletblokjes", "Kipfilet"). A later word
 * says more than the ones before it, as "light mayo" is a mayo before it is light; then the shortest name goes first. The
 * server's suggestions (`GET /api/mappings/unmapped`) are not asked: they leave out lines without an amount and all but the
 * fifty texts used most.
 */
internal fun likelyFoods(text: String, foods: List<Ingredient>): List<Ingredient> {
    val words = wordsOf(text)
    fun Ingredient.likeness(): Int = foldedNames().maxOf { name ->
        val named = wordsOf(name)
        words.foldIndexed(0) { place, sum, word ->
            val shared = named.any { word in it || (it.length >= MIN_PART && it in word) }
            if (shared) sum + (1 shl minOf(place, MAX_PLACE)) else sum
        }
    }
    return foods.map { it to it.likeness() }.filter { it.second > 0 }
        .sortedWith(compareByDescending<Pair<Ingredient, Int>> { it.second }.thenBy { it.first.name.length }.thenBy { it.first.name })
        .take(MAX_LIKELY).map { it.first }
}

/** The words of [text] that say something, without accents, capitals and a plural s. */
private fun wordsOf(text: String): List<String> =
    folded(text).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 2 }.map { if (it.length > 3) it.removeSuffix("s") else it }

/** A name's word counts as part of a longer one from this length: "ei" is in too many words. */
private const val MIN_PART = 4
private const val MAX_PLACE = 20
private const val MAX_LIKELY = 5
