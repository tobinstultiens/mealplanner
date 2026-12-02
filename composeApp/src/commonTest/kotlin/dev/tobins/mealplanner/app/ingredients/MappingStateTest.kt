package dev.tobins.mealplanner.app.ingredients

import dev.tobins.mealplanner.api.Food
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.FoodDataset
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientSection
import dev.tobins.mealplanner.api.MappingRequest
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.UnmappedText
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.failureSentence
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the screen that links ingredients loads, sends and shows while that runs or fails, without drawing it. */
@OptIn(ExperimentalCoroutinesApi::class)
class MappingStateTest {
    private fun food(code: Int, en: String) = Food(code, en, en, null, "g", FoodBasis.PER_100_G, Nutrition(100.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0))

    private val rice = Ingredient(1, "Rice", food(1, "Rice"), null, null, null, null, false)
    private val basmati = food(7, "Basmati")
    private val ghee = UnmappedText("ghee", 2, "Dal", false, null, emptyList(), listOf(food(3, "Butter")))
    private val beef = IngredientSection(7, "Minced beef", "MEAT", "MEAT", "test", byHand = false)
    private val rye = IngredientSection(8, "Rye", "OTHER", "OTHER", "test", byHand = false)

    /** A server that answers after 100 ms with what it holds and remembers each call by its name. */
    private class FakeServer(var unmapped: List<UnmappedText>, var catalogue: List<Ingredient>, var sections: List<IngredientSection>) : MappingServer {
        val asked = mutableListOf<String>()
        val failing = mutableMapOf<String, Exception>()
        val linked = mutableListOf<MappingRequest>()
        var reference: String? = "NEVO 2025"
        var foods = mapOf<String, List<Food>>()

        private suspend fun <T> call(name: String, answer: () -> T): T {
            asked += name
            delay(100)
            failing[name]?.let { throw it }
            return answer()
        }

        override suspend fun unmapped() = call("unmapped") { unmapped }
        override suspend fun ingredientSections() = call("ingredientSections") { sections }
        override suspend fun ingredients() = call("ingredients") { catalogue }
        override suspend fun foodDataset() = call("foodDataset") { FoodDataset(2000, reference) }
        override suspend fun map(request: MappingRequest) = call("map") {
            linked += request
            Ingredient(60, request.text.replaceFirstChar { it.uppercase() }, null, null, null, null, null, false)
        }
        override suspend fun setSection(ingredientId: Long, section: String?) = call("setSection $ingredientId $section") {
            sections.first { it.ingredientId == ingredientId }.copy(section = section ?: "OTHER", byHand = section != null)
        }
        override suspend fun setKeeps(ingredientId: Long, keeps: Boolean?) = call("setKeeps $ingredientId $keeps") {
            sections.first { it.ingredientId == ingredientId }.copy(keeps = keeps == true, keepsByHand = keeps != null)
        }
        override suspend fun searchFoods(query: String) = call("searchFoods $query") { foods[query].orEmpty() }
    }

    private class Screen(val state: MappingState, val said: MutableList<String>)

    private fun TestScope.screen(server: FakeServer): Screen {
        val said = mutableListOf<String>()
        return Screen(MappingState(server, this, { Strings.English }) { said += it }, said)
    }

    private fun server() = FakeServer(listOf(ghee), listOf(rice), listOf(beef, rye))

    @Test
    fun loadingAsksForTheTextsThenTheSectionsTheIngredientsAndTheReferenceOneAfterAnother() = runTest {
        val server = server()
        val screen = screen(server)
        assertEquals(Load.Loading, screen.state.unmapped)

        screen.state.load()

        assertEquals(listOf("unmapped", "ingredientSections", "ingredients", "foodDataset"), server.asked)
        assertEquals(Load.Ready(listOf(ghee)), screen.state.unmapped)
        assertEquals(listOf(beef, rye), screen.state.sections)
        assertEquals(listOf(rice), screen.state.catalogue)
        assertEquals("NEVO 2025", screen.state.reference)
    }

    @Test
    fun loadingAgainAsksForTheReferenceOnlyWhileItIsNotKnownAndKeepsTheTextsShownMeanwhile() = runTest {
        val server = server()
        val screen = screen(server)
        screen.state.load()
        server.asked.clear()

        val again = launch { screen.state.load() }
        advanceTimeBy(50)
        assertEquals(Load.Ready(listOf(ghee)), screen.state.unmapped, "the texts are not replaced by the spinner")
        advanceUntilIdle()
        again.join()

        assertEquals(listOf("unmapped", "ingredientSections", "ingredients"), server.asked)
    }

    @Test
    fun aFailedTextsLoadIsShownAndRetryingLoadsAgain() = runTest {
        val server = server()
        val screen = screen(server)
        server.failing["unmapped"] = AppError("The server is busy.")

        screen.state.load()
        assertEquals(Load.Failed("The server is busy."), screen.state.unmapped)

        server.failing.clear()
        screen.state.reload()
        assertEquals(1, screen.state.reloads)
        screen.state.load()
        assertEquals(Load.Ready(listOf(ghee)), screen.state.unmapped)
    }

