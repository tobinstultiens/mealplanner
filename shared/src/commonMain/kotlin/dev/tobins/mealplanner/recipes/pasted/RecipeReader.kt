package dev.tobins.mealplanner.recipes.pasted

/**
 * A recipe as a pasted text gives it (issue 536), before the editor and the server look anything up.
 *
 * [ingredientLines] are plain lines in the order of the text, in a shape [dev.tobins.mealplanner.recipes.PlainLines]
 * reads (the same reader as the editor's "Paste lines"); a group's heading is a line `# Heading` before its lines, as
 * that reader takes it. [steps] is one text, a step to a line, as written. [servings] and [minutes] are null where the
 * text does not give them; [name] is empty where it has no first line to take it from.
 */
data class PastedRecipe(
    val name: String,
    val servings: Int?,
    val minutes: Int?,
    val ingredientLines: List<String>,
    val steps: String,
    /** True when the text held the fixed form (`MEAL PLANNER RECIPE`), so nothing in it was guessed. */
    val fixedForm: Boolean,
)

/**
 * Turns a pasted text into the parts of a recipe with fixed rules, in English and Dutch: no language model, no server.
 *
 * A text holding the line `MEAL PLANNER RECIPE` is read by the form of `docs/design/recipes-ux/README.md` and by nothing
 * else; the sentences, code fence and bold marks of a chat assistant around it are ignored ([FixedForm]). Any other
 * text is read by [LooseText]. Numbers of kcal or macros in a text are never read: the app counts them from its foods.
 */
object RecipeReader {
    fun read(text: String): PastedRecipe = FixedForm.read(text) ?: LooseText.read(text)
}
