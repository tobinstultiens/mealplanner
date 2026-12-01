package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.app.ScreenMemory
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What a screen that only offers the bank knows of it, without drawing it. */
class BankOfferedStateTest {
    private val soup = bankRecipe(1, "Soup")
    private val stew = bankRecipe(2, "Stew")

    private class FakeServer(var bank: List<RecipeSummary>?) : FakeCookingSite(), RecipeBankServer {
        override suspend fun recipeBank() = call("bank") { bank }
        override suspend fun setRecipeAdded(id: Long, added: Boolean) = error("not asked")
        override suspend fun setRecipesAdded(ids: List<Long>, added: Boolean) = error("not asked")
    }

    @Test
    fun theBankIsUnknownUntilFetchedAndThenOffered() = runTest {
        val state = BankOfferedState(FakeServer(listOf(soup, stew)), ScreenMemory())
        assertNull(state.offered)

        state.fetch()

        assertEquals(listOf(soup, stew), state.offered)
    }

    @Test
    fun whatWasFetchedIsKeptForTheBankScreenAndAFailedFetchKeepsIt() = runTest {
        val memory = ScreenMemory()
        val server = FakeServer(listOf(soup))
        val state = BankOfferedState(server, memory)
        state.fetch()
        server.failing["bank"] = IOException("Unable to resolve host")
        state.fetch()

        assertEquals(listOf(soup), state.offered)
        assertEquals(listOf(soup), BankOfferedState(server, memory).offered, "another screen starts from it")
    }

    @Test
    fun aServerFromBeforeTheBankOffersNone() = runTest {
        val state = BankOfferedState(FakeServer(null), ScreenMemory())
        state.fetch()
        assertNull(state.offered)
    }
}
