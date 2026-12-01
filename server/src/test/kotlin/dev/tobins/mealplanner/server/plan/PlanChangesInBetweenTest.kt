package dev.tobins.mealplanner.server.plan

import dev.tobins.mealplanner.api.ActivityLevel
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.MealSlot.DINNER
import dev.tobins.mealplanner.api.MealSlot.LUNCH
import dev.tobins.mealplanner.api.MealStatus
import dev.tobins.mealplanner.api.PrepInput
import dev.tobins.mealplanner.api.PrepSlot
import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.api.RecipeKeeps
import dev.tobins.mealplanner.api.Sex
import dev.tobins.mealplanner.api.SpareMove
import dev.tobins.mealplanner.server.Interleaving
import dev.tobins.mealplanner.server.NotFoundException
import dev.tobins.mealplanner.server.RefusingWrites
import dev.tobins.mealplanner.server.UserScope
import dev.tobins.mealplanner.server.accounts.AccountStore
import dev.tobins.mealplanner.server.accounts.Identity
import dev.tobins.mealplanner.server.accounts.Logins
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.ingredients.FoodStore
import dev.tobins.mealplanner.server.ingredients.NevoFoods
import dev.tobins.mealplanner.server.openDatabase
import dev.tobins.mealplanner.server.prices.PriceScope
import java.time.LocalDate
import kotlin.io.path.createTempDirectory
import kotlin.io.path.createTempFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * What the plan answers and stores when another request changes it in between (issue 424): a read of several things gives
 * the answer of one moment, before the change or after it, and a change checks what it changes in the transaction that
 * writes it. [Interleaving] lets the other request in at the moment a test picks.
 */
class PlanChangesInBetweenTest {
    private val nevo = listOf(
        "\"NEVO-versie/NEVO-version\"|\"Voedingsmiddelgroep\"|\"Food group\"|\"NEVO-code\"|\"Voedingsmiddelnaam/Dutch food name\"|\"Engelse naam/Food name\"|\"Synoniem\"|\"Hoeveelheid/Quantity\"|\"ENERCC (kcal)\"|\"PROT (g)\"|\"FAT (g)\"|\"FASAT (g)\"|\"CHO (g)\"|\"SUGAR (g)\"|\"FIBT (g)\"|\"NA (mg)\"",
        "NEVO-Online 2025 9.0|Vlees|Meat|9201|Kip|Chicken||per 100g|150|20|4|1|0|0|0|50",
        "NEVO-Online 2025 9.0|Graan|Cereals|9202|Rijst|Rice||per 100g|350|7|1|0|78|0|2|5",
    ).joinToString("\r\n")

    /** Monday 16 to Sunday 22 November 2026, which is today's week. */
    private val week = "2026-11-16"
    private val writes = RefusingWrites(openDatabase("jdbc:sqlite::memory:").first)
    private val meddling = Interleaving(writes)
    private val db = Database(meddling)
    private val foods = NevoFoods(FoodStore(db)).also { it.importNevo(createTempFile("nevo", ".csv").toFile().apply { writeText(nevo) }) }
    private val priceScope = PriceScope(db, emptyList(), null, foods)
    private val alice = UserScope(
        Logins(AccountStore(db)).resolve(Identity("alice", "alice")).id, db, foods, priceScope.offers, priceScope.prices, null,
        createTempDirectory("pictures").toFile(), today = { LocalDate.parse(week) },
    )

    init {
        alice.profiles.save(Profile(80.0, 180.0, 30, Sex.MALE, ActivityLevel.LIGHT, kcalOverride = 2000))
        alice.ingredients.create(IngredientInput("Chicken", nevoCode = 9201))
        alice.ingredients.create(IngredientInput("Rice", nevoCode = 9202))
    }

    private fun recipe(title: String, servings: Int, lines: String): Long =
        alice.recipes.edits.create(RecipeInput(title, servings, lines, "Cook.", mealSlots = listOf(LUNCH, DINNER))).summary.id

    /** Six rice bowls of one serving, for the planner and the planning screen; the first's id. */
    private fun bowls(): Long = (1..6).map { recipe("Rice bowl $it", 1, "${180 + it * 10} | g | rice") }.first()

    /** Statements a request reads first: what a test lets the other request in before, or the start of its transaction. */
    private fun atBeginOr(sql: String): (String) -> Boolean = { it == Interleaving.BEGIN || it.startsWith(sql) }

