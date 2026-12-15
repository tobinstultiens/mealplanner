package dev.tobins.mealplanner.recipes.pasted

/**
 * The fixed form of a pasted recipe (`docs/design/recipes-ux/README.md`, "The form of a pasted recipe"): the line
 * `MEAL PLANNER RECIPE`, then `Name:`, `Serves:`, `Time:`, `Ingredients:` with a line each, and `Steps:`. It is what a
 * chat assistant is asked to answer in (issue 539), so it is read as written, with no guessing. The text may have other
 * text before it, and after it where a code fence closes it; bold marks around the labels are ignored.
 */
internal object FixedForm {
    private const val MARKER = "MEAL PLANNER RECIPE"
    private val label = Regex("^(name|serves|servings|time|ingredients|steps)\\s*:\\s*(.*)$", RegexOption.IGNORE_CASE)
    private val bullet = Regex("^[-*•–]\\s+")

    /** The recipe in [text]'s form, or null when the text has no line `MEAL PLANNER RECIPE`. */
    fun read(text: String): PastedRecipe? {
        val lines = text.lines().map { it.replace("**", "").replace("__", "").trim() }
        val start = lines.indexOfFirst { it.trim('#', '>', '`', ' ').equals(MARKER, ignoreCase = true) }
        if (start < 0) return null

        var name = ""
        var servings: Int? = null
        var minutes: Int? = null
        val ingredients = mutableListOf<String>()
        val steps = mutableListOf<String>()
        var section: String? = null
        for (line in lines.drop(start + 1)) {
            if (line.startsWith("```")) break
            val labelled = label.find(line)
            val value = labelled?.groupValues?.get(2)?.trim().orEmpty()
            when (labelled?.groupValues?.get(1)?.lowercase()) {
                "name" -> name = value
                "serves", "servings" -> servings = Regex("\\d+").find(value)?.value?.toIntOrNull()?.takeIf { it > 0 }
                "time" -> minutes = Facts.minutes(value)
                "ingredients" -> { section = "ingredients"; if (value.isNotEmpty()) ingredients += ingredientLine(value) }
                "steps" -> { section = "steps"; if (value.isNotEmpty()) steps += value }
                else -> if (line.isNotEmpty()) when (section) {
                    "ingredients" -> ingredients += ingredientLine(line)
                    "steps" -> steps += line
                }
            }
        }
        return PastedRecipe(name, servings, minutes, ingredients, steps.joinToString("\n"), fixedForm = true)
    }

    /** A line of the list, as a group's heading (`For the sauce:`) when it ends in a colon. */
    private fun ingredientLine(line: String): String {
        val plain = line.replace(bullet, "")
        return if (plain.endsWith(":")) "# " + plain.dropLast(1).trim() else plain
    }
}
