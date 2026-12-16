package dev.tobins.mealplanner.server.recipes.links

import dev.tobins.mealplanner.api.LinkedRecipe
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Reads the recipe a web page publishes as data (issue 537): schema.org's `Recipe` in a JSON-LD script, as most recipe
 * sites have it for search engines. Only that data is read, by its fields, never the page's visible text, and no
 * language model guesses at anything.
 *
 * The recipe may be the script's object, one of a list, one of an `@graph`, or inside another object (a `WebPage`'s
 * `mainEntity`); its `@type` may be `Recipe` or a list holding it. Read are `name`; `recipeIngredient` (or the older
 * `ingredients`), a list or one text; `recipeInstructions` as a text, a list of texts, or of `HowToStep`s and
 * `HowToSection`s (a section's name on a line of its own before its steps); `recipeYield` as a number, a text such as
 * "4 servings", or a list of those; `totalTime`, else `prepTime` and `cookTime` added up, as ISO 8601 durations
 * (`PT1H30M`). Kcal (`nutrition`) and every other number are not read: the app counts them from its foods.
 *
 * The page's content is data: HTML tags in a value are taken out and its entities decoded, so what comes back is plain
 * text; a Markdown link (`[text](address)`) is broken up, as the recipe's steps are shown as Markdown, which would make
 * it an address to follow. What comes back is cut to sizes a recipe has, whatever the page holds.
 */
object RecipeData {
    private const val MAX_NAME = 200
    private const val MAX_LINES = 200
    private const val MAX_LINE = 300
    private const val MAX_STEPS = 20_000

    /** How deep the data is searched for the recipe: far enough for a graph in a page in a list. */
    private const val MAX_DEPTH = 8

    private val json = Json { isLenient = true }
    private val script = Regex(
        "<script\\b[^>]*\\btype\\s*=\\s*[\"']?application/ld\\+json[\"']?[^>]*>(.*?)</script\\s*>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )

    /** The recipe [html] publishes; null when it has none, or one with neither ingredients nor steps. */
    fun read(html: String): LinkedRecipe? {
        val recipe = script.findAll(html).firstNotNullOfOrNull { block -> parse(block.groupValues[1])?.let { find(it, 0) } } ?: return null
        val ingredients = textsOf(recipe["recipeIngredient"] ?: recipe["ingredients"])
            .flatMap(PlainText::lines).map(::ingredientLine).filter { it.isNotEmpty() }.take(MAX_LINES)
        val steps = PlainText.cut(stepsOf(recipe["recipeInstructions"], 0).joinToString("\n"), MAX_STEPS)
        if (ingredients.isEmpty() && steps.isEmpty()) return null
        return LinkedRecipe(
            name = textsOf(recipe["name"]).firstOrNull()?.let(PlainText::line)?.take(MAX_NAME).orEmpty(),
            servings = servingsOf(recipe["recipeYield"]),
            minutes = Durations.minutes(recipe["totalTime"]) ?: Durations.sum(recipe["prepTime"], recipe["cookTime"]),
            ingredientLines = ingredients,
            steps = steps,
        )
    }

    /** A script's JSON, without the comment or CDATA marks some pages wrap it in; null when it is no JSON. */
    private fun parse(text: String): JsonElement? {
        val bare = text.trim().removePrefix("<!--").removeSuffix("-->").trim().removePrefix("//<![CDATA[").removeSuffix("//]]>").trim()
        return runCatching { json.parseToJsonElement(bare) }.getOrNull()
    }

    /** The first object of type `Recipe` in [element], searched depth first. */
    private fun find(element: JsonElement, depth: Int): JsonObject? {
        if (depth > MAX_DEPTH) return null
        return when (element) {
            is JsonObject -> element.takeIf(::isRecipe) ?: element.values.firstNotNullOfOrNull { find(it, depth + 1) }
            is JsonArray -> element.firstNotNullOfOrNull { find(it, depth + 1) }
            else -> null
        }
    }

    /** `Recipe`, also as `schema:Recipe` or `https://schema.org/Recipe`, alone or in a list of types. */
    private fun isRecipe(item: JsonObject): Boolean =
        textsOf(item["@type"]).any { it == "Recipe" || it.endsWith(":Recipe") || it.endsWith("/Recipe") }

    /** The texts of a value that is one text or a list of them; numbers count as their text. */
    private fun textsOf(element: JsonElement?): List<String> = when (element) {
        is JsonPrimitive -> listOfNotNull(element.contentOrNull)
        is JsonArray -> element.flatMap { (it as? JsonPrimitive)?.contentOrNull?.let(::listOf).orEmpty() }
        else -> emptyList()
    }

    /** An ingredient as one line; a `#` it starts with is dropped, as the editor would take that line for a group's heading. */
    private fun ingredientLine(text: String): String = PlainText.line(text).trimStart('#', ' ').take(MAX_LINE)

    /** The steps of `recipeInstructions`, a line each, a section's name before its own. */
    private fun stepsOf(element: JsonElement?, depth: Int): List<String> {
        if (element == null || depth > MAX_DEPTH) return emptyList()
        return when (element) {
            is JsonPrimitive -> element.contentOrNull?.let(PlainText::lines).orEmpty()
            is JsonArray -> element.flatMap { stepsOf(it, depth + 1) }
            is JsonObject -> {
                val parts = element["itemListElement"]
                val name = textsOf(element["name"]).firstOrNull()?.let(PlainText::line).orEmpty()
                val text = textsOf(element["text"]).flatMap(PlainText::lines)
                when {
                    parts != null -> listOfNotNull(name.takeIf { it.isNotEmpty() }?.let(::heading)) + stepsOf(parts, depth + 1)
                    text.isNotEmpty() -> text
                    else -> listOfNotNull(name.takeIf { it.isNotEmpty() })
                }
            }
        }
    }

    /** A section's name as the line before its steps, ending in a colon so the recipe's page shows it as a small heading. */
    private fun heading(name: String) = if (name.last() in ":.!?") name else "$name:"

    /** The first whole number above 0 in `recipeYield`: `4`, `"4"`, `"4 servings"`, `"Serves 4-6"`, `["4", "4 servings"]`. */
    private fun servingsOf(element: JsonElement?): Int? {
        val texts = when (element) {
            is JsonPrimitive -> listOfNotNull(element.intOrNull?.toString() ?: element.contentOrNull)
            else -> textsOf(element)
        }
        return texts.firstNotNullOfOrNull { text -> Regex("\\d+").find(text)?.value?.toIntOrNull()?.takeIf { it > 0 } }
    }
}

/** ISO 8601 durations as schema.org's times give them (`PT1H30M`, `P0DT45M`, `PT90M`), in whole minutes. */
internal object Durations {
    private val duration = Regex("^P(?:(\\d+)D)?(?:T(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+(?:\\.\\d+)?)S)?)?$", RegexOption.IGNORE_CASE)

    /** The minutes of [element]; null when it is no duration or comes to none. */
    fun minutes(element: JsonElement?): Int? {
        val text = (element as? JsonPrimitive)?.contentOrNull?.trim() ?: return null
        val match = duration.find(text) ?: return null
        val (days, hours, minutes, seconds) = match.destructured
        val total = (days.toLongOrNull() ?: 0) * 1440 + (hours.toLongOrNull() ?: 0) * 60 + (minutes.toLongOrNull() ?: 0) +
            ((seconds.toDoubleOrNull() ?: 0.0) / 60).toLong()
        return total.takeIf { it in 1..MAX_MINUTES }?.toInt()
    }

    /** The minutes of [first] and [second] added up; null when neither gives any. */
    fun sum(first: JsonElement?, second: JsonElement?): Int? {
        val parts = listOfNotNull(minutes(first), minutes(second))
        return parts.takeIf { it.isNotEmpty() }?.sum()
    }

    /** A week: longer is no recipe's time but a page's mistake. */
    private const val MAX_MINUTES = 7 * 24 * 60L
}
