package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.Food
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.RecipeLineInput
import dev.tobins.mealplanner.nutrition.NutritionCalculator
import dev.tobins.mealplanner.nutrition.inPortionOf
import dev.tobins.mealplanner.nutrition.portionKey
import dev.tobins.mealplanner.nutrition.values
import dev.tobins.mealplanner.recipes.PlainLines
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.max

/*
 * Adding an ingredient by search and amount (issue 639, `docs/design/recipe-editor-ux/Main.dc.html`): the amount sheet's
 * model, the line a search may start with, and the recipe's own words of a counted row. Kept apart from the screen so that
 * it is tested without drawing it.
 */

/**
 * The amount sheet: the [row] one [food] is or will be in the recipe, as it changes. It is a row being added (from the
 * search, [changing] false) or a counted row pressed ([changing], with the row's own key), which "Change the amount" or
 * "Remove from the recipe" ends. A NEVO food the account does not have yet is [newFood], with [food] made of it to count by
 * (id [NEW_FOOD_ID]); it becomes an ingredient of the account when it is added. So does a store's product a scanned barcode
 * found (issue 640), which is [newProduct], the food it would be saved as, with [food] made of it ([productIngredient]).
 *
 * The sheet opens in the row's unit ([opened]): a row with a unit of its own ("2 tbsp", "1 bunch", a portion of the food)
 * counts in it and keeps reading so, until grams or a portion is chosen instead (the owner's "Keep the unit", 17 December
 * 2026). Less and more step through grams and millilitres as the design does (10 below 100, else 50, never below 5), and
 * through any other unit by one (by a half from one down). The chips are the design's: 100 of the base unit and each portion
 * of the food as what it weighs, which set the amount in the base unit; and, for a row that opened in a unit of its own, that
 * unit with the amount it had, which goes back to it.
 *
 * The sheet of a row in the recipe also has a field for the recipe's own words of the row (issue 657): [words] is what was
 * typed in it, null until something is ([shownWords]).
 */
