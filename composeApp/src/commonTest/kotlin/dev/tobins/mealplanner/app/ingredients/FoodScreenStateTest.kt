package dev.tobins.mealplanner.app.ingredients

import dev.tobins.mealplanner.api.Food
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.app.recipes.Found
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.failureSentence
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the food screen loads, sends and shows while that runs or fails, without drawing it. */
@OptIn(ExperimentalCoroutinesApi::class)
class FoodScreenStateTest {
    private fun food(code: Int, en: String) = Food(code, en, en, null, "g", FoodBasis.PER_100_G, Nutrition(100.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0))

    private val rice = Ingredient(1, "Rice", food(1, "Rice"), null, null, null, null, false)
    private val oats = food(5, "Oats")

    /** A server that answers after 100 ms with what it holds and remembers each call by its name. */
    private class FakeServer(var catalogue: List<Ingredient>) : FoodScreenServer {
        val asked = mutableListOf<String>()
        val failing = mutableMapOf<String, Exception>()
        val made = mutableListOf<IngredientInput>()

        private suspend fun <T> call(name: String, answer: () -> T): T {
            asked += name
            delay(100)
            failing[name]?.let { throw it }
            return answer()
        }

        override suspend fun ingredients() = call("ingredients") { catalogue }
        override suspend fun createIngredient(input: IngredientInput) = call("createIngredient") {
            made += input
            Ingredient(50L + made.size, input.name, null, null, null, null, null, false)
        }
    }

    private class Screen(val state: FoodScreenState, val said: MutableList<String>)

    private fun TestScope.screen(server: FakeServer): Screen {
        val said = mutableListOf<String>()
        return Screen(FoodScreenState(server, this) { said += it }, said)
    }

    @Test
    fun theIngredientsLoadAndTheScreenIsShownTheirList() = runTest {
        val server = FakeServer(listOf(rice))
        val screen = screen(server)
        assertEquals(Load.Loading, screen.state.catalogue)
        assertEquals(null, screen.state.ingredients)

        screen.state.load()

        assertEquals(listOf("ingredients"), server.asked)
        assertEquals(listOf(rice), screen.state.ingredients)
    }

    @Test
    fun aFailedLoadSaysWhyAndRetryingLoadsAgain() = runTest {
        val server = FakeServer(listOf(rice))
        val screen = screen(server)
        server.failing["ingredients"] = AppError("The server is busy.")

        screen.state.load()
        assertEquals(Load.Failed("The server is busy."), screen.state.catalogue)

        server.failing.clear()
        screen.state.reload()
        assertEquals(1, screen.state.reloads)
        screen.state.load()
        assertEquals(listOf(rice), screen.state.ingredients)
    }

    @Test
    fun anIngredientOfTheAccountIsPickedAtOnceWithoutAskingTheServer() = runTest {
        val server = FakeServer(listOf(rice))
        val screen = screen(server)
        screen.state.load()
        server.asked.clear()
        val picked = mutableListOf<Ingredient>()

        screen.state.pick(Found.Mine(rice), picked::add)

        assertEquals(listOf(rice), picked)
        assertEquals(emptyList(), server.asked)
        assertFalse(screen.state.busy)
    }

    @Test
    fun aNewFoodBecomesAnIngredientNamedAsTheEditorNamesItAndIsPicked() = runTest {
        val server = FakeServer(listOf(rice, Ingredient(2, "Oats", null, null, null, null, null, false)))
        val screen = screen(server)
        screen.state.load()
        val picked = mutableListOf<Ingredient>()

        screen.state.pick(Found.NewFood(oats), picked::add)
        runCurrent()
        assertTrue(screen.state.busy, "while the server makes it, the screen waits")
        advanceUntilIdle()

        assertEquals(listOf(IngredientInput("Oats (NEVO)", nevoCode = 5)), server.made)
        assertEquals(listOf("Oats (NEVO)"), picked.map { it.name })
        assertEquals(listOf("Rice", "Oats", "Oats (NEVO)"), screen.state.ingredients?.map { it.name }, "it is in the catalogue too")
        assertFalse(screen.state.busy)
    }

