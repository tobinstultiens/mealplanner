package dev.tobins.mealplanner.app.ingredients

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.Pantry
import dev.tobins.mealplanner.app.ScreenMemory
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.failureSentence
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the pantry loads, sends and shows while that runs or fails, without drawing it. */
@OptIn(ExperimentalCoroutinesApi::class)
class PantryStateTest {
    private fun ingredient(id: Long, name: String) = Ingredient(id, name, null, null, null, null, null, false)

    private val rice = ingredient(1, "Rice")
    private val salt = ingredient(2, "Salt")

    /** A server that answers after 100 ms: the pantry holds what was marked, and each call is remembered by its name. */
    private class FakeServer(val catalogue: List<Ingredient>) : PantryServer {
        val asked = mutableListOf<String>()
        val failing = mutableMapOf<String, Exception>()
            /** The calls, by name, that are made but answered after the client's limit, which fails them as it does on every platform. */
            val tooLate = mutableSetOf<String>()
        var staples = emptyList<Ingredient>()
        var onHand = emptyList<Ingredient>()

        private suspend fun <T> call(name: String, answer: () -> T): T {
            asked += name
            delay(100)
            failing[name]?.let { throw it }
            return answer().also { if (name in tooLate) throw HttpRequestTimeoutException("http://server/$name", 30_000) }
        }

        private fun current() = Pantry(staples, onHand)

        private fun marked(list: List<Ingredient>, id: Long, on: Boolean) =
            list.filter { it.id != id } + listOfNotNull(catalogue.firstOrNull { it.id == id }.takeIf { on })

        override suspend fun ingredients() = call("ingredients") { catalogue }
        override suspend fun pantry() = call("pantry") { current() }
        override suspend fun setStaple(ingredientId: Long, staple: Boolean) = call("setStaple $ingredientId $staple") {
            staples = marked(staples, ingredientId, staple)
            current()
        }
        override suspend fun setOnHand(ingredientId: Long, onHand: Boolean) = call("setOnHand $ingredientId $onHand") {
            this.onHand = marked(this.onHand, ingredientId, onHand)
            current()
        }
    }

    private class Screen(val state: PantryState, val said: MutableList<String>, val memory: ScreenMemory)

    private fun TestScope.screen(server: FakeServer, memory: ScreenMemory = ScreenMemory()): Screen {
        val said = mutableListOf<String>()
        return Screen(PantryState(server, this, memory) { said += it }, said, memory)
    }

    private val Screen.pantry get() = (state.state as Load.Ready).value.second

    @Test
    fun loadingAsksForTheIngredientsThenThePantryAndShowsBoth() = runTest {
        val server = FakeServer(listOf(rice, salt)).apply { staples = listOf(salt) }
        val screen = screen(server)
        assertEquals(Load.Loading, screen.state.state)

        screen.state.refresh()

        assertEquals(listOf("ingredients", "pantry"), server.asked)
        assertEquals(listOf(rice, salt) to Pantry(listOf(salt), emptyList()), (screen.state.state as Load.Ready).value)
        assertFalse(screen.state.loaded.refreshFailed)
    }

    @Test
    fun aScreenThatComesBackStartsFromWhatWasLoadedAndRefreshesBehindIt() = runTest {
        val memory = ScreenMemory()
        screen(FakeServer(listOf(rice)), memory).state.refresh()

        val server = FakeServer(listOf(rice, salt))
        val again = screen(server, memory)
        assertEquals(listOf(rice), (again.state.state as Load.Ready).value.first, "what was kept is shown at once")

        again.state.refresh()
        assertEquals(listOf(rice, salt), (again.state.state as Load.Ready).value.first)
    }

    @Test
    fun aLoadThatFailsShowsWhyWhenNothingWasShownAndKeepsWhatWasShownOtherwise() = runTest {
        val server = FakeServer(listOf(rice))
        val screen = screen(server)
        server.failing["pantry"] = AppError("The server is busy.")
        screen.state.refresh()
        assertEquals(Load.Failed("The server is busy."), screen.state.state)

        server.failing.clear()
        screen.state.refresh()
        server.failing["pantry"] = AppError("The server is busy.")
        screen.state.refresh()
        assertTrue(screen.state.state is Load.Ready, "a failed refresh keeps the pantry")
        assertTrue(screen.state.loaded.refreshFailed, "and says it may be out of date")
    }

    @Test
    fun aTapOnAStapleIsSentAndItsAnswerIsTheShownPantry() = runTest {
        val server = FakeServer(listOf(rice, salt))
        val screen = screen(server)
        screen.state.refresh()
        server.asked.clear()

        screen.state.setStaple(2, true)
        advanceUntilIdle()

        assertEquals(listOf("setStaple 2 true"), server.asked)
        assertEquals(listOf(salt), screen.pantry.staples)
        assertEquals(listOf(rice, salt), (screen.state.state as Load.Ready).value.first, "the ingredients stay")

        screen.state.setStaple(2, false)
        advanceUntilIdle()
        assertEquals(emptyList(), screen.pantry.staples)
    }

    @Test
    fun aTapOnOnHandIsSentAndItsAnswerIsTheShownPantry() = runTest {
        val server = FakeServer(listOf(rice, salt))
        val screen = screen(server)
        screen.state.refresh()

        screen.state.setOnHand(1, true)
        advanceUntilIdle()

        assertEquals("setOnHand 1 true", server.asked.last())
        assertEquals(listOf(rice), screen.pantry.onHand)
        assertEquals(emptyList(), screen.said)
    }

    @Test
    fun aFailedChangeKeepsThePantryAsItWasAndSaysWhy() = runTest {
        val server = FakeServer(listOf(rice, salt))
        val screen = screen(server)
        screen.state.refresh()
        server.failing["setStaple 1 true"] = AppError("Could not reach the server.")

        screen.state.setStaple(1, true)
        advanceUntilIdle()

        assertEquals(emptyList(), screen.pantry.staples)
        assertEquals(listOf(failureSentence(Load.Failed("Could not reach the server."))), screen.said)
    }

    @Test
    fun aTapBeforeAnythingIsShownSendsNothing() = runTest {
        val server = FakeServer(listOf(rice))
        val screen = screen(server)

        screen.state.setStaple(1, true)
        advanceUntilIdle()

        assertEquals(emptyList(), server.asked)
    }

    @Test
    fun retryingCountsUpTheLoadsTheScreenIsKeyedBy() = runTest {
        val screen = screen(FakeServer(emptyList()))
        assertEquals(0, screen.state.reloads)
        screen.state.reload()
        assertEquals(1, screen.state.reloads)
    }

    @Test
    fun aMarkingTheServerMadeWithoutAnAnswerInTimeIsNotSaidToHaveFailedAndThePantryIsAskedForAgain() = runTest {
        val server = FakeServer(listOf(rice, salt))
        val screen = screen(server)
        screen.state.refresh()
        server.asked.clear()
        // The server marks it, but answers after the app's 30 seconds (issue 437).
        server.tooLate += "setOnHand 1 true"

        screen.state.setOnHand(1, true)
        advanceUntilIdle()

        assertEquals(listOf("setOnHand 1 true", "ingredients", "pantry", "ingredients", "pantry"), server.asked)
        assertEquals(listOf(rice), screen.pantry.onHand, "the pantry as the server has it")
        assertEquals(listOf("No answer from the server. This page shows what is saved now."), screen.said)
    }
}
