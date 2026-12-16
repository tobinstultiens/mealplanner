package dev.tobins.mealplanner.server.ingredients

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.LabelNutrition
import dev.tobins.mealplanner.api.Portion
import dev.tobins.mealplanner.nutrition.portionKey
import dev.tobins.mealplanner.nutrition.portionNameProblem
import dev.tobins.mealplanner.server.NotFoundException
import dev.tobins.mealplanner.server.ingredients.products.ProductFinder

/**
 * Writes an ingredient's values once they are checked: its name, NEVO food and weights, its own label, its portions and
 * the barcode it was scanned or typed with (issue 523), for a new ingredient or one replaced. It moves no tick: [Catalogue] runs these inside its [Catalogue.linking], as
 * [TextMappings] does. It reads and writes through [store], built for the account.
 */
class IngredientEdits(private val store: IngredientStore, private val foods: NevoFoods) {
    /** Writes [input] as a new ingredient, with its label and portions, and gives it. */
    fun insert(input: IngredientInput): Ingredient {
        validate(input, selfId = null)
        val id = store.insert(
            input.name.trim(), input.nevoCode, input.gramsPerPiece, input.gramsPerMl,
            input.category, input.pricePerKg, input.isStaple, input.negligible,
        )
        saveLabel(id, input.label)
        input.portions?.let { savePortions(id, it) }
        input.barcode?.let { store.setBarcode(id, ProductFinder.barcodeOf(it)) }
        return checkNotNull(store.ingredient(id)).toIngredient(store.portionsOf(id), foods)
    }

    /**
     * Replaces ingredient [id] with [input]: its values of its own too ([IngredientInput.label], none when null), and its
     * portions when [IngredientInput.portions] gives them. Another account's is one that does not exist (404).
     */
    fun update(id: Long, input: IngredientInput): Ingredient {
        store.ingredient(id) ?: throw NotFoundException("No ingredient with id $id")
        validate(input, selfId = id)
        store.update(
            id, input.name.trim(), input.nevoCode, input.gramsPerPiece, input.gramsPerMl,
            input.category, input.pricePerKg, input.isStaple, input.negligible,
        )
        saveLabel(id, input.label)
        input.portions?.let { savePortions(id, it) }
        input.barcode?.let { store.setBarcode(id, ProductFinder.barcodeOf(it)) }
        return checkNotNull(store.ingredient(id)).toIngredient(store.portionsOf(id), foods)
    }

    private fun saveLabel(id: Long, label: LabelNutrition?) {
        store.setLabel(id, label?.basis, label?.per100, label?.source?.trim()?.ifEmpty { null })
    }

    /**
     * Makes [portions] ingredient [id]'s, in their order. One it had that is not among them is kept as removed, so that a
     * line in it counts as nothing rather than as pieces ([Ingredient.removedPortions]); one given again is the same row.
     */
    private fun savePortions(id: Long, portions: List<Portion>) {
        store.removePortions(id)
        portions.forEachIndexed { index, portion ->
            val name = portion.name.trim()
            store.insertPortion(id, portionKey(name), name, portion.grams, portion.ml, index.toLong())
            store.keepPortion(id, portionKey(name), name, portion.grams, portion.ml, index.toLong())
        }
    }

    /**
     * Fails unless [input] may be ingredient [selfId] (null for a new one): a name no other ingredient of the account
     * has, weights and a price above 0, a NEVO food that exists, and a label and portions as [validateLabel] and
     * [validatePortions] want them.
     */
    fun validate(input: IngredientInput, selfId: Long?) {
        require(input.name.isNotBlank()) { "name must not be blank" }
        require(listOfNotNull(input.gramsPerPiece, input.gramsPerMl, input.pricePerKg).all { it > 0 && it.isFinite() }) {
            "gramsPerPiece, gramsPerMl and pricePerKg must be positive"
        }
        input.nevoCode?.let { if (foods.find(it) == null) throw NotFoundException("No NEVO food $it") }
        store.byName(input.name.trim())?.let {
            require(it.id == selfId) { "An ingredient named '${it.name}' already exists" }
        }
        input.label?.let(::validateLabel)
        input.portions?.let(::validatePortions)
        input.barcode?.let(ProductFinder::barcodeOf)
    }

    /**
     * A label's values are each a number of 0 or more, or unknown; its energy must be known, since a product without it
     * would add nothing to a day's kcal and still say it was counted.
     */
    private fun validateLabel(label: LabelNutrition) {
        val values = with(label.per100) { listOf(kcal, proteinG, fatG, saturatedFatG, carbsG, sugarG, fibreG, sodiumMg) }
        require(label.per100.kcal != null) { "A label's energy (kcal) is needed" }
        require(values.filterNotNull().all { it >= 0 && it.isFinite() }) { "A label's values must be 0 or more" }
        require((label.source?.length ?: 0) <= MAX_SOURCE) { "A label's source is at most $MAX_SOURCE characters" }
    }

    /** Each portion has a name ([portionNameProblem]) of its own, without regard to case, and a weight or a volume above 0. */
    private fun validatePortions(portions: List<Portion>) {
        val seen = HashSet<String>()
        for (portion in portions) {
            portionNameProblem(portion.name)?.let { throw IllegalArgumentException(it) }
            require(seen.add(portionKey(portion.name))) { "Two portions are named '${portion.name.trim()}'" }
            val size = listOfNotNull(portion.grams, portion.ml)
            require(size.size == 1 && size.single() > 0 && size.single().isFinite()) {
                "The portion '${portion.name.trim()}' needs a weight in grams or a volume in ml above 0, not both"
            }
        }
    }

    private companion object {
        /** The longest [LabelNutrition.source]: a product's id or barcode, with room to spare. */
        const val MAX_SOURCE = 200
    }
}
