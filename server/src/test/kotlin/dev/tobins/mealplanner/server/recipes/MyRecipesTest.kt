package dev.tobins.mealplanner.server.recipes

import dev.tobins.mealplanner.api.AddedInput
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.api.RotationInput
import dev.tobins.mealplanner.api.Routines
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
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Which recipes are mine, and the routines. A change that answers the recipe as it is then reads it after its
 * transaction: another request may have deleted the recipe in between, which is the 404 of a recipe that is not there,
 * not a server error (issue 422, as issue 398 for the rating).
 *
 * Routines that name a recipe which is gone, as one deleted before deleting unpinned it (issue 398) left them, are read
 * without it and saved again (issue 422).
 */
class MyRecipesTest {
    private val meddling = Interleaving(openDatabase("jdbc:sqlite::memory:").first)
    private val db = Database(meddling)
    private val foods = NevoFoods(FoodStore(db))
    private val priceScope = PriceScope(db, emptyList(), null, foods)
    private val alice = UserScope(
        Logins(AccountStore(db)).resolve(Identity("alice", "alice")).id, db, foods, priceScope.offers, priceScope.prices, null,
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

    @Test
    fun routinesNamingARecipeThatIsGoneAreReadWithoutItAndSaveAgain() {
        val porridge = recipe("Porridge", MealSlot.BREAKFAST)
        val bar = recipe("Oat bar", MealSlot.SNACK)
        val apple = recipe("Apple", MealSlot.SNACK)
        alice.recipes.mine.saveRoutines(Routines(breakfast = porridge, snack = bar))
        // As a recipe deleted before deleting unpinned it left them: still pinned, and gone.
        alice.recipes.store.deleteMine(porridge)
        assertEquals(Routines(breakfast = porridge, snack = bar), alice.recipes.store.routines(), "the routines name the deleted porridge")

        val read = alice.recipes.mine.routines()
        assertEquals(Routines(snack = bar), read, "read without the porridge")
        // The app saves both routines when one of them changes.
        assertEquals(Routines(snack = apple), alice.recipes.mine.saveRoutines(read.copy(snack = apple)))
        assertEquals(Routines(snack = apple), alice.recipes.store.routines(), "the stored routines no longer name the porridge")
    }

    @Test
    fun routinesAnAppReadBeforeTheirRecipeWasFoundGoneSaveWithoutIt() {
        val porridge = recipe("Porridge", MealSlot.BREAKFAST)
        val bar = recipe("Oat bar", MealSlot.SNACK)
        alice.recipes.mine.saveRoutines(Routines(breakfast = porridge))
        alice.recipes.store.deleteMine(porridge)

        // An app that read the routines while they still named the porridge sends it back with a new snack.
        assertEquals(Routines(snack = bar), alice.recipes.mine.saveRoutines(Routines(breakfast = porridge, snack = bar)))
        assertEquals(Routines(snack = bar), alice.recipes.store.routines(), "the stored routines no longer name the porridge")
        // A recipe that is not there and was not pinned is still refused.
        assertFailsWith<NotFoundException> { alice.recipes.mine.saveRoutines(Routines(breakfast = porridge, snack = bar)) }
    }
}
