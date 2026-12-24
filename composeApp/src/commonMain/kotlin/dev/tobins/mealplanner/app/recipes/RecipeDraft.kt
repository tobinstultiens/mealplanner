package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.app.Language
import dev.tobins.mealplanner.app.ingredients.freeName
import dev.tobins.mealplanner.api.Food
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.api.RecipeKind
import dev.tobins.mealplanner.api.RecipeLineInput
import dev.tobins.mealplanner.api.RecipeNutrition
import dev.tobins.mealplanner.app.ingredients.formatLabelValue
import dev.tobins.mealplanner.app.ui.FormatLocale
import dev.tobins.mealplanner.app.ui.formatAmount
import dev.tobins.mealplanner.nutrition.NutritionCalculator
import dev.tobins.mealplanner.nutrition.hadPortion
import dev.tobins.mealplanner.nutrition.inPortionOf
import dev.tobins.mealplanner.nutrition.measured
import dev.tobins.mealplanner.nutrition.PIECE_UNIT
import dev.tobins.mealplanner.nutrition.portionNamed
import dev.tobins.mealplanner.nutrition.units
import dev.tobins.mealplanner.nutrition.values
import dev.tobins.mealplanner.recipes.HugoRecipeParser
import dev.tobins.mealplanner.recipes.IngredientLine
import dev.tobins.mealplanner.recipes.parseAmount
import dev.tobins.mealplanner.recipes.toIngredientLine
import dev.tobins.mealplanner.search.folded
import dev.tobins.mealplanner.units.Dimension
import kotlinx.serialization.Serializable
import kotlin.math.roundToLong

/*
 * The recipe editor's model (issue 342): a recipe as rows of picked ingredients, what it saves and what it counts.
 * Kept apart from the screen so that it is tested without drawing it.
 */

/**
 * One ingredient line being written: the [amount] as typed, a [unit] (a key of the unit table, such as `g`, or the
 * word a recipe of the cooking site has), the [text] the recipe shows, the [group] heading it sits under, and the
 * catalogue ingredient it means ([ingredientId]): picked, found for a pasted line, or for a line as it was loaded the one
 * the server says it means. [key] tells rows apart while they move and change.
 *
 * A loaded line keeps what it was ([original], with its own ingredient, and [originalMeaning], the one it meant): while
 * the row shows it as it was, it is saved exactly so ([input]), so a recipe opened and saved without a change is the
 * same recipe, and a line that was looked up by its text stays so. A row that was changed is saved with the ingredient
 * the editor shows for it, which is then its own.
 */
@Serializable
data class DraftRow(
    val key: Long,
    val amount: String,
    val unit: String?,
    val text: String,
    val ingredientId: Long?,
    val group: String?,
    val original: RecipeLineInput? = null,
    val originalMeaning: Long? = null,
    val converted: Converted? = null,
) {
    /**
     * The amount: the one loaded, or the one a change of unit gave ([converted]), while its text is as it was shown (so a
     * rounded number changes nothing); else as typed.
     */
    val amountValue: Double?
        get() = original?.takeIf { amount == amountText(it.amount) }?.amount
            ?: converted?.takeIf { it.text == amount }?.amount
            ?: readAmount(amount)

    /** False while the amount field holds something that is no amount above 0; empty is none. */
    val amountValid: Boolean get() = amount.isBlank() || amountValue != null

    /** What the row saves: as loaded when unchanged ([original]), else as it reads now with the ingredient shown. */
    fun input(): RecipeLineInput {
        val now = RecipeLineInput(amountValue, unit, text.trim(), ingredientId, group?.trim()?.ifEmpty { null })
        return original?.takeIf { it.copy(ingredientId = originalMeaning) == now } ?: now
    }

    /** The row as the line it saves ([toIngredientLine]); null when it has no amount, unit or text. */
    fun line(): IngredientLine? = input().toIngredientLine()

    /**
     * What the row is called: the text the recipe shows, with a unit that names the ingredient (`lemon, juiced`); not one
     * of [ingredient]'s portions, which names a size ("1 pack" of the drink is not "pack, drink").
     */
    fun label(ingredient: Ingredient? = null): String {
        val line = line() ?: return text
        return if (ingredient != null && line.inPortionOf(ingredient)) text else line.ingredientText
    }
}