    /**
     * A planned week with a salad made Tuesday and kept until Friday, whose Wednesday lunch is skipped, so that its share is
     * in the box; the batch's id.
     */
    private fun shareInTheBox(): Long {
        bowls()
        val salad = recipe("Chicken salad", 4, "1200 | g | chicken")
        alice.recipes.edits.setKeeps(salad, RecipeKeeps(days = 3))
        alice.plan.weeks.generate(week, seed = 1)
        val prep = alice.plan.prepping.create(week, PrepInput(salad, "2026-11-17", meals = listOf(PrepSlot("2026-11-17", DINNER), PrepSlot("2026-11-18", LUNCH))))
        alice.plan.eating.setStatus(week, 2, LUNCH, MealStatus.SKIPPED)
        return prep.days.flatMap { it.meals }.firstNotNullOf { it.prep }.id
    }

    @Test
    fun theSharesInTheBoxAreOfOneMomentWhenOneIsEatenElsewhereMeanwhile() {
        val id = shareInTheBox()
        val share = alice.plan.spares.spare("2026-11-18").single()

        // Another request eats it on Thursday once this one has read the batches, before it reads the weeks' meals.
        meddling.once(at = atBeginOr("SELECT planMeal.userId")) { alice.plan.spares.eatSpare(week, id, SpareMove(share.skipped, PrepSlot("2026-11-19", DINNER))) }
        val answer = alice.plan.spares.spare("2026-11-18")
        assertTrue(meddling.ran, "the share was eaten elsewhere while the box was read")

        assertEquals(alice.plan.spares.spare("2026-11-18"), answer, "the box as it is after the change: empty")
    }

    @Test
    fun thePlanningScreenIsOfOneMomentWhenTheWeekIsPlannedMeanwhile() {
        val chosen = bowls()
        alice.plan.planning.pick(week, chosen)

        // Another request plans the week with the chosen dinner ("Done") once this one has read the meals that stay.
        meddling.once(at = atBeginOr("SELECT planPick.recipeId")) { alice.plan.planning.done(week, seed = 1) }
        val answer = alice.plan.planning.get(week)
        assertTrue(meddling.ran, "the week was planned while the screen was read")

        assertEquals(alice.plan.planning.get(week), answer, "the screen as it is after the change: the dinner on a day of its own")
    }

    @Test
    fun theSuggestionsAreOfOneMomentWhenTheWeekIsPlannedMeanwhile() {
        val chosen = bowls()
        alice.plan.planning.pick(week, chosen)

        meddling.once(at = atBeginOr("SELECT planPick.recipeId")) { alice.plan.planning.done(week, seed = 1) }
        val answer = alice.plan.suggested.suggestions(week, emptySet(), count = 6)
        assertTrue(meddling.ran, "the week was planned while the suggestions were read")

        assertEquals(alice.plan.suggested.suggestions(week, emptySet(), count = 6), answer, "the suggestions as they are after the change")
    }

    /** A write in a read's snapshot could not take the lock once another write has passed it ([PlanStore.reading]). */
    @Test
    fun theReadsOfOneMomentWriteNothing() {
        shareInTheBox()
        alice.plan.planning.pick(week, alice.recipes.view.list().first { it.title == "Rice bowl 2" }.id)
        writes.refuse = { true }
        try {
            assertEquals(1, alice.plan.spares.spare("2026-11-18").size)
            assertEquals(1, alice.plan.planning.get(week).picks.size)
            assertTrue(alice.plan.suggested.suggestions(week, emptySet(), count = 6).suggestions.isNotEmpty())
            assertTrue(alice.plan.suggested.suggestions(week, emptySet(), count = 6, query = "bowl").suggestions.isNotEmpty())
        } finally {
            writes.refuse = { false }
        }
    }

    @Test
    fun aDinnerDeletedWhileItIsChosenOrHiddenIsNotFound() {
        bowls()
        for (change in listOf<(Long) -> Unit>({ alice.plan.planning.pick(week, it) }, { alice.plan.planning.hide(week, it) })) {
            val doomed = recipe("Doomed bowl", 1, "200 | g | rice")
            // Another request deletes the recipe once this one has checked it, right before its transaction begins.
            meddling.once(at = { it == Interleaving.BEGIN }) { alice.recipes.mine.delete(doomed) }
            assertFailsWith<NotFoundException> { change(doomed) }
            assertTrue(meddling.ran, "the recipe was deleted while it was chosen or hidden")
            val rows = alice.plan.planning.get(week).let { screen -> screen.picks.map { it.recipeId } + screen.notThisWeek.map { it.recipeId } }
            assertTrue(doomed !in rows, "nothing of it is stored: $rows")
        }
    }
}