@Serializable
data class IngredientAmount(
    val food: Ingredient,
    val row: DraftRow,
    val opened: DraftRow,
    val changing: Boolean,
    val newFood: Food? = null,
    val words: String? = null,
    val newProduct: IngredientInput? = null,
) {
    /** Whether the food is not the account's yet: a NEVO food or a store's product, made one of its foods when it is added. */
    val isNew: Boolean get() = newFood != null || newProduct != null

    /** The unit the food is weighed in: millilitres for one counted per 100 ml, else grams. */
    val baseUnit: String get() = if (food.values?.basis == FoodBasis.PER_100_ML) "ml" else "g"

    /** Whether there is an amount to add or change to: one above 0. */
    val ready: Boolean get() = row.amountValue != null

    /** The amount as typed in the sheet's field: digits and one decimal separator, at most [MAX_TYPED] characters. */
    fun typing(text: String): IngredientAmount {
        val kept = text.filter { it.isDigit() || it == '.' || it == ',' }.take(MAX_TYPED)
        return copy(row = row.copy(amount = kept))
    }

    /**
     * What the field of the recipe's own words shows: what was typed in it; before that the row's words, or nothing while
     * they are only the food's name, which the field then shows as its hint.
     */
    val shownWords: String get() = words ?: row.text.takeUnless { it.trim() == food.name.trim() }.orEmpty()

    /** The recipe's own words of the row as typed in the sheet's field ([words]); emptied, the row reads as the food's name. */
    fun naming(typed: String): IngredientAmount = copy(words = typed).wordsKept()

    /**
     * Once something was typed in the field, the row's text is what it shows, whatever the chips, steps and foods chosen
     * before or after: the words, or emptied the food's name. A row whose unit names its food (`1 lemon`) is that name
     * already, so emptied its text is nothing, and it is saved as `1 lemon`, not `1 lemon Lemon`.
     */
    private fun wordsKept(): IngredientAmount {
        val typed = words ?: return this
        val namesFood = row.copy(text = "").line()?.let { it.unitIsTheIngredient && !it.inPortionOf(food) } == true
        return copy(row = row.copy(text = typed.trim().ifEmpty { if (namesFood) "" else food.name }))
    }

    /** One step less ("−"); nothing while there is no amount or a step would leave none. */
    fun less(): IngredientAmount = stepped(up = false)

    /** One step more ("+"); from nothing, the first step. */
    fun more(): IngredientAmount = stepped(up = true)

    private fun stepped(up: Boolean): IngredientAmount {
        val now = row.amountValue ?: if (up) 0.0 else return this
        val next = if (row.unit == "g" || row.unit == "ml") {
            val step = if (now < 100) 10.0 else 50.0
            if (up) now + step else max(MIN_METRIC, now - step)
        } else {
            val step = if (now <= 1) 0.5 else 1.0
            if (up) now + step else now - step
        }
        if (next <= 0 || next == now) return this
        return copy(row = row.copy(amount = amountText(next)))
    }

    /** The chips under the amount, in the order the sheet shows them. */
    val chips: List<AmountChip>
        get() = buildList {
            add(AmountChip(baseUnit, 100.0, count = 100.0, name = baseUnit, weight = null))
            val own = opened.unit ?: PIECE
            val ownAmount = opened.amountValue
            if (own != baseUnit && ownAmount != null) add(AmountChip(own, ownAmount, count = ownAmount, name = own, weight = weightOf(ownAmount, own), ownUnit = true))
            // One of the row's own unit, when it is a piece by another word (`1 lemon`): no second chip of a piece then.
            val ownOne = if (own != baseUnit) weightOf(1.0, own) else null
            food.portions.filter { portionKey(it.name) != portionKey(own) }.forEach { portion ->
                weightOf(1.0, portion.name)?.let { add(AmountChip(baseUnit, it, count = null, name = portion.name, weight = it)) }
            }
            if (food.gramsPerPiece != null && own != PIECE) {
                weightOf(1.0, PIECE)?.takeIf { ownOne == null || abs(it - ownOne) >= 0.005 }?.let { add(AmountChip(baseUnit, it, count = 1.0, name = PIECE, weight = it)) }
            }
        }

    /** Whether [chip] is what the amount is now. */
    fun isChosen(chip: AmountChip): Boolean {
        val amount = row.amountValue ?: return false
        return (row.unit ?: PIECE) == chip.unit && abs(amount - chip.amount) < 0.005
    }

    /** With the amount of [chip]: the opened unit and amount again, or that amount in the base unit. */
    fun choosing(chip: AmountChip): IngredientAmount = when {
        chip.ownUnit -> copy(row = row.copy(amount = opened.amount, unit = opened.unit, text = opened.text, converted = opened.converted))
        else -> copy(row = row.inUnit(chip.unit, food).copy(amount = amountText(chip.amount), converted = null))
    }.wordsKept()

    /**
     * The sheet of the same row with another food ("Another food", issue 639), of which nothing is in the recipe until
     * "Change the amount". The amount and unit stay when they count for the new food ("300 g", "2 tbsp" of another oil); a
     * unit that does not ("1 lemon" given to olive oil) becomes what it weighed, in the new food's base unit (100 g), and one
     * whose weight is not known either the amount the new food starts in. The recipe's own words are cleared (issue 701): the
     * row reads as the new food's name, also a row that came from a pasted line, and the sheet's field shows empty; "finely
     * chopped" is typed again if it still applies. The same food chosen again changes nothing, words included.
     */
    fun withFood(found: Found, catalogue: List<Ingredient>): IngredientAmount = when (found) {
        is Found.Mine -> withIngredient(found.ingredient, null, null)
        is Found.NewFood -> withIngredient(newIngredient(found.food, catalogue), found.food, null)
    }

    /** As [withFood], with a store's product a scanned barcode found (issue 640), of which nothing is saved until "Change the amount". */
    fun withProduct(product: IngredientInput): IngredientAmount = withIngredient(productIngredient(product), null, product)

    private fun withIngredient(next: Ingredient, made: Food?, product: IngredientInput?): IngredientAmount {
        val same = next.id == food.id && next.id != NEW_FOOD_ID
        val text = if (!same || row.text.isBlank()) next.name else row.text
        val kept = row.copy(ingredientId = next.id, text = text, converted = null)
        val nextBase = if (next.values?.basis == FoodBasis.PER_100_ML) "ml" else "g"
        val weighed = row.amountValue?.let { weightOf(it, row.unit ?: PIECE) }
            ?.let { kept.copy(amount = amountText(it), unit = baseUnit).inUnit(nextBase, next).copy(converted = null) }
        val starting = startingAmount(next).let { (amount, unit) -> kept.copy(amount = amountText(amount), unit = unit) }
        val moved = listOfNotNull(kept, weighed, starting).first { it.count(next) == RowCount.COUNTED || it === starting }
        return copy(food = next, newFood = made, newProduct = product, row = moved, opened = moved, words = if (same) words else null).wordsKept()
    }

    /** The row under [group] (a heading of the recipe; null for none), which "Change the amount" moves it to. */
    fun inGroup(group: String?): IngredientAmount = copy(row = row.copy(group = group))

    /** What [amount] of [unit] of the food weighs in the [baseUnit]; null when that is not known. */
    private fun weightOf(amount: Double, unit: String): Double? {
        val converted = DraftRow(0, amountText(amount), unit, row.text, food.id, null).inUnit(baseUnit, food).converted
        return converted?.takeIf { it.held != null }?.amount
    }

    /** What the row adds to the whole recipe now; null while it does not count (no amount, a unit the food has no weight for). */
    internal fun adds(): Macros? {
        if (!ready || row.count(food) != RowCount.COUNTED) return null
        return Macros.of(NutritionCalculator.ofLines(listOf(row.input() to food), servings = 1)?.perServing)
    }

    /** What one serving of [draft] has with the row as it is now: in place of the row it was, or added to the others. */
    internal fun servingAfter(draft: RecipeDraft, catalogue: Map<Long, Ingredient>): Macros {
        val rows = if (changing) draft.rows.map { if (it.key == row.key) row else it } else draft.rows + row
        return RecipeNumbers(draft.copy(rows = rows), catalogue + (food.id to food)).perServing
    }

    companion object {
        /** The id of a NEVO food that is not an ingredient of the account yet, while the sheet counts by it. */
        const val NEW_FOOD_ID = -1L

        /** The key of a row being added, until it is in the recipe. */
        const val NEW_ROW_KEY = -1L

        /** The fewest grams or millilitres less goes down to, as the design has it. */
        const val MIN_METRIC = 5.0

        /** More characters than an amount needs: `1250.5`. */
        const val MAX_TYPED = 7

        /**
         * The sheet for adding [found] in the amount of [line] when one was typed with it ("400 ml"), else in the amount it
         * starts in ([startingAmount]); the row reads [line]'s words, or the food's name.
         */
        fun adding(found: Found, catalogue: List<Ingredient>, line: RecipeLineInput? = null): IngredientAmount = when (found) {
            is Found.Mine -> adding(found.ingredient, line)
            is Found.NewFood -> adding(newIngredient(found.food, catalogue), line).copy(newFood = found.food)
        }

        /** The sheet for adding a store's [product] that a scanned barcode found (issue 640), as [adding] a food. */
        fun addingProduct(product: IngredientInput, line: RecipeLineInput? = null): IngredientAmount =
            adding(productIngredient(product), line).copy(newProduct = product)

        private fun adding(food: Ingredient, line: RecipeLineInput?): IngredientAmount {
            val (amount, unit) = line?.amount?.let { it to line.unit } ?: startingAmount(food)
            val row = DraftRow(NEW_ROW_KEY, amountText(amount), unit, line?.text?.takeIf { it.isNotBlank() } ?: food.name, food.id, null)
            return IngredientAmount(food, row, row, changing = false)
        }

        /** The sheet for counted [row] of [food], pressed to change or remove it. */
        fun changing(row: DraftRow, food: Ingredient): IngredientAmount = IngredientAmount(food, row, row, changing = true)

        /** An ingredient made of NEVO [food] to count by, named as adding it would name it ([nameFor]). */
        fun newIngredient(food: Food, catalogue: List<Ingredient>): Ingredient =
            Ingredient(NEW_FOOD_ID, nameFor(food, catalogue), food, null, null, null, null, false)

        /**
         * An ingredient made of a store's [product] to count by, as saving it would make it: its name, label, portions and
         * weight per piece, so that its sheet offers a piece before it is saved (issue 755).
         */
        fun productIngredient(product: IngredientInput): Ingredient =
            Ingredient(NEW_FOOD_ID, product.name, null, product.gramsPerPiece, null, null, null, false, label = product.label, portions = product.portions.orEmpty())
    }
}

