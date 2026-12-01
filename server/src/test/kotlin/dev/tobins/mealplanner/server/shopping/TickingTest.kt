package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.ActivityLevel
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.api.Sex
import dev.tobins.mealplanner.api.ShoppingCheck
import dev.tobins.mealplanner.api.ShoppingRowKey
import dev.tobins.mealplanner.server.ConflictException
import dev.tobins.mealplanner.server.DatabaseBusyException
import dev.tobins.mealplanner.server.Interleaving
import dev.tobins.mealplanner.server.RefusingWrites
import dev.tobins.mealplanner.server.UserScope
import dev.tobins.mealplanner.server.accounts.AccountStore
import dev.tobins.mealplanner.server.accounts.Identity
import dev.tobins.mealplanner.server.accounts.Logins
import dev.tobins.mealplanner.server.ingredients.FoodStore
import dev.tobins.mealplanner.server.ingredients.NevoFoods
import dev.tobins.mealplanner.server.ingredients.ShoppingKey
import dev.tobins.mealplanner.server.openDatabase
import dev.tobins.mealplanner.server.prices.PriceScope
import java.time.LocalDate
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * A change of the shopping list that writes several things is one transaction: when it fails halfway, none of it is
 * stored. Using up a bought item no meal needs any more puts what was bought in the stock and then takes its tick
 * out; the database refuses the second here, as it would a write that waited too long for its turn.
 *
 * And it uses up only what no meal needs as it is used up: a plan changed by another request just before, so that a meal
 * needs the item again, keeps it a row of the list (issue 398). While it holds the write turn, which every other writer
 * waits for, it works out no advice (issue 422).
 *
 * A tick remembers its row as the list has it in the transaction that stores the tick: an ingredient made by another
 * request just before, which links the row's text, leaves no row behind that says it was bought and no meal needs it.
 */
class TickingTest {
    private val week = "2026-11-16"
    private val queries = QueryLog(openDatabase("jdbc:sqlite::memory:").first)
    private val meddling = Interleaving(queries)
    private val writes = RefusingWrites(meddling)
    private val db = writes.database
    private val foods = NevoFoods(FoodStore(db))
    private val priceScope = PriceScope(db, emptyList(), null, foods)
    private val offers = priceScope.offers
    private val alice = UserScope(
        Logins(AccountStore(db)).resolve(Identity("alice", "alice")).id, db, foods, offers, priceScope.prices, null,
        createTempDirectory("pictures").toFile(), today = { LocalDate.parse(week) },
    )
    private val beef = alice.ingredients.create(IngredientInput("Beef")).id

    init {
        alice.profiles.save(Profile(80.0, 180.0, 30, Sex.MALE, ActivityLevel.LIGHT, kcalOverride = 2000))
    }

    /** Beef bought for Monday's dinner of a stew, which is then taken off the plan: bought, and no meal needs it. Gives the stew. */
    private fun boughtAndNoLongerNeeded(): Long {
        val stew = alice.recipes.edits.create(RecipeInput("Beef stew", 1, "400 | g | Beef", "Cook.", mealSlots = listOf(MealSlot.DINNER))).summary.id
        alice.plan.changes.choose(week, 0, MealSlot.DINNER, stew)
        alice.shopping.ticking.setChecked(week, ShoppingCheck("i$beef", true))
        val meals = alice.plan.view.get(week).days.flatMapIndexed { day, plan -> plan.meals.map { day to it.slot } }
        for ((day, slot) in meals.reversed()) alice.plan.changes.remove(week, day, slot)
        return stew
    }

    @Test
    fun aBoughtItemUsedUpIsInTheStockWithoutItsTickOrNotAtAll() {
        boughtAndNoLongerNeeded()
        val before = alice.shopping.view.get(week)
        assertEquals(listOf("i$beef"), before.noLongerNeeded.map { it.key }, "the beef was bought and no meal needs it")
        val bought = assertNotNull(before.noLongerNeeded.single().boughtGrams)
        val pantry = alice.stock.pantry()

        // What was bought goes into the stock; taking out the tick is refused.
        var stocked = false
        writes.refuse = { sql ->
            if (sql.startsWith("INSERT OR IGNORE INTO stock")) stocked = true
            sql.startsWith("DELETE FROM shoppingCheck")
        }
        assertFailsWith<DatabaseBusyException> { alice.shopping.ticking.useUp(week, ShoppingRowKey("i$beef")) }
        writes.refuse = { false }

        assertTrue(stocked, "the stock was written before the tick was refused")
        assertEquals(before, alice.shopping.view.get(week), "the beef is still bought and in the group, and nothing else changed")
        assertEquals(pantry, alice.stock.pantry(), "nothing of it is in the stock")
        val used = alice.shopping.ticking.useUp(week, ShoppingRowKey("i$beef"))
        assertEquals(emptyList(), used.noLongerNeeded, "the same use-up goes through once nothing refuses it")
        assertEquals(bought, alice.stock.pantry().onHandGrams[beef], "and stocks what was bought")
    }

