package dev.tobins.mealplanner.server.recipes

import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.api.RecipeKind
import dev.tobins.mealplanner.api.RecipeSettings
import dev.tobins.mealplanner.api.RecipeSource
import dev.tobins.mealplanner.server.DatabaseBusyException
import dev.tobins.mealplanner.server.Interleaving
import dev.tobins.mealplanner.server.NotFoundException
import dev.tobins.mealplanner.server.RefusingWrites
import dev.tobins.mealplanner.server.UserScope
import dev.tobins.mealplanner.server.accounts.AccountStore
import dev.tobins.mealplanner.server.accounts.Identity
import dev.tobins.mealplanner.server.accounts.Logins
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
 * A change of a recipe that writes several rows is one transaction: when it fails halfway, none of it is stored. Saving
 * an edited recipe writes its title and servings, its slots, and its lines one after the other; the database refuses
 * the second line here, as it would a write that waited too long for its turn.
 *
 * A change that answers the recipe as it is then reads it after its transaction: another request may have deleted the
 * recipe in between, which is the 404 of a recipe that is not there (issue 398), not a server error.
 */
class RecipeEditsTest {
    private val meddling = Interleaving(openDatabase("jdbc:sqlite::memory:").first)
    private val writes = RefusingWrites(meddling)
    private val db = writes.database
    private val foods = NevoFoods(FoodStore(db))
    private val priceScope = PriceScope(db, emptyList(), null, foods)
    private val offers = priceScope.offers
    private val alice = UserScope(
        Logins(AccountStore(db)).resolve(Identity("alice", "alice")).id, db, foods, offers, priceScope.prices,
        createTempDirectory("pictures").toFile(),
    )

    init {
        alice.ingredients.create(IngredientInput("Beef"))
        alice.ingredients.create(IngredientInput("Rice"))
    }

    @Test
    fun anEditedRecipeIsStoredWithAllItsLinesOrNotAtAll() {
        val id = alice.recipes.edits.create(RecipeInput("Beef bowl", 2, "300 | g | beef", "Cook.", mealSlots = listOf(MealSlot.DINNER))).summary.id
        val before = alice.recipes.view.find(id)
        val edit = RecipeInput("Beef and rice", 4, "600 | g | beef\n200 | g | rice", "Cook both.", tags = listOf("quick"), mealSlots = listOf(MealSlot.LUNCH))

        // The recipe's row, its slots and its first line go through; the second line is refused.
        var written = 0
        writes.refuse = { sql -> sql.startsWith("INSERT INTO recipeIngredient") && ++written == 2 }
        assertFailsWith<DatabaseBusyException> { alice.recipes.edits.update(id, edit) }
        writes.refuse = { false }

        assertEquals(2, written, "the first line was written before the second was refused")
        assertEquals(before, alice.recipes.view.find(id), "neither its title, servings, slots nor lines changed")
        val saved = alice.recipes.edits.update(id, edit)
        assertEquals("Beef and rice" to listOf("beef", "rice"), saved.summary.title to saved.ingredients.map { it.line.item }, "the same edit goes through once nothing refuses it")
    }

    @Test
    fun aRecipeDeletedWhileItsRatingOrSettingsAreSavedIsNotFound() {
        val changes = mapOf<String, (Long) -> Unit>(
            "rating" to { alice.recipes.edits.setRating(it, 4) },
            "settings" to { alice.recipes.edits.updateSettings(it, RecipeSettings(RecipeKind.MEAL, listOf(MealSlot.LUNCH))) },
        )
        val answers = changes.mapValues { (what, change) ->
            val id = alice.recipes.edits.create(RecipeInput("Beef bowl", 2, "300 | g | beef", "Cook.")).summary.id
            // Deleted by another request once the change is stored, before the recipe it answers is read.
            meddling.once(at = { it.startsWith("SELECT") && "FROM recipe WHERE userId = ? AND id = ?" in it }) { alice.recipes.mine.delete(id) }
            val thrown = runCatching { change(id) }.exceptionOrNull()
            assertTrue(meddling.ran, "the recipe was deleted while its $what was saved")
            assertNull(alice.recipes.view.find(id))
            thrown?.let { it::class.simpleName }
        }
        assertEquals(changes.keys.associateWith { NotFoundException::class.simpleName }, answers)
    }

