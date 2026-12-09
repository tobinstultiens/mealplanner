package dev.tobins.mealplanner.server.recipes

import dev.tobins.mealplanner.api.AddedInput
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.api.RotationInput
import dev.tobins.mealplanner.server.Interleaving
import dev.tobins.mealplanner.server.NotFoundException
import dev.tobins.mealplanner.server.UserScope
import dev.tobins.mealplanner.server.accounts.AccountStore
import dev.tobins.mealplanner.server.accounts.Identity
import dev.tobins.mealplanner.server.accounts.Logins
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.ingredients.FoodStore
import dev.tobins.mealplanner.server.ingredients.NevoFoods
import dev.tobins.mealplanner.server.openDatabase
import dev.tobins.mealplanner.server.prices.PriceScope
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Which recipes are mine. A change that answers the recipe as it is then reads it after its transaction: another request
 * may have deleted the recipe in between, which is the 404 of a recipe that is not there, not a server error (issue 422,
 * as issue 398 for the rating).
 */
class MyRecipesTest {
    private val meddling = Interleaving(openDatabase("jdbc:sqlite::memory:").first)
    private val db = Database(meddling)
    private val foods = NevoFoods(FoodStore(db))
    private val priceScope = PriceScope(db, emptyList(), null, foods)
    private val alice = UserScope(
        Logins(AccountStore(db)).resolve(Identity("alice", "alice")).id, db, foods, priceScope.offers, priceScope.prices,
        createTempDirectory("pictures").toFile(),
    )

    init {
        alice.ingredients.create(IngredientInput("Beef"))
    }

    private fun recipe(title: String, slot: MealSlot = MealSlot.DINNER): Long =
        alice.recipes.edits.create(RecipeInput(title, 2, "300 | g | beef", "Cook.", mealSlots = listOf(slot))).summary.id

    @Test
    fun aRecipeDeletedWhileItIsAddedOrPutInOrOutOfTheRotationIsNotFound() {
        val changes = mapOf<String, (Long) -> Unit>(
            "added" to { alice.recipes.mine.setAdded(it, AddedInput(added = true, inRotation = false)) },
            "put in the rotation" to { alice.recipes.mine.setRotation(it, RotationInput(inRotation = true)) },
            "taken out of the rotation" to { alice.recipes.mine.setRotation(it, RotationInput(inRotation = false)) },
        )
        val answers = changes.mapValues { (what, change) ->
            val id = recipe("Beef bowl")
            // Deleted by another request once the change is stored, before the recipe it answers is read.
            meddling.once(at = { it.startsWith("SELECT") && "FROM recipe WHERE userId = ? AND id = ?" in it }) { alice.recipes.mine.delete(id) }
            val thrown = runCatching { change(id) }.exceptionOrNull()
            assertTrue(meddling.ran, "the recipe was deleted while it was $what")
            assertNull(alice.recipes.view.find(id))
            thrown?.let { it::class.simpleName }
        }
        assertEquals(changes.keys.associateWith { NotFoundException::class.simpleName }, answers)
    }
}
