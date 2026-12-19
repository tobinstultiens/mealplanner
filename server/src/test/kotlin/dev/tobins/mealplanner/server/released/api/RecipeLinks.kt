// Frozen from v0.1.23 (70c4086077d1b6e2299a6c18030971e0ec4d7052) by scripts/freeze-api.sh. Do not edit: freeze again after a release.
package dev.tobins.mealplanner.released.api

import kotlinx.serialization.Serializable

/*
 * A link pasted in "Paste a recipe" (issue 537): the server fetches the page and reads the recipe from the data it
 * publishes (schema.org `Recipe`). The answer fills the editor as a pasted text does; nothing is saved by it.
 */

/** `POST /api/recipes/link`: the address to read. */
@Serializable
data class RecipeLinkInput(val url: String)

/**
 * The recipe a page publishes, in the parts the editor is filled with: [ingredientLines] are plain lines as written on
 * the page, [steps] one text with a step to a line. [servings] and [minutes] are null where the page does not give them.
 * Kcal and the other numbers a page may give are not read: the app counts them from its foods.
 */
@Serializable
data class LinkedRecipe(
    val name: String = "",
    val servings: Int? = null,
    val minutes: Int? = null,
    val ingredientLines: List<String> = emptyList(),
    val steps: String = "",
)

/**
 * The `reason` next to the `error` sentence of a link that was not read, so that the app says it in its own words and
 * language. Strings, not an enum: a reason added later must not break an installed app, which then says its general
 * sentence.
 */
object RecipeLinkReason {
    /** 422: the page was fetched, and publishes no recipe as data. */
    const val NO_RECIPE = "no_recipe"

    /**
     * 422: the page was not fetched or not read: an address that is not public, no answer, too slow or too large, not a
     * web page. One reason for all of them, so that the answer tells nothing of the server's network.
     */
    const val NOT_READ = "not_read"

    /** 503: this server does not read links (`MEALPLANNER_READ_LINKS=off`). */
    const val OFF = "links_off"

    /** 429: the account asked for too many links in a short time; `Retry-After` says when it may again. */
    const val BUSY = "busy"
}