/** Typed [text] as an amount, as the server reads one ([parseAmount]: `1.5`, `1,5`, `1/2`); null for none or 0. */
fun readAmount(text: String): Double? = parseAmount(text)?.takeIf { it > 0 && it.isFinite() }

/** [amount] as the amount field shows it, read back by [readAmount] in every language; empty for none. */
fun amountText(amount: Double?): String = amount?.let { formatAmount(it, FormatLocale.English) }.orEmpty()

/**
 * The recipe editor's fields. The defaults are the empty form of a new recipe: one breakfast, as "200 g low-fat quark"
 * is a complete one. [addingTo] is the heading new rows go under: that of the last row, unless "New group" chose another.
 * [groups] are the headings "New group" made, in the order they were made, and those whose rows were all removed: they
 * stay in the editor, with or without a row, until they are removed ([ungrouping]) or a save drops the empty ones (issue 596).
 * [unread] are the lines of a recipe of the cooking site that its file had but the site could not read, offered as rows.
 * [time] is how long it takes in minutes, as typed (issue 538): digits only, empty for no time; a pasted text or a link
 * fills it with what it says (issue 536). [instructions] is the recipe's text as it came (loaded, pasted, copied) and [steps]
 * the rows the editor shows of it (issue 641, [RecipeSteps]); what is saved is [instructionsText].
 */