    /**
     * Issue 535: a copy of one of my recipes is a recipe of the account's own made in the app, named "<name> (copy)", with
     * the same lines linked to the same ingredients, servings, steps, tags, kind and slots; the rating is the original's
     * alone, and the original is as it was.
     */
    @Test
    fun aCopyHasTheSameLinesLinksServingsStepsAndTagsAndIsTheAccountsOwn() {
        val bowl = alice.recipes.edits.create(
            RecipeInput("Beef bowl", 3, "300 | g | beef\n150 | g | rice", "Brown the beef.\nAdd the rice.", tags = listOf("quick"), mealSlots = listOf(MealSlot.LUNCH)),
        ).summary.id
        alice.recipes.edits.updateSettings(bowl, RecipeSettings(RecipeKind.COMPONENT, listOf(MealSlot.LUNCH)))
        alice.recipes.edits.setRating(bowl, 5)
        val original = alice.recipes.view.found(bowl)

        val copy = alice.recipes.edits.copy(bowl)

        assertTrue(copy.summary.id != bowl)
        assertEquals("Beef bowl (copy)", copy.summary.title)
        assertEquals(original.ingredients, copy.ingredients, "the same lines, linked to the same ingredients")
        assertEquals(original.instructions, copy.instructions)
        with(copy.summary) {
            assertEquals(listOf(3, listOf("quick"), RecipeKind.COMPONENT, listOf(MealSlot.LUNCH)), listOf(servings, tags, kind, mealSlots))
            assertEquals(original.summary.ingredientNames, ingredientNames)
            assertEquals(listOf(RecipeSource.MANUAL, true, true, null), listOf(source, added, inRotation, rating))
        }
        assertEquals(listOf("Beef bowl", "Beef bowl (copy)"), alice.recipes.view.list().map { it.title }, "one of mine")
        assertEquals(original, alice.recipes.view.found(bowl), "the original as it was")
        assertFailsWith<NotFoundException> { alice.recipes.edits.copy(bowl + 100) }
    }

    /**
     * Issue 538: a recipe's time is saved and returned; a save without one (a released app's) keeps it, 0 takes it away, and a
     * copy has it too. A time out of range is refused and changes nothing.
     */
    @Test
    fun aTimeIsSavedAndReturnedKeptByASaveWithoutOneAndTakenAwayByZero() {
        val bowl = RecipeInput("Beef bowl", 2, "300 | g | beef", "Cook.", minutes = 45)
        val id = alice.recipes.edits.create(bowl).summary.id

        assertEquals(45, alice.recipes.view.found(id).summary.minutes)
        assertEquals(45, alice.recipes.view.list().single().minutes, "in my recipes too")
        assertEquals(45, alice.recipes.edits.copy(id).summary.minutes, "the copy's")
        val released = alice.recipes.edits.update(id, bowl.copy(title = "Beef and rice bowl", minutes = null))
        assertEquals("Beef and rice bowl" to 45, released.summary.title to released.summary.minutes, "a released app's save keeps it")
        assertEquals(90, alice.recipes.edits.update(id, bowl.copy(minutes = 90)).summary.minutes)
        for (wrong in listOf(-1, RecipeInput.MAX_MINUTES + 1)) {
            assertFailsWith<IllegalArgumentException> { alice.recipes.edits.update(id, bowl.copy(minutes = wrong)) }
            assertFailsWith<IllegalArgumentException> { alice.recipes.edits.create(bowl.copy(minutes = wrong)) }
        }
        assertEquals(90, alice.recipes.view.found(id).summary.minutes)

        assertNull(alice.recipes.edits.update(id, bowl.copy(minutes = 0)).summary.minutes, "0 takes it away")
        assertNull(alice.recipes.edits.create(bowl.copy(title = "Rice", minutes = null)).summary.minutes, "a new one without one has none")
    }

    /** A save that changes only the time is a change; one that sends the time the recipe has, or none, is not (issue 342). */
    @Test
    fun aSaveThatChangesOnlyTheTimeIsAChange() {
        val bowl = RecipeInput("Beef bowl", 2, "300 | g | beef", "Cook.", minutes = 45)
        val id = alice.recipes.edits.create(bowl).summary.id

        assertEquals(false, alice.recipes.edits.update(id, bowl).summary.edited)
        assertEquals(false, alice.recipes.edits.update(id, bowl.copy(minutes = null)).summary.edited)
        assertEquals(true, alice.recipes.edits.update(id, bowl.copy(minutes = 50)).summary.edited)
    }
}
