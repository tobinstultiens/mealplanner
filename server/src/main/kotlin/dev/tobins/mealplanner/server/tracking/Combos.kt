package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.api.Combo
import dev.tobins.mealplanner.api.ComboFood
import dev.tobins.mealplanner.api.ComboFromGroupInput
import dev.tobins.mealplanner.api.ComboInput
import dev.tobins.mealplanner.api.ComboName
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.server.ConflictException
import dev.tobins.mealplanner.server.NotFoundException
import dev.tobins.mealplanner.server.db.SelectComboFoods
import dev.tobins.mealplanner.server.foodLine
import dev.tobins.mealplanner.server.ingredients.Catalogue
import dev.tobins.mealplanner.server.db.Combo as ComboRow

/**
 * The account's combos (issue 467): named sets of its foods eaten together, made by hand or from a group of the diary,
 * renamed, changed and deleted. Logging one is [FoodLogging.logCombo]'s, which reads it here. A food is checked as a food
 * logged is ([foodLine]): the account's (another's is not there, 404), in a positive amount of one of its units (else a
 * 400), so that a combo saved can be logged as it was saved.
 */
class Combos(private val store: TrackingStore, private val ingredients: Catalogue) {
    /** The account's combos by name, each with its foods in its order. */
    fun list(): List<Combo> {
        val foods = store.comboFoods().groupBy { it.comboId }
        return store.combos().map { it.toCombo(foods[it.id].orEmpty()) }
    }

    /** The account's combo [id]; another's is not there (404). */
    fun find(id: Long): Combo {
        val combo = store.combo(id) ?: throw NotFoundException("No combo with id $id")
        return combo.toCombo(store.foodsOfCombo(id))
    }

    /** A new combo of [input]'s name and foods. */
    fun create(input: ComboInput): Combo {
        val name = checkedName(input.name)
        val id = store.writing { insert(name, checkedFoods(input.foods)) }
        return find(id)
    }

    /**
     * A new combo named [input]'s name of the foods of the account's group [ComboFromGroupInput.groupId] (another's is
     * not there, 404) in their amounts and units, in the order they were logged. A typed entry or a food gone from the
     * catalogue is no food a combo can hold and is left out; a group with nothing else is a 409.
     */
    fun fromGroup(input: ComboFromGroupInput): Combo {
        val name = checkedName(input.name)
        val id = store.writing {
            val entries = store.groupEntries(input.groupId).ifEmpty { throw NotFoundException("No group with id ${input.groupId}") }
            val foods = entries.filter { it.ingredientId != null && it.amount != null && it.unit != null }
                .map { MealFoodInput(it.ingredientId!!, it.amount!!, it.unit!!) }
            if (foods.isEmpty()) throw ConflictException("This group has no food of your catalogue to make a combo of")
            insert(name, checkedFoods(foods))
        }
        return find(id)
    }

    /** Combo [id] with [input]'s name and foods instead of its own; another account's is not there (404). */
    fun change(id: Long, input: ComboInput): Combo {
        val name = checkedName(input.name)
        store.writing {
            requireCombo(id)
            val foods = checkedFoods(input.foods)
            store.renameCombo(id, name)
            store.replaceComboFoods(id, foods)
        }
        return find(id)
    }

    /** Combo [id] renamed, its foods as they are; another account's is not there (404). */
    fun rename(id: Long, input: ComboName): Combo {
        val name = checkedName(input.name)
        store.writing {
            requireCombo(id)
            store.renameCombo(id, name)
        }
        return find(id)
    }

    /** Deletes combo [id]; what was logged from it stays as it was. Another account's is not there (404). */
    fun delete(id: Long) = store.writing {
        requireCombo(id)
        store.deleteCombo(id)
    }

    /** A new combo of [name] and [foods]; its id. */
    private fun insert(name: String, foods: List<ComboFoodRow>): Long = store.insertCombo(name).also { store.replaceComboFoods(it, foods) }

    private fun requireCombo(id: Long) {
        store.combo(id) ?: throw NotFoundException("No combo with id $id")
    }

    /** [foods] each checked ([checkedFood]): at least one, and no more than are logged at once ([FoodLogging.MAX_FOODS]). */
    private fun checkedFoods(foods: List<MealFoodInput>): List<ComboFoodRow> {
        require(foods.size in 1..FoodLogging.MAX_FOODS) { "a combo has between 1 and ${FoodLogging.MAX_FOODS} foods" }
        return foods.map(::checkedFood)
    }

    private fun checkedName(name: String): String {
        require(name.isNotBlank()) { "name must not be blank" }
        return name.trim()
    }

    /** [input] as the combo keeps it: the account's food (404 for another's) in an amount of one of its units, as spelled. */
    private fun checkedFood(input: MealFoodInput): ComboFoodRow {
        val ingredient = ingredients.find(input.ingredientId) ?: throw NotFoundException("No ingredient with id ${input.ingredientId}")
        val line = foodLine(ingredient, input)
        return ComboFoodRow(ingredient.id, ingredient.name, line.amount ?: input.amount, line.unit ?: input.unit)
    }

    /**
     * The combo with its [foods]. A food without its name now is gone from the account's catalogue: it keeps the name it
     * had and no food, which is how the combo says it is gone.
     */
    private fun ComboRow.toCombo(foods: List<SelectComboFoods>) = Combo(
        id = id,
        name = name,
        foods = foods.map { ComboFood(it.ingredientId.takeIf { _ -> it.currentName != null }, it.currentName ?: it.foodName, it.amount, it.unit) },
    )
}