@Serializable
data class RecipeDraft(
    val title: String = "",
    val servings: String = "1",
    val rows: List<DraftRow> = emptyList(),
    val instructions: String = "",
    val tags: List<String> = emptyList(),
    val slots: Set<MealSlot> = setOf(MealSlot.BREAKFAST),
    val meal: Boolean = true,
    val addingTo: String? = null,
    val groups: List<String> = emptyList(),
    val unread: List<String> = emptyList(),
    val nextKey: Long = 0,
    val time: String = "",
    val steps: List<RecipeStep> = RecipeSteps.read(instructions),
) {
    /**
     * The steps as one text, as they are saved: [instructions] to the letter while the steps are what it reads as, so a
     * recipe opened and saved without a change to a step keeps its text; else the steps written in their forms ([RecipeSteps.write]).
     */
    val instructionsText: String get() = if (steps == RecipeSteps.read(instructions)) instructions else RecipeSteps.write(steps)

    /** With [typed] as the next step, after the others ("Write the next step" and "Add"); unchanged when it has no words. */
    fun addingStep(typed: String): RecipeDraft {
        val step = RecipeSteps.next(steps, typed)
        return if (step.text.isEmpty()) this else copy(steps = steps + step)
    }

    /** With [typed] as the words of step [index], as they are typed in the opened step. */
    fun changingStep(index: Int, typed: String): RecipeDraft =
        if (index !in steps.indices) this else copy(steps = steps.mapIndexed { i, step -> if (i == index) step.copy(text = RecipeSteps.typed(typed)) else step })

    /**
     * With step [index] moved [by] places (-1 "Move up", 1 "Move down"): its words and form swap with the step it passes,
     * the empty lines between steps stay where they were. Unchanged at either end.
     */
    fun movingStep(index: Int, by: Int): RecipeDraft {
        val other = index + by
        if (index !in steps.indices || other !in steps.indices) return this
        val moved = steps.toMutableList()
        moved[index] = steps[index].copy(text = steps[other].text, numbered = steps[other].numbered)
        moved[other] = steps[other].copy(text = steps[index].text, numbered = steps[index].numbered)
        return copy(steps = moved)
    }

    /** Without step [index]; the step after it is apart from the one before when either was. */
    fun removingStep(index: Int): RecipeDraft {
        if (index !in steps.indices) return this
        val left = steps.toMutableList()
        val gone = left.removeAt(index)
        if (index < left.size && gone.apart) left[index] = left[index].copy(apart = true)
        return copy(steps = left)
    }

    val servingCount: Int? get() = servings.trim().toIntOrNull()?.takeIf { it in 1..MAX_SERVINGS }

    /** The time in minutes; null for none (an empty field, or 0). */
    val minutes: Int? get() = time.toIntOrNull()?.takeIf { it in 1..RecipeInput.MAX_MINUTES }

    /** With [typed] as the time: its digits only, at most as many as [RecipeInput.MAX_MINUTES] has, so that it is always one to save. */
    fun timing(typed: String): RecipeDraft = copy(time = typed.filter { it in '0'..'9' }.take(RecipeInput.MAX_MINUTES.toString().length))

    /** Whether the server would take it: a name, 1 to 100 servings, and rows that each read as a line. */
    val canSave: Boolean
        get() = title.isNotBlank() && servingCount != null && rows.isNotEmpty() && rows.all { it.amountValid && it.line() != null }

    /**
     * The headings of [groups] that no row sits under: "New group" made them and nothing was added, or their rows were
     * removed. The server keeps a group only through its lines, so a save drops them.
     */
    val emptyGroups: List<String> get() = groups.filter { name -> rows.none { it.group == name } }

    /** With a new heading [name] that new rows go under ("New group"), kept after the ones made before; null for none. */
    fun startingGroup(name: String?): RecipeDraft = copy(addingTo = name, groups = if (name == null) groups else (groups + name).distinct())

    /** Without the empty groups, as the server would have it: the headings that rows sit under stay, and [addingTo] is not one that went. */
    fun withoutEmptyGroups(): RecipeDraft = copy(groups = groups - emptyGroups.toSet(), addingTo = addingTo.takeUnless { it in emptyGroups })

    /**
     * The body that saves it; only when [canSave]. Instructions and title are trimmed, as the server stores them. The time is
     * always sent, 0 for none, as the server keeps a recipe's time when a save says nothing of it (a released app's).
     */
    fun input(): RecipeInput = RecipeInput(
        title = title.trim(),
        servings = servingCount!!,
        instructions = instructionsText.trim(),
        tags = tags,
        mealSlots = slots.sortedBy { it.ordinal },
        lines = rows.map { it.input() },
        minutes = minutes ?: 0,
    )

    /**
     * Per serving, what the saved recipe will have ([NutritionCalculator.ofLines]), each row with the ingredient it means
     * in [catalogue]; null without a valid number of servings or an amount. Rows whose amount cannot be read are left out.
     */
    fun nutrition(catalogue: Map<Long, Ingredient>): RecipeNutrition? {
        val servings = servingCount ?: return null
        return NutritionCalculator.ofLines(rows.filter { it.amountValid }.map { it.input() to it.ingredientId?.let(catalogue::get) }, servings)
    }

    /**
     * With a row for each of [lines] (pasted, [dev.tobins.mealplanner.recipes.PlainLines]), meaning the ingredient of
     * [meanings] at its place (null for none). A line without a heading of its own goes under [addingTo].
     */
    fun pasting(lines: List<RecipeLineInput>, meanings: List<Long?>): RecipeDraft {
        val added = lines.mapIndexed { i, line ->
            DraftRow(nextKey + i, amountText(line.amount), line.unit, line.text, meanings.getOrNull(i), line.group ?: addingTo)
        }
        return copy(rows = rows + added, nextKey = nextKey + added.size, addingTo = added.lastOrNull()?.group ?: addingTo)
    }

    /** With [row] added after the others under [addingTo] (issue 639: a food found and given an amount), with a key of its own. */
    fun adding(row: DraftRow): RecipeDraft = copy(rows = rows + row.copy(key = nextKey, group = addingTo), nextKey = nextKey + 1)

    /**
     * With row [key] as [change] makes it. A row given another group moves to it (issue 649): as the last row of that group,
     * or, with none, among the rows without a group above the first heading, as [ungrouping] puts them. A heading is drawn
     * where the group changes, so a row left in its place would show under its old heading or give the new one twice.
     */
    fun changing(key: Long, change: (DraftRow) -> DraftRow): RecipeDraft {
        val before = rows.firstOrNull { it.key == key } ?: return this
        val after = change(before)
        if (after.group == before.group) return copy(rows = rows.map { if (it.key == key) after else it })
        val others = rows.filterNot { it.key == key }
        val at = when (after.group) {
            null -> others.indexOfFirst { it.group != null }.takeIf { it >= 0 } ?: others.size
            else -> others.indexOfLast { it.group == after.group }.let { if (it >= 0) it + 1 else others.size }
        }
        return copy(rows = others.take(at) + after + others.drop(at))
    }

    /**
     * With [ingredientId] as the food of every row that has none and whose [DraftRow.word] is [word] (issue 534): a food
     * chosen for a word is that word's in the whole recipe, as it is in the next one.
     */
    fun choosing(word: String, ingredientId: Long): RecipeDraft =
        copy(rows = rows.map { if (it.ingredientId == null && sameWord(it.word, word)) it.copy(ingredientId = ingredientId) else it })

    /** With [by] servings more (or fewer, below 0), kept within the 1 to 100 a recipe may make. */
    fun stepServings(by: Int): RecipeDraft = copy(servings = ((servingCount ?: 1) + by).coerceIn(1, MAX_SERVINGS).toString())

    /** How many rows do not count as they should ([countsAsWritten]), with the ingredients of [catalogue]. */
    fun notCounted(catalogue: Map<Long, Ingredient>): Int = rows.count { !it.countsAsWritten(it.ingredientId?.let(catalogue::get)) }

    /** Without the row [key]; the heading it was the last row of stays, as an empty group. */
    fun removing(key: Long): RecipeDraft {
        val group = rows.firstOrNull { it.key == key }?.group
        val left = rows.filterNot { it.key == key }
        return copy(rows = left, groups = if (group != null && left.none { it.group == group }) (groups + group).distinct() else groups)
    }

    /**
     * With the heading [from] called [to] on every row under it, and for the rows to come. Renamed to nothing (blank) it is
     * [ungrouping]: the group is gone and its rows stay, without one.
     */
    fun renaming(from: String?, to: String?): RecipeDraft {
        val name = to?.trim()?.ifEmpty { null }
        if (name == null && from != null) return ungrouping(from)
        val renamed = groups.map { if (it == from) name else it }.filterNotNull().distinct()
        return copy(rows = rows.map { if (it.group == from) it.copy(group = name) else it }, addingTo = if (addingTo == from) name else addingTo, groups = renamed)
    }

    /**
     * Without the heading [name] ("Remove group", issue 623): an empty group is gone, and the rows under it stay, without a
     * group, in their order. They move up to just before the first heading, after the rows that have no group there: a
     * heading is drawn where the group changes, so a row without one left below another group would show under that group.
     * Rows to come go where they then show, under the last row's heading, as for a recipe just opened ([toDraft]).
     */
    fun ungrouping(name: String): RecipeDraft {
        val (freed, others) = rows.partition { it.group == name }
        val firstHeading = others.indexOfFirst { it.group != null }.takeIf { it >= 0 } ?: others.size
        val moved = others.take(firstHeading) + freed.map { it.copy(group = null) } + others.drop(firstHeading)
        return copy(rows = moved, groups = groups - name, addingTo = if (addingTo == name) moved.lastOrNull()?.group else addingTo)
    }
}

