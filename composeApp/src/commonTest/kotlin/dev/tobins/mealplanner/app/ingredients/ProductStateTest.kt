package dev.tobins.mealplanner.app.ingredients

import androidx.compose.runtime.saveable.SaverScope
import dev.tobins.mealplanner.api.FoundProduct
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.ProductHit
import dev.tobins.mealplanner.api.ProductLookup
import dev.tobins.mealplanner.api.ProductSearch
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the product's form looks up, sends and shows while that runs or fails, without drawing it and without asking a real source. */
@OptIn(ExperimentalCoroutinesApi::class)
class ProductStateTest {
    private val bar = FoundProduct(source = "ah", name = "Protein bar")
    private val barcodeAnswer = ProductLookup(bar)
    private val hit = ProductHit(id = 41, name = "Protein bar", brand = "Brand", netContent = "45 g")
    private val hitAnswer = ProductLookup(bar.copy(brand = "Brand"))

    /** A server that answers after 100 ms with what it holds and remembers each call by its name. */
    private class FakeServer(val search: ProductSearch, val byBarcode: ProductLookup, val byHit: ProductLookup) : ProductServer {
        val asked = mutableListOf<String>()
        val failing = mutableMapOf<String, Exception>()
        val sent = mutableListOf<IngredientInput>()

        private suspend fun <T> call(name: String, answer: () -> T): T {
            asked += name
            delay(100)
            failing[name]?.let { throw it }
            return answer()
        }

        override suspend fun searchProducts(text: String) = call("search $text") { search }
        override suspend fun ahProduct(hit: ProductHit) = call("ah ${hit.id}") { byHit }
        override suspend fun productByBarcode(barcode: String) = call("barcode $barcode") { byBarcode }
        override suspend fun createIngredient(input: IngredientInput) = call("create") {
            sent += input
            Ingredient(70, input.name, null, null, null, null, null, false)
        }
        override suspend fun updateIngredient(id: Long, input: IngredientInput) = call("update $id") {
            sent += input
            Ingredient(id, input.name, null, null, null, null, null, false)
        }
    }

    private class Screen(val state: ProductState, val filled: MutableList<ProductLookup>, val saved: MutableList<Ingredient>, val said: MutableList<String>)

    private fun server() = FakeServer(ProductSearch(listOf(hit)), barcodeAnswer, hitAnswer)

    private fun TestScope.screen(server: FakeServer, ingredientId: Long? = null, notes: ProductLookup? = null, barcode: String? = null): Screen {
        val filled = mutableListOf<ProductLookup>()
        val saved = mutableListOf<Ingredient>()
        val said = mutableListOf<String>()
        return Screen(ProductState(server, this, ingredientId, barcode, notes, { filled += it }, { saved += it }) { said += it }, filled, saved, said)
    }

    @Test
    fun aTextTooShortAsksNothingAndSaysSo() = runTest {
        val server = server()
        val screen = screen(server, notes = barcodeAnswer)

        screen.state.lookUp(" a ")

        assertEquals(LookupState.TooShort, screen.state.lookup)
        assertNull(screen.state.notes)
        assertEquals(emptyList(), server.asked)
    }

    @Test
    fun aBarcodeIsLookedUpAtOnceAndFillsTheFormWithWhatItFoundAndSaysWhatTheSourceSaid() = runTest {
        val server = server()
        val screen = screen(server)

        screen.state.lookUp("8718 4520 1234 5")
        runCurrent()
        assertEquals(LookupState.Busy, screen.state.lookup)
        advanceUntilIdle()

        assertEquals(listOf("barcode 8718452012345"), server.asked, "spaces are left out")
        assertEquals(listOf(barcodeAnswer), screen.filled)
        assertEquals(barcodeAnswer, screen.state.notes)
        assertEquals(LookupState.Idle, screen.state.lookup)
    }

    @Test
    fun aNameIsSearchedAndWhatIsFoundIsOfferedToPickFrom() = runTest {
        val server = server()
        val screen = screen(server)

        screen.state.lookUp("  protein bar ")
        advanceUntilIdle()

        assertEquals(listOf("search protein bar"), server.asked)
        assertEquals(LookupState.Found("protein bar", ProductSearch(listOf(hit))), screen.state.lookup)
        assertEquals(emptyList(), screen.filled, "nothing fills the form until one is picked")
    }

    @Test
    fun aPickedProductIsLookedUpAndFillsTheForm() = runTest {
        val server = server()
        val screen = screen(server)
        screen.state.lookUp("protein bar")
        advanceUntilIdle()

        screen.state.pick(hit)
        advanceUntilIdle()

        assertEquals(listOf("search protein bar", "ah 41"), server.asked)
        assertEquals(listOf(hitAnswer), screen.filled)
        assertEquals(hitAnswer, screen.state.notes)
        assertEquals(LookupState.Idle, screen.state.lookup)
    }

    @Test
    fun aLookupWhileOneRunsIsIgnored() = runTest {
        val server = server()
        val screen = screen(server)

        screen.state.lookUp("protein bar")
        runCurrent()
        screen.state.lookUp("87184520")
        screen.state.pick(hit)
        advanceUntilIdle()

        assertEquals(listOf("search protein bar"), server.asked)
    }

