package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.RankedRecipes
import dev.tobins.mealplanner.api.RecipeOffer
import dev.tobins.mealplanner.api.RecipeOrder
import dev.tobins.mealplanner.api.RecipePick
import dev.tobins.mealplanner.api.RecipeServing
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.WeekPicks
import dev.tobins.mealplanner.app.ScreenMemory
import dev.tobins.mealplanner.app.ui.Load
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A serving of recipe [id] with the offers [offers] (store, saving), as the server's ranking gives it. */
internal fun serving(id: Long, title: String, protein: Double, fibre: Double, vararg offers: Pair<Store, Double>) = RecipeServing(
    recipeId = id,
    title = title,
    kcal = 500.0,
    proteinG = protein,
    carbsG = 40.0,
    fatG = 15.0,
    fibreG = fibre,
    nutritionComplete = true,
    costPerServing = 2.0,
    savingPerServing = offers.sumOf { it.second },
    offers = offers.map { (store, saving) -> RecipeOffer("Chicken", store, "Chicken thighs", "35% off", saving) },
)

/** What the Recipes tab loads, sends and shows while that runs or fails, without drawing it. */
@OptIn(ExperimentalCoroutinesApi::class)
class RecipesTabStateTest {
    private val chicken = serving(1, "Chicken traybake", protein = 52.0, fibre = 9.0, Store.AH to 2.4)
    private val salmon = serving(2, "Salmon and beans", protein = 38.0, fibre = 8.0, Store.JUMBO to 3.0)
    private val chilli = serving(3, "Turkey chilli", protein = 46.0, fibre = 15.0, Store.AH to 1.8)
    private val soup = serving(4, "Lentil soup", protein = 24.0, fibre = 14.0, Store.LIDL to 1.1)

    /** A server that ranks [recipes] as the real one does: by the offers of the stores asked for, in the order asked. */
    private class FakeServer(val recipes: List<RecipeServing>) : RecipesTabServer {
        val rankings = mutableListOf<Pair<RecipeOrder, Set<Store>>>()
        val calls = mutableListOf<String>()
        var picked = listOf<RecipePick>()
        var failure: Exception? = null

        override suspend fun ranked(week: String, order: RecipeOrder, stores: Set<Store>): RankedRecipes {
            rankings += order to stores
            val counted = recipes.map { r ->
                val offers = r.offers.filter { it.store in stores }
                r.copy(offers = offers, savingPerServing = offers.sumOf { it.savingPerServing ?: 0.0 })
            }
            val key: (RecipeServing) -> Double = when (order) {
                RecipeOrder.SAVING -> { r -> r.savingPerServing ?: 0.0 }
                RecipeOrder.PROTEIN -> { r -> r.proteinG ?: 0.0 }
                RecipeOrder.FIBRE -> { r -> r.fibreG ?: 0.0 }
            }
            return RankedRecipes(week, order, counted.sortedByDescending(key))
        }

        override suspend fun picks(week: String) = WeekPicks(week, picked)

        override suspend fun pick(week: String, recipeId: Long, servings: Int): WeekPicks {
            calls += "pick $recipeId x$servings"
            failure?.let { throw it }
            val recipe = recipes.first { it.recipeId == recipeId }
            picked = picked.filter { it.recipe.recipeId != recipeId } + RecipePick(100 + recipeId, servings, 0, servings, recipe)
            return WeekPicks(week, picked)
        }

        override suspend fun unpick(week: String, recipeId: Long): WeekPicks {
            calls += "unpick $recipeId"
            picked = picked.filter { it.recipe.recipeId != recipeId }
            return WeekPicks(week, picked)
        }

        override suspend fun recipes(): List<RecipeSummary> = listOf(bankRecipe(1, "Chicken traybake"), bankRecipe(2, "Salmon and beans"))
    }

    private class FakeVoice : PicksVoice {
        val said = mutableListOf<String>()

        override suspend fun say(sentence: String) {
            said += sentence
        }
    }

    private val monday = "2026-12-07"

    private fun TestScope.tab(
        server: FakeServer,
        shops: Set<Store> = setOf(Store.AH, Store.JUMBO, Store.LIDL),
        memory: ScreenMemory = ScreenMemory(),
        voice: FakeVoice = FakeVoice(),
    ) = RecipesTabState(server, this, memory, voice, monday) { shops }

    private fun RecipesTabState.titles() = (ranking as Load.Ready).value.recipes.map { it.title }

    @Test
    fun recipesAreRankedByTheBiggestSavingFirst() = runTest {
        val server = FakeServer(listOf(soup, chicken, chilli, salmon))
        val state = tab(server)

        state.refresh()

        assertEquals(listOf("Salmon and beans", "Chicken traybake", "Turkey chilli", "Lentil soup"), state.titles())
        assertEquals(listOf(RecipeOrder.SAVING to setOf(Store.AH, Store.JUMBO, Store.LIDL)), server.rankings)
    }