/** The recipe as the editor starts on it: each line a row as it was ([DraftRow.original]), with the ingredient it means. */
fun RecipeDetail.toDraft(): RecipeDraft {
    val rows = ingredients.mapIndexed { index, mapped ->
        val line = mapped.line
        val original = RecipeLineInput(line.amount, line.unit, line.item, line.ingredientId, line.group)
        DraftRow(index.toLong(), amountText(line.amount), line.unit, line.item, mapped.ingredientId, line.group, original, mapped.ingredientId)
    }
    return RecipeDraft(
        title = summary.title,
        servings = (summary.servings ?: 1).toString(),
        rows = rows,
        instructions = instructions,
        tags = summary.tags,
        slots = summary.mealSlots.toSet(),
        meal = summary.kind == RecipeKind.MEAL,
        addingTo = rows.lastOrNull()?.group,
        unread = problems.filter { it.startsWith(UNREADABLE_LINE) }.map { it.removePrefix(UNREADABLE_LINE) },
        nextKey = rows.size.toLong(),
        time = summary.minutes?.toString().orEmpty(),
    )
}

/**
 * A new recipe that starts as a copy of this one and is not saved ("Copy one of mine", issue 577): its content as
 * [toDraft] has it, its time too, named "<name> (copy)" as the server's copy of a recipe is (the "Duplicate" of a recipe's
 * page). Not its picture: a photo is given to a recipe once it is saved, as the server's copy has none either.
 */