    @Test
    fun aLookupThatCouldNotReachTheServerSaysWhyAndTheFormStaysAsItWas() = runTest {
        val server = server()
        val screen = screen(server, notes = barcodeAnswer)
        server.failing["barcode 87184520"] = AppError("Could not reach the server.")

        screen.state.lookUp("87184520")
        advanceUntilIdle()

        assertEquals(LookupState.Failed(Load.Failed("Could not reach the server.")), screen.state.lookup)
        assertEquals(emptyList(), screen.filled)
        assertNull(screen.state.notes, "what the last lookup said is no longer true")

        server.failing.clear()
        screen.state.lookUp("87184520")
        advanceUntilIdle()
        assertEquals(listOf(barcodeAnswer), screen.filled, "it can be tried again")
    }

    @Test
    fun changingTheTextForgetsWhatTheLookupSaidButNotAWaitingLookup() = runTest {
        val server = server()
        val screen = screen(server)
        screen.state.lookUp("87184520")
        advanceUntilIdle()
        assertEquals(barcodeAnswer, screen.state.notes)

        screen.state.queryChanged()
        assertNull(screen.state.notes)
        assertEquals(LookupState.Idle, screen.state.lookup)

        screen.state.lookUp("protein bar")
        runCurrent()
        screen.state.queryChanged()
        assertEquals(LookupState.Busy, screen.state.lookup, "the answer is still on its way")
        advanceUntilIdle()
    }

    @Test
    fun aNewProductOpenedForABarcodeIsSavedWithItAndOneWithoutIsSavedAsTyped() = runTest {
        val server = server()
        screen(server, barcode = "8712345678913").state.save(IngredientInput("Protein bar"))
        screen(server).state.save(IngredientInput("Cola"))
        advanceUntilIdle()

        assertEquals(listOf("8712345678913", null), server.sent.map { it.barcode })
    }

    @Test
    fun aSaveTheServerRefusesWithTheBarcodeIsSaidAndCanBeTriedAgain() = runTest {
        val server = server()
        val screen = screen(server, barcode = "8712345678913")
        server.failing["create"] = AppError("That barcode is taken.")

        screen.state.save(IngredientInput("Protein bar"))
        advanceUntilIdle()

        assertEquals(emptyList(), screen.saved)
        assertEquals(1, screen.said.size)
        assertFalse(screen.state.saving)
    }

    @Test
    fun aNewProductIsMadeAndHandedOn() = runTest {
        val server = server()
        val screen = screen(server)
        val input = IngredientInput("Protein bar")

        screen.state.save(input)
        runCurrent()
        assertTrue(screen.state.saving)
        advanceUntilIdle()

        assertEquals(listOf("create"), server.asked)
        assertEquals(listOf(input), server.sent)
        assertEquals(listOf("Protein bar"), screen.saved.map { it.name })
        assertTrue(screen.state.saving, "it stays up, as the screen closes")
    }

    @Test
    fun aProductThatExistsIsChangedNotMadeAgain() = runTest {
        val server = server()
        val screen = screen(server, ingredientId = 12)

        screen.state.save(IngredientInput("Protein bar"))
        advanceUntilIdle()

        assertEquals(listOf("update 12"), server.asked)
        assertEquals(listOf(12L), screen.saved.map { it.id })
    }

    @Test
    fun aSecondSaveWhileOneRunsIsIgnored() = runTest {
        val server = server()
        val screen = screen(server)

        screen.state.save(IngredientInput("Protein bar"))
        runCurrent()
        screen.state.save(IngredientInput("Protein bar"))
        advanceUntilIdle()

        assertEquals(listOf("create"), server.asked)
    }

    @Test
    fun aFailedSaveSaysWhyAndCanBeTriedAgain() = runTest {
        val server = server()
        val screen = screen(server)
        server.failing["create"] = AppError("That name is taken.")

        screen.state.save(IngredientInput("Protein bar"))
        advanceUntilIdle()

        assertFalse(screen.state.saving)
        assertEquals(emptyList(), screen.saved)
        assertEquals(listOf(failureSentence(Load.Failed("That name is taken."), CommonMsg.SAVE_FAILED)), screen.said)

        server.failing.clear()
        screen.state.save(IngredientInput("Protein bar 2"))
        advanceUntilIdle()
        assertEquals(listOf("Protein bar 2"), screen.saved.map { it.name })
    }

    @Test
    fun whatTheLastLookupSaidSurvivesARecreatedActivity() = runTest {
        val server = server()
        val screen = screen(server, notes = barcodeAnswer)
        val saver = ProductState.saver { notes -> screen(server, notes = notes).state }

        val kept = with(saver) { SaverScope { true }.save(screen.state) }
        assertEquals(barcodeAnswer, saver.restore(kept!!)?.notes)

        val empty = with(saver) { SaverScope { true }.save(screen(server).state) }
        assertNull(saver.restore(empty!!)?.notes)
    }

    @Test
    fun aSaveWithoutAnAnswerInTimeSaysItMayHaveBeenSaved() = runTest {
        val server = server()
        val screen = screen(server)
        // No answer within the app's 30 seconds: the server may have made the product all the same (issue 437).
        server.failing["create"] = HttpRequestTimeoutException("http://server/api/ingredients", 30_000)

        screen.state.save(IngredientInput("Protein bar"))
        advanceUntilIdle()

        assertEquals(listOf("No answer from the server. It may have been saved all the same."), screen.said)
        assertFalse(screen.state.saving)
    }
}