/**
 * A chip of the amount sheet: what choosing it sets ([amount] of [unit]) and what it says: a [count] of [name] (`100 g`,
 * `2 tbsp`, `1 piece`) or the portion's name alone (`can`), with its [weight] in the base unit after it when that is not
 * already what it says. [ownUnit] is the unit the row opened in.
 */
data class AmountChip(
    val unit: String,
    val amount: Double,
    val count: Double?,
    val name: String,
    val weight: Double?,
    val ownUnit: Boolean = false,
)

/**
 * The amount and food typed into the search ("400 ml coconut milk", "2 el olijfolie"), read as a pasted line is
 * ([PlainLines]); null for a search without an amount, or without a food after it.
 */
fun typedLine(query: String): RecipeLineInput? =
    PlainLines.read(query).singleOrNull()?.takeIf { it.amount != null && it.text.isNotBlank() && it.group == null }

/** The words of the search a food is looked for by: those of [typedLine] after the amount, else all of it. */
fun searchWords(query: String): String = typedLine(query)?.text ?: query

/**
 * The recipe's own words of a row of [ingredient] (`lemon, juiced`), which a counted row shows small under the food's name
 * when they say more than the food: when one of their words is in neither the food's name nor its NEVO food's names, in
 * English or Dutch (a plural s aside). "coconut milk" of Coconut milk and "kipdijfilet" of Chicken thigh fillet (NEVO's
 * "Kipdijfilet rauw") say nothing more; "lemon, juiced" of Lemon does. Null when they say nothing more.
 */
fun DraftRow.ownWords(ingredient: Ingredient): String? {
    val words = label(ingredient).trim()
    val known = listOfNotNull(ingredient.name, ingredient.food?.nameEn, ingredient.food?.nameNl, ingredient.food?.synonym).flatMapTo(HashSet(), ::wordsOf)
    return words.takeIf { wordsOf(it).any { word -> word !in known } }
}

/** The words of [text] as [ownWords] compares them: in lower case, without a plural s, without punctuation. */
private fun wordsOf(text: String): List<String> =
    text.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.map { if (it.length > 3 && it.endsWith("s")) it.dropLast(1) else it }