fun RecipeDetail.copyDraft(): RecipeDraft = toDraft().copy(title = "${summary.title} (copy)")

/** How the server names a line of a cooking-site file it could not read, in a recipe's problems. */
private const val UNREADABLE_LINE = "Unreadable ingredient line: "

/** The most servings a recipe may make, as the server takes them. */
const val MAX_SERVINGS = 100

/**
 * The word a row's food is chosen by and linked to (issue 534): what its line names as the ingredient (`coriander` in
 * `1 bunch coriander`, `lemon, juiced` in `1 | lemon | juiced`), as the server looks a line up by.
 */
val DraftRow.word: String get() = label()

/** Whether two words are the same to the server's links: without regard to case or to spaces around and between words. */
private fun sameWord(a: String, b: String): Boolean = normalWord(a) == normalWord(b)

private fun normalWord(word: String) = word.trim().lowercase().replace(Regex("\\s+"), " ")

/**
 * Whether [this] row counts as it should with [ingredient]: counted, an ingredient that is left out on purpose, or
 * seasoning without an amount ("salt to taste"). Any other makes the totals too low, which the editor says in the check colour.
 */
fun DraftRow.countsAsWritten(ingredient: Ingredient?, count: RowCount = count(ingredient)): Boolean = when (count) {
    RowCount.COUNTED, RowCount.NEGLIGIBLE -> true
    RowCount.NO_AMOUNT -> NutritionCalculator.isSeasoning(label(ingredient), ingredient)
    else -> false
}

/** A row's unit when it counts pieces: the table's key, which the cooking site's `stuks` means too. */
const val PIECE = PIECE_UNIT

/**
 * The units a row of [ingredient] can be in (issue 342): grams always, millilitres when a millilitre's weight is known
 * (its density, or values counted per 100 ml), pieces when a piece's weight is, then its named portions (issue 351);
 * and the row's [current] unit, whatever it is, so that a line of the cooking site keeps the unit it had (`tbsp`,
 * `clove`). A portion the ingredient no longer has is not offered, not even to the row in it: that row shows its unit
 * on its button and says the portion is gone ([RowCount.PORTION_GONE]).
 */
fun unitChoices(ingredient: Ingredient?, current: String?): List<String> = buildList {
    addAll(ingredient?.units ?: listOf("g", "ml", PIECE))
    val goneOrNamed = ingredient != null && current != null && (ingredient.portionNamed(current) != null || ingredient.hadPortion(current))
    if (current != null && current !in this && !goneOrNamed) add(current)
}

/**
 * The amount a picked [ingredient] starts with (issue 346; the log-food screen's amount sheet): one piece or one portion, 100 ml or 100 g of the unit the
 * account last saved it in ([Ingredient.lastUnit]) when the ingredient still has that unit ([unitChoices]; a portion
 * removed since it has not); else, as for one never used, one piece when a piece's weight is known, else 100 ml of a
 * drink or 100 g.
 */
fun startingAmount(ingredient: Ingredient): Pair<Double, String> {
    val portion = ingredient.portionNamed(ingredient.lastUnit)
    val last = ingredient.lastUnit?.takeIf { it in unitChoices(ingredient, null) }
    return when {
        portion != null -> 1.0 to portion.name
        last == PIECE -> 1.0 to PIECE
        last != null -> 100.0 to last
        ingredient.gramsPerPiece != null -> 1.0 to PIECE
        ingredient.values?.basis == FoodBasis.PER_100_ML -> 100.0 to "ml"
        else -> 100.0 to "g"
    }
}