    @Test
    fun theOrderChangesToProteinAndToFibre() = runTest {
        val server = FakeServer(listOf(soup, chicken, chilli, salmon))
        val state = tab(server)
        state.refresh()

        state.orderBy(RecipeOrder.PROTEIN)
        state.refresh()
        assertEquals(listOf("Chicken traybake", "Turkey chilli", "Salmon and beans", "Lentil soup"), state.titles())

        state.orderBy(RecipeOrder.FIBRE)
        state.refresh()
        assertEquals(listOf("Turkey chilli", "Lentil soup", "Chicken traybake", "Salmon and beans"), state.titles())
        assertEquals(listOf(RecipeOrder.SAVING, RecipeOrder.PROTEIN, RecipeOrder.FIBRE), server.rankings.map { it.first })
    }

    @Test
    fun theOrderChosenIsKeptWhenTheTabComesBack() = runTest {
        val memory = ScreenMemory()
        val server = FakeServer(listOf(chicken))
        tab(server, memory = memory).orderBy(RecipeOrder.FIBRE)

        assertEquals(RecipeOrder.FIBRE, tab(server, memory = memory).order)
    }

    @Test
    fun aStoreSwitchedOffTakesItsOffersOutOfTheRanking() = runTest {
        val server = FakeServer(listOf(chicken, salmon, soup))
        val state = tab(server)

        state.toggle(Store.JUMBO)
        state.refresh()

        assertEquals(setOf(Store.AH, Store.LIDL), server.rankings.single().second)
        assertEquals(listOf("Chicken traybake", "Lentil soup", "Salmon and beans"), state.titles())
        assertEquals(listOf(StoreChoice(Store.AH, true), StoreChoice(Store.JUMBO, false), StoreChoice(Store.LIDL, true)), state.chips)

        state.toggle(Store.JUMBO)
        assertEquals(setOf(Store.AH, Store.JUMBO, Store.LIDL), state.selected)
    }

    @Test
    fun aStoreTheAccountDoesNotShopAtHasNoChip() = runTest {
        val state = tab(FakeServer(listOf(chicken)), shops = setOf(Store.AH, Store.LIDL))

        assertEquals(listOf(Store.AH, Store.LIDL), state.chips.map { it.store })
    }

    @Test
    fun withEveryStoreSwitchedOffTheRankingIsNotAskedFor() = runTest {
        val server = FakeServer(listOf(chicken))
        val state = tab(server, shops = setOf(Store.AH))

        state.toggle(Store.AH)
        state.refresh()

        assertEquals(emptySet(), state.selected)
        assertEquals(emptyList(), server.rankings)
    }

    @Test
    fun pickingARecipeCountsItAndTakingItBackUncountsIt() = runTest {
        val server = FakeServer(listOf(chicken, salmon))
        val state = tab(server)
        state.refresh()
        assertEquals(0, state.pickedCount)

        state.togglePick(chicken)
        advanceUntilIdle()
        assertTrue(state.isPicked(chicken))
        assertEquals(1, state.pickedCount)

        state.togglePick(salmon)
        advanceUntilIdle()
        assertEquals(2, state.pickedCount)

        state.togglePick(chicken)
        advanceUntilIdle()
        assertTrue(!state.isPicked(chicken) && state.isPicked(salmon))
        assertEquals(1, state.pickedCount)
        // A pick is for the servings the recipe makes (2, as the fake says), so that the shopping list holds a whole recipe.
        assertEquals(listOf("pick 1 x2", "pick 2 x2", "unpick 1"), server.calls)
    }

    @Test
    fun theWeeksPicksAreLoadedWithTheRanking() = runTest {
        val server = FakeServer(listOf(chicken, salmon)).apply { picked = listOf(RecipePick(7, 2, 0, 2, salmon)) }
        val state = tab(server)

        state.refresh()

        assertEquals(1, state.pickedCount)
        assertTrue(state.isPicked(salmon))
    }

    @Test
    fun aFailedPickIsSaidAndNothingIsCounted() = runTest {
        val server = FakeServer(listOf(chicken)).apply { failure = IOException("Unable to resolve host") }
        val voice = FakeVoice()
        val state = tab(server, voice = voice)

        state.togglePick(chicken)
        advanceUntilIdle()

        assertEquals(0, state.pickedCount)
        assertEquals(1, voice.said.size)
        assertTrue(voice.said.single().startsWith("Could not change the pick"))
        // Free again: the recipe can be tapped once more.
        assertTrue(!state.isBusy(chicken))
    }
}
