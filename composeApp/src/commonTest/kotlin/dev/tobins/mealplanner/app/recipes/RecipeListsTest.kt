package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.RecipeKind
import dev.tobins.mealplanner.api.RecipeNutrition
import dev.tobins.mealplanner.api.RecipeSource
import dev.tobins.mealplanner.api.RecipeSummary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RecipeListsTest {
    private fun recipe(
        id: Long,
        title: String,
        inRotation: Boolean = true,
        kind: RecipeKind = RecipeKind.MEAL,
        source: RecipeSource = RecipeSource.COOKING_SITE,
        section: String = "Dinner",
        tags: List<String> = emptyList(),
        slots: List<MealSlot> = emptyList(),
        uncounted: List<String>? = null,
    ) = RecipeSummary(
        id, title, section, tags, 2, source, kind, plannable = true,
        nutrition = uncounted?.let { RecipeNutrition(Nutrition(500.0, 30.0, 20.0, 5.0, 50.0, 6.0, 8.0, 600.0), complete = it.isEmpty(), approximate = false, uncounted = it) },
        inRotation = inRotation,
        mealSlots = slots,
    )

    private val mine = listOf(
        recipe(1, "Oats", inRotation = true, section = "Breakfast", tags = listOf("quick")),
        recipe(2, "Stew", inRotation = true),
        recipe(3, "Tuna salad", inRotation = false),
        recipe(4, "Peanut sauce", inRotation = true, kind = RecipeKind.COMPONENT, source = RecipeSource.MANUAL),
        recipe(5, "Draft", inRotation = false, kind = RecipeKind.COMPONENT),
    )

    @Test
    fun theSearchMatchesTheTitleOrATag() {
        assertEquals(listOf(1L), mineShown(mine, MineFilter.ALL, " QUICK ").map { it.id })
        assertEquals(listOf(3L), mineShown(mine, MineFilter.ALL, "tuna").map { it.id })
        assertEquals(listOf(1L, 2L, 3L), mineShown(mine, MineFilter.MEALS, "").map { it.id })
    }

    @Test
    fun theBankIsFilteredBySection() {
        val bank = listOf(
            recipe(10, "Pancakes", section = "Breakfast", tags = listOf("quick")),
            recipe(11, "Miso aubergine", section = "Dinner"),
            recipe(12, "Soba salad", section = "Lunch"),
            recipe(13, "Harissa stew", section = "Dinner", tags = listOf("spicy")),
            recipe(14, "Unsorted", section = ""),
        )
        assertEquals(listOf("Breakfast", "Dinner", "Lunch"), bankSections(bank))
        assertEquals(listOf(11L, 13L), bankShown(bank, "Dinner").map { it.id })
        assertEquals(5, bankShown(bank, null).size)
        // The tab's search (issue 581) within the section chosen, or over every section.
        assertEquals(listOf(13L), bankShown(bank, "Dinner", "spicy").map { it.id })
        assertEquals(listOf(10L), bankShown(bank, null, "pancakes").map { it.id })
        assertEquals(emptyList(), bankShown(bank, "Lunch", "spicy"))
    }

    @Test
    fun theSegmentsAreEquallyWideWhileEveryLabelFitsElseTheLongOneTakesRoomFromTheShortOnes() {
        assertEquals(listOf(100, 100, 100), segmentWidths(300, least = listOf(40, 50, 30), most = listOf(80, 90, 60)))
        // "Mijn recepten · 7" does not fit a third, all three fit side by side: each its width, the rest shared.
        assertEquals(listOf(82, 152, 66), segmentWidths(300, least = listOf(40, 95, 35), most = listOf(80, 150, 64)))
        // Not side by side: each at least its longest word, the rest to those that want more.
        assertEquals(listOf(60, 140, 50), segmentWidths(250, least = listOf(40, 100, 35), most = listOf(80, 180, 65)))
        // Not even the longest words fit: in their measure, filling the room.
        assertEquals(listOf(25, 50, 25), segmentWidths(100, least = listOf(40, 80, 40), most = listOf(80, 160, 80)))
        assertEquals(emptyList(), segmentWidths(100, emptyList(), emptyList()))
    }

    @Test
    fun removingFromMyRecipesLeavesOutThoseMadeOrChangedInTheAppAndCountsThem() {
        val selected = listOf(
            recipe(1, "From the site"),
            recipe(2, "Written here", source = RecipeSource.MANUAL),
            recipe(3, "Generated", source = RecipeSource.GENERATED),
            recipe(4, "Also from the site"),
            recipe(5, "From the site, changed in the app").copy(edited = true),
        )
        assertEquals(Removal(listOf(1L, 4L), kept = 3), removalOf(selected))
        // Only recipes made in the app: nothing is sent at all.
        assertEquals(Removal(emptyList(), 1), removalOf(selected.filter { it.id == 2L }))
        assertTrue(selected[0].hasBank())
        assertFalse(selected[1].hasBank())
        assertFalse(selected[4].hasBank(), "changed in the app (issue 342), the next sync would undo it")
    }

    @Test
    fun theIngredientsStillToLinkAreCountedOverTheAddedRecipes() {
        val added = listOf(
            recipe(1, "Complete", uncounted = emptyList()),
            recipe(2, "Two to link", uncounted = listOf("harissa", "preserved lemon")),
            recipe(3, "No numbers at all"),
            recipe(4, "One to link", uncounted = listOf("miso")),
        )
        assertEquals(3, unlinkedIngredients(added))
        assertEquals(0, unlinkedIngredients(added.take(1)))
    }

    @Test
    fun anUpdatedRecipeReplacesItsRowInPlace() {
        val changed = mine[2].copy(inRotation = true)
        val after = mine.replacing(changed)
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), after.map { it.id })
        assertTrue(after[2].inRotation)
        assertEquals(mine[0], after[0])
    }

    @Test
    fun aSelectionKeepsItsTicksAndKnowsWhenItIsOn() {
        val selection = Selection()
        assertFalse(selection.selecting)
        selection.start(first = 3)
        assertTrue(selection.selecting && selection.contains(3))
        selection.toggle(4)
        selection.toggle(3)
        assertEquals(setOf(4L), selection.ids)
        // Taking off the last tick ends selecting: there is nothing left to act on.
        selection.toggle(4)
        assertFalse(selection.selecting)
        // One started with nothing ticked is selecting, though.
        selection.start()
        assertTrue(selection.selecting)
        selection.selectAll(listOf(1, 2, 3))
        assertEquals(setOf(1L, 2L, 3L), selection.ids)
        selection.stop()
        assertFalse(selection.selecting)
        // A tick while not selecting changes nothing.
        selection.toggle(9)
        assertFalse(selection.contains(9))
    }
}