    @Test
    fun sectionsProductsAndReferenceThatCouldNotBeLoadedAreLeftOut() = runTest {
        val server = server()
        val screen = screen(server)
        server.failing["ingredientSections"] = AppError("no")
        server.failing["ingredients"] = AppError("no")
        server.failing["foodDataset"] = AppError("no")

        screen.state.load()

        assertEquals(Load.Ready(listOf(ghee)), screen.state.unmapped)
        assertNull(screen.state.sections)
        assertNull(screen.state.catalogue)
        assertNull(screen.state.reference)
    }

    @Test
    fun aLinkIsSentThenTheScreenLoadsAgainAndSaysWhatItWasLinkedTo() = runTest {
        val server = server()
        val screen = screen(server)
        screen.state.load()
        val request = MappingRequest(text = "ghee", nevoCode = basmati.nevoCode, gramsPerPiece = 12.0)

        screen.state.link("ghee", request)
        advanceUntilIdle()

        assertEquals(listOf(request), server.linked)
        assertEquals(1, screen.state.reloads)
        assertEquals(listOf(Strings.English(IngredientsMsg.LINKED, "ghee", "Ghee")), screen.said)
    }

    @Test
    fun aFailedLinkSaysWhyAndDoesNotLoadAgain() = runTest {
        val server = server()
        val screen = screen(server)
        server.failing["map"] = AppError("It is linked already.")

        screen.state.link("ghee", MappingRequest(text = "ghee", nevoCode = 7))
        advanceUntilIdle()

        assertEquals(0, screen.state.reloads)
        assertEquals(listOf(failureSentence(Load.Failed("It is linked already."), IngredientsMsg.LINK_FAILED)), screen.said)
    }

    @Test
    fun aSectionChosenReplacesTheRowAndSaysSo() = runTest {
        val server = server()
        val screen = screen(server)
        screen.state.load()
        server.asked.clear()

        screen.state.placeInSection(beef, "FROZEN", null)
        advanceUntilIdle()

        assertEquals(listOf("setSection 7 FROZEN"), server.asked, "keeps was not changed, so it is not sent")
        assertEquals(listOf(beef.copy(section = "FROZEN", byHand = true), rye), screen.state.sections)
        assertEquals(listOf("Minced beef is now under Frozen"), screen.said)
    }

    @Test
    fun whenOnlyKeepsFailsTheRowShowsTheSectionAndTheSentenceSaysWhichStepFailed() = runTest {
        val server = server()
        val screen = screen(server)
        screen.state.load()
        server.failing["setKeeps 7 true"] = AppError("offline")

        screen.state.placeInSection(beef, "FROZEN", true)
        advanceUntilIdle()

        assertEquals("FROZEN", screen.state.sections?.first()?.section)
        assertTrue(screen.said.single().startsWith("Minced beef was moved, but whether it keeps could not be saved"), screen.said.toString())
    }

    @Test
    fun aSectionThatCouldNotBeSavedLeavesTheRowAsItWas() = runTest {
        val server = server()
        val screen = screen(server)
        screen.state.load()
        server.failing["setSection 7 FROZEN"] = AppError("offline")

        screen.state.placeInSection(beef, "FROZEN", true)
        advanceUntilIdle()

        assertEquals(listOf(beef, rye), screen.state.sections)
        assertTrue(screen.said.single().startsWith("Could not change the section"), screen.said.toString())
    }

    @Test
    fun aSavedProductLoadsTheScreenAgainAndSaysItIsSaved() = runTest {
        val screen = screen(server())

        screen.state.productSaved(Ingredient(9, "Bar", null, null, null, null, null, false))
        advanceUntilIdle()

        assertEquals(1, screen.state.reloads)
        assertEquals(listOf(Strings.English(IngredientsMsg.PRODUCT_SAVED, "Bar")), screen.said)
    }

    @Test
    fun eachLinkDialogGetsAFoodSearchOfItsOwnThatAsksTheServer() = runTest {
        val server = server().apply { foods = mapOf("basm" to listOf(basmati)) }
        val screen = screen(server)
        val first = screen.state.foodSearch()
        val second = screen.state.foodSearch()
        assertNotSame(first, second)

        first.search("basm")

        assertEquals(listOf("searchFoods basm"), server.asked)
        assertEquals(listOf(basmati), first.foods)
        assertEquals(emptyList(), second.foods, "what one dialog found is not shown in the next")
    }

    @Test
    fun aLinkWithoutAnAnswerInTimeAsksForTheTextsAgainAndSaysTheyShowWhatIsSaved() = runTest {
        val server = server()
        val screen = screen(server)
        server.failing["map"] = HttpRequestTimeoutException("http://server/api/mappings", 30_000)

        screen.state.link("ghee", MappingRequest(text = "ghee", nevoCode = 7))
        advanceUntilIdle()

        assertEquals(listOf("No answer from the server. This page shows what is saved now."), screen.said)
        assertTrue(screen.state.unmapped is Load.Ready)
    }

    @Test
    fun aSectionWithoutAnAnswerInTimeAsksForTheSectionsAgainAndSaysSo() = runTest {
        val server = server()
        val screen = screen(server)
        screen.state.load()
        server.failing["setSection 7 FROZEN"] = HttpRequestTimeoutException("http://server/api/ingredients/7/section", 30_000)

        screen.state.placeInSection(screen.state.sections!!.first { it.ingredientId == 7L }, "FROZEN", null)
        advanceUntilIdle()

        assertEquals(listOf("No answer from the server. This page shows what is saved now."), screen.said)
    }
}
