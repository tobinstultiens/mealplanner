package dev.tobins.mealplanner.recipes.pasted

/**
 * Any text that is not in the fixed form, read by rules:
 *
 * - The name is the first line with words, unless that line starts with an amount or a heading comes before it (then
 *   the text has no name line).
 * - A line of only facts gives the servings (`Serves 2`, `4 porties`, `Voor 4 personen`) and the time (`50 min`,
 *   `1 hour 10`, `Bereidingstijd: 30 minuten`); the line is not part of the recipe. Kcal and macros are dropped the same way.
 * - The headings `Ingredients`/`Ingrediënten` and `Method`/`Steps`/`Instructions`/`Bereiding`/`Bereidingswijze` divide the
 *   text where they are present. Under the first, every line is an ingredient and a line ending in a colon (or a `###`
 *   heading) is a group's heading; under the second, every line is a step.
 * - Where there is no heading, a line that starts with an amount (`200 g`, `1/2`, `½`, `2-3`, `2 to 3`), with or without a
 *   list mark, is an ingredient and any other line a step. A number followed by a dot and a word (`1. Heat the oven`)
 *   is a numbered step, not an amount.
 * - A text with no ingredient gives none, no name (nothing tells a title from a first step) and the whole text as the steps.
 */
internal object LooseText {
    private val ingredientHeadings = setOf("ingredients", "ingredient", "ingrediënten", "ingredienten")
    private val stepHeadings = setOf("method", "steps", "instructions", "directions", "preparation", "bereiding", "bereidingswijze", "werkwijze")
    private val bullet = Regex("^[-*•–]\\s+")
    private val amount = Regex("^(?:\\d|[½¼¾⅓⅔⅛])")
    private val numberedStep = Regex("^\\d+[.)]\\s+\\p{L}")

    private enum class Section { None, Ingredients, Steps }

    fun read(text: String): PastedRecipe {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("```") }
        var name = ""
        var servings: Int? = null
        var minutes: Int? = null
        val ingredients = mutableListOf<String>()
        val steps = mutableListOf<String>()
        var section = Section.None
        var named = false

        for (line in lines) {
            val heading = heading(line)
            val facts = if (section == Section.Steps) null else Facts.of(line)
            when {
                heading != null -> { section = heading; named = true }
                facts != null -> { servings = servings ?: facts.servings; minutes = minutes ?: facts.minutes }
                !named && hasWords(line) -> {
                    named = true
                    if (startsWithAmount(line)) ingredients += plain(line) else name = line.trimStart('#').replace("**", "").trim()
                }
                section == Section.Ingredients -> ingredients += ingredientOrGroup(line)
                section == Section.Steps -> steps += line
                startsWithAmount(line) -> ingredients += plain(line)
                else -> steps += line
            }
        }
        if (ingredients.none { !it.startsWith("#") }) return PastedRecipe("", servings, minutes, emptyList(), lines.joinToString("\n"), fixedForm = false)
        return PastedRecipe(name, servings, minutes, ingredients, steps.joinToString("\n"), fixedForm = false)
    }

    private fun hasWords(line: String) = line.any { it.isLetter() }

    private fun plain(line: String) = line.replace(bullet, "")

    private fun startsWithAmount(line: String): Boolean {
        val plain = plain(line)
        return amount.containsMatchIn(plain) && !numberedStep.containsMatchIn(plain)
    }

    private fun heading(line: String): Section? {
        val word = line.trim('#', '*', '_', ':', ' ').lowercase()
        return when (word) {
            in ingredientHeadings -> Section.Ingredients
            in stepHeadings -> Section.Steps
            else -> null
        }
    }

    private fun ingredientOrGroup(line: String): String {
        val plain = plain(line)
        return when {
            line.startsWith("#") -> "# " + line.trimStart('#').trim(' ', ':', '*')
            plain.endsWith(":") && !startsWithAmount(plain) -> "# " + plain.dropLast(1).trim()
            else -> plain
        }
    }
}
