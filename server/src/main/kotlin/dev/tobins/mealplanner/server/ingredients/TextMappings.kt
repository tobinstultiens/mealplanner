package dev.tobins.mealplanner.server.ingredients

import dev.tobins.mealplanner.api.Food
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.MappingRequest
import dev.tobins.mealplanner.api.UnmappedText
import dev.tobins.mealplanner.nutrition.NutritionCalculator
import dev.tobins.mealplanner.nutrition.countedPart
import dev.tobins.mealplanner.nutrition.inPortionOf
import dev.tobins.mealplanner.recipes.IngredientLine
import dev.tobins.mealplanner.server.NotFoundException
import dev.tobins.mealplanner.server.ingredients.Catalogue.Companion.normalise
import dev.tobins.mealplanner.server.ingredients.Catalogue.Companion.singular
import dev.tobins.mealplanner.units.Dimension
import dev.tobins.mealplanner.server.db.Ingredient as IngredientRow

/**
 * The texts of my recipes' lines that the account links to an ingredient by hand: linking one, taking a link back, and
 * the texts that still need one, with suggestions. A link changes which row of the shopping list a text is, so each runs
 * in the [catalogue]'s [Catalogue.linking], or [Catalogue.unlinking] for one taken back. It reads and writes through
 * [store], built for the account.
 */
class TextMappings(
    private val store: IngredientStore,
    private val catalogue: Catalogue,
    private val edits: IngredientEdits,
    private val foods: NevoFoods,
) {
    /** Links a line text to an ingredient, creating the ingredient from a NEVO food if asked. */
    fun map(request: MappingRequest): Ingredient = catalogue.linking {
        val text = normalise(request.text)
        require(text.isNotEmpty()) { "text must not be blank" }
        val ingredient = when {
            request.ingredientId != null ->
                store.ingredient(request.ingredientId!!)?.toIngredient()
                    ?: throw NotFoundException("No ingredient with id ${request.ingredientId}")
            request.nevoCode != null -> {
                val food = foods.find(request.nevoCode!!) ?: throw NotFoundException("No NEVO food ${request.nevoCode}")
                store.byNevoCode(food.nevoCode)?.toIngredient()
                    ?: edits.insert(IngredientInput(name = request.name?.takeIf { it.isNotBlank() } ?: food.nameEn, nevoCode = food.nevoCode))
            }
            else -> throw IllegalArgumentException("Either ingredientId or nevoCode is required")
        }
        // Weights given with the mapping fill gaps; they never overwrite what is already known.
        val completed = ingredient.copy(
            gramsPerPiece = ingredient.gramsPerPiece ?: request.gramsPerPiece,
            gramsPerMl = ingredient.gramsPerMl ?: request.gramsPerMl,
        )
        if (completed != ingredient) {
            edits.validate(completed.toInput(), selfId = completed.id)
            store.update(
                completed.id, completed.name, completed.food?.nevoCode, completed.gramsPerPiece, completed.gramsPerMl,
                completed.category, completed.pricePerKg, completed.isStaple, completed.negligible,
            )
        }
        store.setAlias(text, completed.id)
        completed
    }

    /** Takes the link of a line text away; a tick linking it moved goes back to the text's row ([Catalogue.unlinking]). */
    fun unmap(text: String) {
        val key = normalise(text)
        catalogue.unlinking(key) { store.deleteAlias(key) }
    }

    /**
     * Line texts of my recipes that need attention, most-used first: texts with an
     * amount but no ingredient (with suggestions from the catalogue and from NEVO), and
     * linked texts that are counted in pieces while the weight per piece is unknown, or in a part of the food
     * ("3 sticks celery") while the weight of that part is.
     */
    fun unmapped(limit: Int = 50): List<UnmappedText> {
        val resolve = catalogue.resolver()
        val ingredients = catalogue.list()
        data class Use(val text: String, val recipes: MutableSet<String> = linkedSetOf(), var counted: Boolean = false, var ingredient: Ingredient? = null, var part: String? = null)

        val uses = linkedMapOf<String, Use>()
        for (row in store.myLines()) {
            val line = row.toLine()
            if (line.amount == null) continue
            val ingredient = resolve(line)
            if (ingredient?.negligible == true) continue
            // A line in a portion is weighed by the portion, or not at all once it is gone: a weight per piece would not help.
            val needsWeight = ingredient != null && line.dimension == Dimension.COUNT && !line.inPortionOf(ingredient) && NutritionCalculator.quantityOf(line, ingredient) == null
            if (ingredient != null && !needsWeight) continue
            // Unlinked variants of one ingredient ("garlic, minced", "garlic, crushed") are one entry.
            // A food found behind the word for a part is listed by the text that named it, not as "tenen".
            val behind = line.partAndText()?.second?.takeIf { resolve(IngredientLine(null, null, null, null, it, null))?.id == ingredient?.id }
            val text = IngredientLine.withoutDescriptors(IngredientLine.coreText(behind?.takeIf { ingredient != null } ?: line.ingredientText))
            // Keyed without the plural s, so "chicken thigh" and "chicken thighs" are one entry.
            val use = uses.getOrPut(singular(text)) { Use(text) }
            use.recipes += row.title
            use.ingredient = ingredient
            use.part = use.part ?: ingredient?.let { line.countedPart(it) }?.written
            if (line.dimension == Dimension.COUNT) use.counted = true
        }
        return uses.entries
            .sortedWith(compareByDescending<Map.Entry<String, Use>> { it.value.recipes.size }.thenBy { it.key })
            .take(limit)
            .map { (_, use) ->
                val text = use.text
                val terms = if (use.ingredient == null) searchTerms(text) else emptyList()
                UnmappedText(
                    text = text,
                    recipeCount = use.recipes.size,
                    exampleRecipe = use.recipes.first(),
                    countedInPieces = use.counted,
                    linkedIngredient = use.ingredient,
                    suggestedIngredients = terms.firstNotNullOfOrNull { term ->
                        ingredients.filter { it.name.contains(term, ignoreCase = true) }.take(3).ifEmpty { null }
                    }.orEmpty(),
                    suggestedFoods = suggestFoods(terms),
                    part = use.part,
                )
            }
    }

    private fun suggestFoods(terms: List<String>): List<Food> =
        terms.firstNotNullOfOrNull { foods.search(it, limit = 5).ifEmpty { null } }.orEmpty()

    private fun IngredientRow.toIngredient(): Ingredient = toIngredient(store.portionsOf(id), foods)

    private fun Ingredient.toInput() =
        IngredientInput(name, food?.nevoCode, gramsPerPiece, gramsPerMl, category, pricePerKg, isStaple, negligible)

    companion object {
        /**
         * Search terms for a line text, most specific first. Preparation notes after a
         * comma or in brackets are dropped. Recipes qualify ingredients more than NEVO
         * does, so the full phrase is followed by shorter phrases without the leading
         * words ("light soy sauce" -> "soy sauce") and then by the single words in order
         * ("chicken thigh" -> "chicken").
         */
        fun searchTerms(text: String): List<String> {
            val core = text.substringBefore(',').replace(Regex("\\(.*?\\)"), " ")
            val words = core.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 1 }
            val phrases = (0..words.size - 2).map { words.drop(it).joinToString(" ") }
            return (phrases + words).distinct()
        }
    }
}