    @Test
    fun aBoughtItemTheMealsNeedAgainByTheTimeItIsUsedUpIsNotUsedUp() {
        val stew = boughtAndNoLongerNeeded()
        assertEquals(listOf("i$beef"), alice.shopping.view.get(week).noLongerNeeded.map { it.key }, "the beef was bought and no meal needs it")
        val pantry = alice.stock.pantry()

        // Another request plans the stew again right before the use-up begins its transaction.
        meddling.once(at = { it == Interleaving.BEGIN }) { alice.plan.changes.choose(week, 0, MealSlot.DINNER, stew) }
        assertFailsWith<ConflictException> { alice.shopping.ticking.useUp(week, ShoppingRowKey("i$beef")) }
        assertTrue(meddling.ran, "the stew was planned again during the use-up")

        val after = alice.shopping.view.get(week)
        assertEquals(emptyList(), after.noLongerNeeded, "the meals need the beef again")
        assertTrue(after.items.single { it.key == "i$beef" }.checked, "it is a row of the list, ticked as bought")
        assertEquals(pantry, alice.stock.pantry(), "nothing of it is in the stock")
    }

    @Test
    fun usingUpABoughtItemWorksOutNoAdviceWhileItHoldsTheWriteTurn() {
        // A rice bowl stays planned, so the list advises buying ahead for next week too.
        val rice = alice.ingredients.create(IngredientInput("Rice")).id
        val bowl = alice.recipes.edits.create(RecipeInput("Rice bowl", 1, "200 | g | Rice", "Cook.", mealSlots = listOf(MealSlot.DINNER))).summary.id
        val stew = alice.recipes.edits.create(RecipeInput("Beef stew", 1, "400 | g | Beef", "Cook.", mealSlots = listOf(MealSlot.DINNER))).summary.id
        alice.plan.changes.choose(week, 0, MealSlot.DINNER, stew)
        alice.plan.changes.choose(week, 1, MealSlot.DINNER, bowl)
        alice.shopping.ticking.setChecked(week, ShoppingCheck("i$beef", true))
        alice.plan.changes.remove(week, 0, MealSlot.DINNER)
        val before = alice.shopping.view.get(week)
        assertEquals(listOf("i$beef"), before.noLongerNeeded.map { it.key }, "the beef was bought and no meal needs it")
        assertTrue(before.items.any { it.key == "i$rice" }, "the rice bowl is still planned")

        // What the list reads for its advice only: all it reads, less what it reads for its rows.
        val listed = queries.of { alice.shopping.view.get(week) }.mapTo(HashSet()) { it.sql }
        val rows = queries.of { alice.shopping.view.neededRow(LocalDate.parse(week), ShoppingKey.Ingredient(rice)) }.mapTo(HashSet()) { it.sql }
        val adviceOnly = listed - rows
        assertTrue(adviceOnly.isNotEmpty(), "the advice reads something the rows do not")

        val inTurn = queries.of { alice.shopping.ticking.useUp(week, ShoppingRowKey("i$beef")) }.filter { it.inTransaction }.map { it.sql }
        assertTrue(inTurn.isNotEmpty(), "the use-up reads in its transaction")
        assertEquals(emptyList(), inTurn.filter { it in adviceOnly }, "none of it is the advice's")
        assertEquals(emptyList(), alice.shopping.view.get(week).noLongerNeeded, "and the beef is used up")
    }

    @Test
    fun aRowTickedWhileAnIngredientLinksItsTextIsNotLeftBoughtAndNoLongerNeeded() {
        val salad = alice.recipes.edits.create(RecipeInput("Basil salad", 1, "20 | g | basil", "Mix.", mealSlots = listOf(MealSlot.DINNER))).summary.id
        alice.plan.changes.choose(week, 0, MealSlot.DINNER, salad)
        val key = alice.shopping.view.get(week).items.single().key
        assertEquals("t:basil", key, "no ingredient is linked to the basil yet")

        // Another request makes the ingredient Basil, which links the row's text, right before the tick is stored.
        meddling.once(at = { it == Interleaving.BEGIN }) { alice.ingredients.create(IngredientInput("Basil")) }
        alice.shopping.ticking.setChecked(week, ShoppingCheck(key, true))
        assertTrue(meddling.ran, "the basil was linked while the row was ticked")

        val after = alice.shopping.view.get(week)
        val basil = alice.ingredients.list().single { it.name == "Basil" }.id
        assertEquals(listOf("i$basil"), after.items.map { it.key }, "the meals need the ingredient Basil now")
        assertEquals(emptyList(), after.noLongerNeeded.map { it.key }, "the tick of the text's row is not listed as bought and no longer needed")
    }
}
