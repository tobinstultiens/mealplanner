package dev.tobins.mealplanner.app.plan

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.ui.Load
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals

/** What the ingredient picker loads and shows while that runs or fails, without drawing it. */
class IngredientPickerStateTest {
    private val rice = Ingredient(1, "Rice", null, null, null, null, null, isStaple = false)

    private class FakeServer(val answer: () -> List<Ingredient>) : IngredientPickerServer {
        var asked = 0
        override suspend fun ingredients(): List<Ingredient> {
            asked++
            delay(100)
            return answer()
        }
    }

    @Test
    fun theCatalogueIsLoadedAndShown() = runTest {
        val server = FakeServer { listOf(rice) }
        val state = IngredientPickerState(server)
        assertEquals(Load.Loading, state.catalogue)

        state.loadCatalogue()

        assertEquals(Load.Ready(listOf(rice)), state.catalogue)
        assertEquals(1, server.asked)
    }

    @Test
    fun aRefusedLoadIsShownWithTheServersOwnWords() = runTest {
        val state = IngredientPickerState(FakeServer { throw AppError("Sign in again.") })

        state.loadCatalogue()

        assertEquals(Load.Failed("Sign in again."), state.catalogue)
    }

    @Test
    fun aLoadThatCannotReachTheServerIsShownAsATechnicalFailure() = runTest {
        val state = IngredientPickerState(FakeServer { throw IOException("Unable to resolve host") })

        state.loadCatalogue()

        val failed = state.catalogue as Load.Failed
        assertEquals(true, failed.technical)
    }
}
