package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.RecipeKind
import dev.tobins.mealplanner.api.RecipeSource
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.formatEuro
import kotlin.math.roundToInt

/*
 * What "My recipes" and the bank show of the recipes the server sent: which rows a filter, a
 * search and a section leave, what a row says, and what a bulk action does with a selection. Kept apart from the
 * screens so that it is tested without drawing them.
 */

/** Whether [this] matches what was typed in a search field: the title, a tag or an ingredient, without regard to case. */
internal fun RecipeSummary.matches(query: String): Boolean {
    val needle = query.trim()
    return needle.isEmpty() || title.contains(needle, ignoreCase = true) || (tags + ingredientNames).any { it.contains(needle, ignoreCase = true) }
}

/** The filters of "My recipes" (issue 533): every recipe, those with an offer this week, the meals, and those to check. */
enum class MineFilter { ALL, ON_OFFER, MEALS, TO_CHECK }

/** Whether [this] is among the recipes [filter] leaves. */
internal fun RecipeSummary.passes(filter: MineFilter): Boolean = when (filter) {
    MineFilter.ALL -> true
    MineFilter.ON_OFFER -> savingThisWeek() != null
    MineFilter.MEALS -> kind == RecipeKind.MEAL
    MineFilter.TO_CHECK -> check() != null
}

/** The recipes of [mine] that [filter] leaves and that match [query], in the order the server sent them. */
internal fun mineShown(mine: List<RecipeSummary>, filter: MineFilter, query: String): List<RecipeSummary> =
    mine.filter { it.passes(filter) && it.matches(query) }

/** What this week's offers take off a serving, as the ranking counts it (cost without offers less cost with them); null under a cent. */
internal fun RecipeSummary.savingThisWeek(): Double? = cost?.let { it.perServing - it.perServingWithOffers }?.takeIf { it >= 0.005 }

/**
 * Why a recipe is not ranked on "This week" and so is "To check": no number of servings (the ranking skips it), no amounts to
 * count, or ingredients that are not counted. Null for a recipe with none of these.
 */
internal sealed interface RecipeCheck {
    data object NoServings : RecipeCheck
    data object NoAmounts : RecipeCheck
    data class Uncounted(val count: Int) : RecipeCheck
}

internal fun RecipeSummary.check(): RecipeCheck? {
    val nutrition = nutrition
    return when {
        servings == null -> RecipeCheck.NoServings
        !plannable || nutrition == null -> RecipeCheck.NoAmounts
        !nutrition.complete -> RecipeCheck.Uncounted(nutrition.uncounted.size.coerceAtLeast(1))
        else -> null
    }
}

/** The sentence of [this] check, as the row says it in place of the recipe's numbers. */
internal fun RecipeCheck.text(t: Strings): String = when (this) {
    RecipeCheck.NoServings -> t(RecipesMsg.NO_SERVINGS)
    RecipeCheck.NoAmounts -> t(CommonMsg.NO_AMOUNTS_YET)
    is RecipeCheck.Uncounted -> t.plural(RecipesPlural.NOT_COUNTED_INGREDIENTS, count)
}

/**
 * The line under a recipe's name in "My recipes": kcal, protein and cost of a serving, the time it takes after the cost, and
 * "not a meal" for a recipe that is not; for a recipe to check its reason instead.
 */
internal fun RecipeSummary.mineFacts(t: Strings): String {
    check()?.let { return it.text(t) }
    val perServing = nutrition?.perServing
    return listOfNotNull(
        perServing?.let { t(RecipesMsg.ROW_FACTS, it.kcal.whole(), it.proteinG.whole()) },
        cost?.let { formatEuro(it.perServingWithOffers, t.locale) },
        minutes?.let { timeText(t, it) },
        t(RecipesMsg.ROW_NOT_A_MEAL).takeIf { kind != RecipeKind.MEAL },
    ).joinToString(" · ")
}

/** How long a recipe takes ([minutes]), as "45 min", "1 h 30 min" or "2 h" ("u" in Dutch): an hour or more reads easier in hours. */
internal fun timeText(t: Strings, minutes: Int): String {
    val hours = minutes / 60
    val rest = minutes % 60
    return when {
        hours == 0 -> t(RecipesMsg.TIME_MINUTES, minutes)
        rest == 0 -> t(RecipesMsg.TIME_HOURS, hours)
        else -> t(RecipesMsg.TIME_HOURS_MINUTES, hours, rest)
    }
}

/** A number of a serving rounded to a whole one, or a dash where it is not known. */
private fun Double?.whole(): String = this?.roundToInt()?.toString() ?: "–"

/** The line under a recipe's name in the bank: its numbers and cost, or how many of its ingredients are to link once it is added. */
internal fun RecipeSummary.bankFacts(t: Strings): String {
    val nutrition = nutrition
    if (nutrition != null && !nutrition.complete) return t.plural(RecipesPlural.TO_LINK_AFTER_ADDING, nutrition.uncounted.size.coerceAtLeast(1))
    if (!plannable || nutrition == null) return t(CommonMsg.NO_AMOUNTS_YET)
    return listOfNotNull(
        t(RecipesMsg.ROW_FACTS, nutrition.perServing.kcal.whole(), nutrition.perServing.proteinG.whole()),
        cost?.let { formatEuro(it.perServingWithOffers, t.locale) },
    ).joinToString(" · ")
}

/** The sections of the cooking site that the bank's recipes are in, for its filter. */
internal fun bankSections(bank: List<RecipeSummary>): List<String> =
    bank.map { it.section }.filter { it.isNotBlank() }.distinct().sortedBy { it.lowercase() }

/**
 * The bank's recipes in [section] (all when null) that match [query]: by the name, a tag or an ingredient, as "My recipes" is
 * searched, since the bank's list carries the same names of ingredients (issue 581).
 */
internal fun bankShown(bank: List<RecipeSummary>, section: String?, query: String = ""): List<RecipeSummary> =
    bank.filter { (section == null || it.section == section) && it.matches(query) }

/**
 * What "Remove from my recipes" does with a selection: only recipes that have a bank to go back to ([hasBank]) are
 * put back, so [ids] leaves out those made or changed in the app, and [kept] counts them for the message. The server
 * refuses to put such a recipe back, and with it the whole selection (it is deleted instead, on its page).
 */
internal data class Removal(val ids: List<Long>, val kept: Int)

internal fun removalOf(selected: List<RecipeSummary>): Removal {
    val (toBank, kept) = selected.partition { it.hasBank() }
    return Removal(toBank.map { it.id }, kept.size)
}

/**
 * Whether the recipe can be put back in the bank: one taken from the cooking site and not changed in the app since
 * (issue 342; changed, the next sync would undo the change). Any other is deleted instead.
 */
internal fun RecipeSummary.hasBank(): Boolean = source == RecipeSource.COOKING_SITE && !edited

/** How many ingredients of [recipes] are not linked to a food yet: what the user is told to link after adding. */
internal fun unlinkedIngredients(recipes: List<RecipeSummary>): Int =
    recipes.sumOf { recipe -> recipe.nutrition?.takeIf { !it.complete }?.uncounted?.size ?: 0 }

/** [recipes] with the recipe that [updated] names replaced by it, in place. */
internal fun List<RecipeSummary>.replacing(updated: RecipeSummary): List<RecipeSummary> =
    map { if (it.id == updated.id) updated else it }
