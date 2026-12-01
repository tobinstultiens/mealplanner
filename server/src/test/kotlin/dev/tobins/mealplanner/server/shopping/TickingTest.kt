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
 * needs the item again, keeps it a row of the list (issue 398).
 */
class TickingTest {
    private val week = "2026-11-16"
    private val meddling = Interleaving(openDatabase("jdbc:sqlite::memory:").first)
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
}
