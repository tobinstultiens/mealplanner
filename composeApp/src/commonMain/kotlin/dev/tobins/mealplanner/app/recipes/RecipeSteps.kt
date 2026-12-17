package dev.tobins.mealplanner.app.recipes

import kotlinx.serialization.Serializable

/**
 * One step of a recipe as the editor shows it in a row (issue 641): its [text] without a number in front, whether the text
 * writes it as a numbered line ([numbered], `2. Stir in the spinach.`) or as a plain line or paragraph, and whether an empty
 * line comes before it ([apart]: a paragraph of its own). [apart] belongs to the place in the list, not to the words: moving
 * a step swaps the words and keeps the empty lines where they were (see [RecipeSteps]).
 */
@Serializable
data class RecipeStep(val text: String, val numbered: Boolean = true, val apart: Boolean = false)

/**
 * A recipe's instructions, one Markdown text (`RecipeInput.instructions`, stored in one column, read by the recipe's page and
 * cook mode), as steps and back (issue 641).
 *
 * What one step is, line by line through the text:
 * - a numbered line (`1. …` or `1) …`, as [dev.tobins.mealplanner.app.ui.parseMarkdown] reads one) starts a step, and the
 *   lines right under it without an empty line between belong to it, as cook mode joins them ([cookSteps]);
 * - every other line that is not empty is a step of its own: a plain line, or a paragraph when an empty line stands before
 *   it ([RecipeStep.apart]). A paragraph wrapped over lines is a step per line, as cook mode shows a text without numbers;
 * - empty lines only part the steps.
 *
 * Written back ([write]), every numbered step gets its place among the numbered ones (`1.`, `2.`, …, counted through the
 * whole text), a plain step its own line, and an empty line comes before a step that is [RecipeStep.apart] and before a
 * plain step under a numbered one, which would otherwise be read as part of it. So the forms the app meets are written back
 * as they were read: numbered lines, plain lines, paragraphs, and a text that mixes them (a paragraph, numbered lines, a
 * paragraph). The editor writes only once a step is changed, moved, added or removed ([RecipeDraft.instructionsText]);
 * until then a recipe keeps its text to the letter, whatever else it holds (indents, `1)`, numbers that do not start at 1).
 */
object RecipeSteps {
    private val numberedLine = Regex("^\\s*\\d+[.)]\\s+(.*)")

    /** The steps of [instructions], in their order. */
    fun read(instructions: String): List<RecipeStep> {
        val steps = mutableListOf<RecipeStep>()
        var afterEmpty = false
        for (raw in instructions.lines()) {
            val line = raw.trim()
            if (line.isEmpty()) {
                afterEmpty = true
                continue
            }
            val apart = afterEmpty && steps.isNotEmpty()
            val number = numberedLine.find(raw.trimEnd())
            val last = steps.lastOrNull()
            when {
                number != null -> steps += RecipeStep(number.groupValues[1].trim(), numbered = true, apart = apart)
                last != null && last.numbered && !afterEmpty -> steps[steps.lastIndex] = last.copy(text = last.text + "\n" + line)
                else -> steps += RecipeStep(line, numbered = false, apart = apart)
            }
            afterEmpty = false
        }
        return steps
    }

    /** [steps] as one text, as [read] reads it back; a step without words is left out. */
    fun write(steps: List<RecipeStep>): String {
        val out = StringBuilder()
        var number = 0
        var previous: RecipeStep? = null
        for (step in steps) {
            val text = step.text.trim()
            if (text.isEmpty()) continue
            previous?.let { out.append(if (step.apart || (!step.numbered && it.numbered)) "\n\n" else "\n") }
            if (step.numbered) out.append(++number).append(". ")
            out.append(text)
            previous = step
        }
        return out.toString()
    }

    /**
     * A step written in the field "Write the next step", after [steps]: a numbered line in a text that has one (and in an
     * empty one, so a recipe written in the app is a numbered list), else in the form of the last step, a line or a paragraph.
     * Line breaks typed become spaces: a step is one line.
     */
    fun next(steps: List<RecipeStep>, typed: String): RecipeStep {
        val text = typed.replace(lineBreak, " ").trim()
        val last = steps.lastOrNull() ?: return RecipeStep(text)
        return if (steps.any { it.numbered }) RecipeStep(text, numbered = true, apart = !last.numbered)
        else RecipeStep(text, numbered = false, apart = last.apart)
    }

    /** [typed] as a step's words: line breaks become spaces, so the step stays one. */
    fun typed(typed: String): String = typed.replace(lineBreak, " ")

    private val lineBreak = Regex("\\r\\n|\\r|\\n")
}