/**
 * [row] in [unit], its amount the same quantity of [ingredient] where that can be worked out (both sides a weight or both
 * a volume, a portion as what it holds and a piece by its weight, or across the two through a known density); else the
 * same number. The quantity is not rounded: the field shows at most three decimals ([convertedText]) and the row keeps
 * the exact amount and the quantity it stood for behind it ([DraftRow.converted]), so g to a pack and back is the grams it
 * was. A unit that named the ingredient (`1 | lemon | juiced`) leaves its name in the text (`lemon, juiced`), so the row
 * still says what it is; a portion of the ingredient names a size, not the ingredient, and stays out of the text.
 */
fun DraftRow.inUnit(unit: String, ingredient: Ingredient?): DraftRow {
    val before = line()
    val namesIt = before?.unitIsTheIngredient == true && (ingredient == null || !before.inPortionOf(ingredient))
    val text = if (namesIt) before!!.ingredientText else text
    val held = converted?.takeIf { it.text == amount }?.held ?: amountValue?.let { value -> this.unit?.let { measureOf(value, it, text, ingredient) } }
    val value = held?.let { quantityIn(it, unit, text, ingredient) }
        ?: return copy(unit = unit, text = text, converted = converted?.takeIf { it.text == amount }?.copy(held = null))
    val shown = convertedText(value, unit)
    return copy(unit = unit, text = text, amount = shown, converted = Converted(shown, value, held))
}

/** A quantity of an ingredient as a weight in grams or, when [ml], a volume in millilitres. */
@Serializable
data class Measure(val amount: Double, val ml: Boolean)

/**
 * An amount a change of unit gave a row: the [text] the field shows, the exact [amount] it stands for, and the quantity
 * the row [held] before any change of unit (null once a unit could not be converted to), which each later change starts from.
 */
@Serializable
data class Converted(val text: String, val amount: Double, val held: Measure?)

/** A converted amount as the field shows it: grams and millilitres to a tenth from 10 on, anything else to a thousandth. */
private fun convertedText(amount: Double, unit: String): String {
    val shown = if ((unit == "g" || unit == "ml") && amount >= 10) (amount * 10).roundToLong() / 10.0 else amount
    return formatLabelValue(shown, FormatLocale.English)
}

/**
 * [amount] in [unit] of [ingredient] as a [Measure]: a weight or a volume of the unit table as it is, one of its portions
 * as what the portion holds (grams or millilitres, issue 351), a piece by its weight; null when not known.
 */
private fun measureOf(amount: Double, unit: String, text: String, ingredient: Ingredient?): Measure? {
    val parsed = HugoRecipeParser().line(amount, unit, text, null) ?: return null
    val line = if (ingredient == null) parsed else measured(parsed, ingredient) ?: return null
    return when (line.dimension) {
        Dimension.WEIGHT -> line.baseAmount?.let { Measure(it, ml = false) }
        Dimension.VOLUME -> line.baseAmount?.let { Measure(it, ml = true) }
        Dimension.COUNT -> ingredient?.gramsPerPiece?.let { Measure(amount * it, ml = false) }
        null -> null
    }
}

/**
 * [held] in [unit]: within weights or within volumes as they are, which is how a drink counted per 100 ml counts too;
 * between a weight and a volume only through the ingredient's known density; null when unknown.
 */
private fun quantityIn(held: Measure, unit: String, text: String, ingredient: Ingredient?): Double? {
    val one = measureOf(1.0, unit, text, ingredient) ?: return null
    if (held.ml == one.ml) return held.amount / one.amount
    val gramsPerMl = ingredient?.gramsPerMl ?: return null
    return if (held.ml) held.amount * gramsPerMl / one.amount else held.amount / gramsPerMl / one.amount
}

/** How a row counts in the totals, for the line under it. */
enum class RowCount { COUNTED, NO_INGREDIENT, NEGLIGIBLE, NO_AMOUNT, NO_NUTRITION, PORTION_GONE, WEIGHT_UNKNOWN }

/**
 * How [this] row counts with [ingredient], the one it means; as [NutritionCalculator.perServing] counts its line: by the
 * values of its own label or else of its NEVO food, and a row in a portion the ingredient no longer has not at all.
 */
