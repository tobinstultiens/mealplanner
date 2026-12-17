package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.nutrition.NutritionCalculator
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Calories and the four macros, as the editor's numbers card shows them; a value a food does not have counts as none. */
internal data class Macros(val kcal: Double, val proteinG: Double, val carbsG: Double, val fatG: Double, val fibreG: Double) {
    operator fun times(factor: Int): Macros = Macros(kcal * factor, proteinG * factor, carbsG * factor, fatG * factor, fibreG * factor)

    companion object {
        val None = Macros(0.0, 0.0, 0.0, 0.0, 0.0)

        fun of(nutrition: Nutrition?): Macros = nutrition?.let {
            Macros(it.kcal ?: 0.0, it.proteinG ?: 0.0, it.carbsG ?: 0.0, it.fatG ?: 0.0, it.fibreG ?: 0.0)
        } ?: None
    }
}

/**
 * What the recipe editor shows of a [draft]'s numbers while it is built (issue 638, `docs/design/recipe-editor-ux/`): one
 * serving as the saved recipe will have it ([RecipeDraft.nutrition]), the whole recipe (a serving times the servings),
 * what each counted row adds and its share of the recipe's calories. Rows that do not count have no calories here and
 * are said as before ([rowNote]). Counted afresh from the draft at each change, so the screen follows every change at once.
 */
internal class RecipeNumbers(private val draft: RecipeDraft, private val catalogue: Map<Long, Ingredient>) {
    private val nutrition = draft.nutrition(catalogue)

    /** The servings the numbers divide by: the draft's, or 1 while it has none that can be read. */
    val servings: Int = draft.servingCount ?: 1

    /** Whether there is anything counted at all: false without rows, or with none that has an amount. */
    val counted: Boolean get() = nutrition != null

    /** True when a volume was counted with an assumed density, so the numbers are roughly known (shown with `~`). */
    val approximate: Boolean get() = nutrition?.approximate == true

    val perServing: Macros = Macros.of(nutrition?.perServing)

    val whole: Macros = perServing * servings

    /** One serving, or the whole recipe after "Whole recipe". */
    fun shown(wholeRecipe: Boolean): Macros = if (wholeRecipe) whole else perServing

    /** The calories each counted row adds to the whole recipe, by the row's key. */
    val rowKcal: Map<Long, Double> = draft.rows.mapNotNull { row ->
        val ingredient = row.ingredientId?.let(catalogue::get) ?: return@mapNotNull null
        if (!row.amountValid || row.count(ingredient) != RowCount.COUNTED) return@mapNotNull null
        row.key to (NutritionCalculator.ofLines(listOf(row.input() to ingredient), servings = 1)?.perServing?.kcal ?: 0.0)
    }.toMap()

    /** Row [key]'s part of the recipe's calories, from 0 to 1; null for a row that is not counted. */
    fun share(key: Long): Double? {
        val kcal = rowKcal[key] ?: return null
        return if (whole.kcal > 0) (kcal / whole.kcal).coerceIn(0.0, 1.0) else 0.0
    }

    /** One serving's part of a day of [targetKcal], from 0 to 1 for the bar; the words say the whole percentage. */
    fun dayShare(targetKcal: Int): Double = if (targetKcal > 0) perServing.kcal / targetKcal else 0.0

    /** The rows, and how many of them count as written ([countsAsWritten]). */
    val rows: Int get() = draft.rows.size
    val notCounted: Int get() = draft.notCounted(catalogue)
}

/** Whole calories as the card writes them, with `~` before them when they are only roughly known. */
internal fun RecipeNumbers.kcalText(kcal: Double): String = (if (approximate) "~" else "") + kcal.roundToLong()

/** A share as a whole percentage. */
internal fun percent(share: Double): Int = (share * 100).roundToInt()

/**
 * The ingredients' heading: how many foods and the recipe's calories (`4 foods · 1752 kcal`); while some rows do not count,
 * how many do instead of the foods (`3 of 5 counted · 1200 kcal`), as the editor said before; "None yet" without rows.
 */
internal fun headingText(numbers: RecipeNumbers, t: Strings): String {
    val rows = numbers.rows
    if (rows == 0) return t(RecipesMsg.EDITOR_NONE_YET)
    val open = numbers.notCounted
    val foods = if (open == 0) t.plural(RecipesPlural.EDITOR_FOODS, rows) else t(RecipesMsg.EDITOR_COUNTED_SOME, rows - open, rows)
    return t(RecipesMsg.EDITOR_HEADING, foods, numbers.kcalText(numbers.whole.kcal))
}

/**
 * The line of the day under the card: how much of the account's [targetKcal] one serving is; before anything counts, what
 * it will be shown against. Null without a target, and the card has no such line.
 */
internal fun dayText(numbers: RecipeNumbers, targetKcal: Int?, t: Strings): String? {
    val target = targetKcal?.takeIf { it > 0 } ?: return null
    return if (numbers.counted) t(RecipesMsg.EDITOR_DAY_SHARE, percent(numbers.dayShare(target)), target) else t(RecipesMsg.EDITOR_DAY_AGAINST, target)
}

/** The footer's line beside Save: one serving's calories (`584 kcal a serving`), or that there is nothing to count yet. */
internal fun footerText(numbers: RecipeNumbers, t: Strings): String = when {
    numbers.rows == 0 -> t(RecipesMsg.EDITOR_NO_INGREDIENTS)
    !numbers.counted -> t(RecipesMsg.EDITOR_NOTHING_COUNTED)
    else -> t(RecipesMsg.EDITOR_KCAL_A_SERVING, numbers.kcalText(numbers.perServing.kcal))
}

/** The slim bar's two lines: one serving's protein, carbs and fat, and which serving of how many and how many foods. */
internal fun slimTexts(numbers: RecipeNumbers, t: Strings): Pair<String, String> {
    val one = numbers.perServing
    return t(RecipesMsg.EDITOR_SLIM_MACROS, one.proteinG.roundToLong(), one.carbsG.roundToLong(), one.fatG.roundToLong()) to
        t(RecipesMsg.EDITOR_SLIM_SERVINGS, t.plural(RecipesPlural.EDITOR_ONE_OF_SERVINGS, numbers.servings), t.plural(RecipesPlural.EDITOR_FOODS, numbers.rows))
}