    @Test
    fun aFoodThatCouldNotBeMadeIsSaidAndNothingIsPicked() = runTest {
        val server = FakeServer(listOf(rice))
        val screen = screen(server)
        screen.state.load()
        server.failing["createIngredient"] = AppError("Could not reach the server.")
        val picked = mutableListOf<Ingredient>()

        screen.state.pick(Found.NewFood(oats), picked::add)
        advanceUntilIdle()

        assertEquals(emptyList(), picked)
        assertEquals(listOf(rice), screen.state.ingredients, "the catalogue is as it was")
        assertEquals(listOf(failureSentence(Load.Failed("Could not reach the server."), CommonMsg.EDITOR_ADD_FAILED)), screen.said)
        assertFalse(screen.state.busy)
    }

    @Test
    fun aSecondPickWhileOneIsMadeIsIgnored() = runTest {
        val server = FakeServer(listOf(rice))
        val screen = screen(server)
        screen.state.load()
        val picked = mutableListOf<Ingredient>()

        screen.state.pick(Found.NewFood(oats), picked::add)
        runCurrent()
        screen.state.pick(Found.NewFood(food(6, "Rye")), picked::add)
        screen.state.pick(Found.Mine(rice), picked::add)
        advanceUntilIdle()

        assertEquals(1, server.made.size)
        assertEquals(listOf("Oats"), picked.map { it.name })
    }

    @Test
    fun aProductMadeInItsFormJoinsTheCatalogue() = runTest {
        val screen = screen(FakeServer(listOf(rice)))
        screen.state.load()
        val made = Ingredient(9, "Bar", null, null, null, null, null, false)

        screen.state.adopt(made)

        assertEquals(listOf(rice, made), screen.state.ingredients)
    }

    @Test
    fun sendingHandsOnTheAnswerAndKeepsTheScreenBusyAsItIsLeft() = runTest {
        val screen = screen(FakeServer(listOf(rice)))
        val done = mutableListOf<String>()

        screen.state.send(IngredientsMsg.FOOD_SAVE_FAILED, { delay(100); "week" }, done::add)
        runCurrent()
        assertTrue(screen.state.busy)
        advanceUntilIdle()

        assertEquals(listOf("week"), done)
        assertTrue(screen.state.busy, "it stays up, as the screen closes")
        assertEquals(emptyList(), screen.said)
    }

    @Test
    fun aFailedSendIsSaidInTheCallersWordsAndTheScreenCanSendAgain() = runTest {
        val screen = screen(FakeServer(listOf(rice)))
        val done = mutableListOf<String>()

        screen.state.send(IngredientsMsg.FOOD_REMOVE_FAILED, { throw AppError("It is eaten.") }, done::add)
        advanceUntilIdle()

        assertEquals(emptyList(), done)
        assertEquals(listOf(failureSentence(Load.Failed("It is eaten."), IngredientsMsg.FOOD_REMOVE_FAILED)), screen.said)
        assertFalse(screen.state.busy)

        screen.state.send(IngredientsMsg.FOOD_REMOVE_FAILED, { "again" }, done::add)
        advanceUntilIdle()
        assertEquals(listOf("again"), done)
    }

    @Test
    fun aSecondSendWhileOneRunsIsIgnored() = runTest {
        val screen = screen(FakeServer(listOf(rice)))
        val sent = mutableListOf<String>()

        screen.state.send(IngredientsMsg.FOOD_SAVE_FAILED, { delay(100); sent += "first" }, {})
        runCurrent()
        screen.state.send(IngredientsMsg.FOOD_SAVE_FAILED, { sent += "second" }, {})
        advanceUntilIdle()

        assertEquals(listOf("first"), sent)
    }

    @Test
    fun aSendWithoutAnAnswerInTimeSaysItMayHaveBeenSavedAndTheScreenStays() = runTest {
        val screen = screen(FakeServer(listOf(rice)))
        val done = mutableListOf<String>()

        screen.state.send(IngredientsMsg.FOOD_SAVE_FAILED, { throw HttpRequestTimeoutException("http://server/api/plans", 30_000) }, done::add)
        advanceUntilIdle()

        assertEquals(emptyList(), done)
        assertEquals(listOf("No answer from the server. It may have been saved all the same."), screen.said)
        assertFalse(screen.state.busy)
    }
}