fun DraftRow.count(ingredient: Ingredient?): RowCount {
    val line = line()
    return when {
        ingredient == null -> RowCount.NO_INGREDIENT
        ingredient.negligible -> RowCount.NEGLIGIBLE
        line?.amount == null -> RowCount.NO_AMOUNT
        ingredient.values == null -> RowCount.NO_NUTRITION
        line.inPortionOf(ingredient) && ingredient.portionNamed(line.unit) == null -> RowCount.PORTION_GONE
        NutritionCalculator.quantityOf(line, ingredient) == null -> RowCount.WEIGHT_UNKNOWN
        else -> RowCount.COUNTED
    }
}

/** What one search found to pick: an ingredient of the account's own, or a NEVO food it does not have yet. */
sealed interface Found {
    data class Mine(val ingredient: Ingredient) : Found

    data class NewFood(val food: Food) : Found
}

/**
 * What a search for [query] offers (issue 342): the account's ingredients whose name, or whose food's name in either
 * language, has it (those starting with it first), and those whose food the NEVO search found; then the [foods] it
 * found that no ingredient of the account is yet, which picking adds. Nothing for fewer than two letters. Case and
 * accents make no difference (issue 775).
 */
fun found(catalogue: List<Ingredient>, foods: List<Food>, query: String): List<Found> {
    val words = folded(query.trim())
    if (words.length < 2) return emptyList()
    fun Ingredient.names() = listOfNotNull(name, food?.nameEn, food?.nameNl, food?.synonym).map(::folded)
    val owned = catalogue.mapNotNull { ingredient -> ingredient.food?.nevoCode?.let { it to ingredient } }.toMap()
    val byName = catalogue.filter { ingredient -> ingredient.names().any { words in it } }
        .sortedWith(compareBy({ !folded(it.name).startsWith(words) }, { folded(it.name) }))
    val byFood = foods.mapNotNull { owned[it.nevoCode] }
    val mine = (byName + byFood).distinctBy { it.id }.take(MAX_FOUND)
    val new = foods.filter { it.nevoCode !in owned }.take(MAX_FOUND)
    return mine.map(Found::Mine) + new.map(Found::NewFood)
}

/**
 * The name [found] was found by, when it is not the one its row shows (issue 775): its NEVO name in the other language or
 * its synonym, for a search whose [query] the shown name does not hold; else null. The row shows an ingredient by its own
 * name and a NEVO food by its name in [language]. A query whose words are spread over two names has none to show.
 */
fun alsoNamed(found: Found, query: String, language: Language): String? {
    val words = folded(query.trim()).split(Regex("\\s+")).filter { it.isNotEmpty() }
    fun holds(name: String) = folded(name).let { folded -> words.all { it in folded } }
    val (shown, others) = when (found) {
        is Found.Mine -> found.ingredient.name to listOfNotNull(found.ingredient.food?.nameEn, found.ingredient.food?.nameNl, found.ingredient.food?.synonym)
        is Found.NewFood -> found.food.let { food ->
            val dutch = language == Language.DUTCH
            (if (dutch) food.nameNl else food.nameEn) to listOfNotNull(if (dutch) food.nameEn else food.nameNl, food.synonym)
        }
    }
    return if (words.isEmpty() || holds(shown)) null else others.firstOrNull(::holds)
}

/** At most this many of each kind of [found], so that the rows under the search field fit on a screen. */
private const val MAX_FOUND = 8

/**
 * A name for the ingredient of [food], picked to be added: its English name, as linking makes it, followed by " (NEVO)"
 * as often as another ingredient of [catalogue] has it already (names are told apart without regard to case).
 */
fun nameFor(food: Food, catalogue: List<Ingredient>): String {
    val taken = catalogue.mapTo(HashSet()) { it.name.lowercase() }
    return generateSequence(food.nameEn) { "$it (NEVO)" }.first { it.lowercase() !in taken }
}

/**
 * A name for the ingredient that leaves [word] out of the numbers: the word with a capital, as the catalogue's names are,
 * followed by a number from 2 on as long as another ingredient of [catalogue] has it already (without regard to case).
 */
fun leftOutName(word: String, catalogue: List<Ingredient>): String = freeName(word.trim().replaceFirstChar { it.uppercaseChar() }, catalogue)
