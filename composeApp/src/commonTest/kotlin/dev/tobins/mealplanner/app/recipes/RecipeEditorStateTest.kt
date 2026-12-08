package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.Food
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.MappedLine
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.api.RecipeKeeps
import dev.tobins.mealplanner.api.RecipeKind
import dev.tobins.mealplanner.api.RecipeLineInput
import dev.tobins.mealplanner.api.RecipeSource
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.failureSentence
import dev.tobins.mealplanner.recipes.HugoRecipeParser
import dev.tobins.mealplanner.recipes.IngredientLine
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the recipe editor loads, sends and shows while that runs or fails, without drawing it. */
@OptIn(ExperimentalCoroutinesApi::class)
class RecipeEditorStateTest {
    private fun food(code: Int, en: String) = Food(code, en, en, null, "g", FoodBasis.PER_100_G, Nutrition(100.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0))

    private val rice = Ingredient(1, "Rice", food(1, "Rice"), null, null, null, null, false)
    private val oats = food(5, "Oats")

    private fun summary(id: Long = 9, keepsDays: Int? = null) =
        RecipeSummary(id, "Stew", "dinner", emptyList(), 2, RecipeSource.MANUAL, RecipeKind.MEAL, plannable = true, keepsDays = keepsDays)

    /** A recipe as the server gives it: one line meaning rice. */
    private val stew = RecipeDetail(
        summary(),
        HugoRecipeParser().parse("x.md", "```ingredients\n200 | g | rice\n```").ingredients.map { MappedLine(it, rice.id, rice.name, null) },
        "Boil.",
        emptyList(),
    )

    /**
     * A server that answers after 100 ms with what it holds and remembers each call by its name; a call named in
     * [failing] fails with that. It saves a recipe as the server does: the id it was given or the next one, with the keeping
     * time the settings route has not changed.
     */
    private class FakeServer(val recipe: RecipeDetail?, var catalogue: List<Ingredient>) : RecipeEditorServer {
        val asked = mutableListOf<String>()
        val failing = mutableMapOf<String, Exception>()
        val sent = mutableListOf<RecipeInput>()
        val made = mutableListOf<IngredientInput>()
        var read = emptyList<Long?>()
        private var keptDays: Int? = null

        private suspend fun <T> call(name: String, answer: () -> T): T {
            asked += name
            delay(100)
            failing[name]?.let { throw it }
            return answer()
        }

        private fun detail(id: Long, input: RecipeInput) =
            RecipeDetail(RecipeSummary(id, input.title, "dinner", input.tags, input.servings, RecipeSource.MANUAL, RecipeKind.MEAL, plannable = true, keepsDays = keptDays), emptyList(), input.instructions, emptyList())

        override suspend fun ingredients() = call("ingredients") { catalogue }
        override suspend fun recipe(id: Long) = call("recipe $id") { recipe!! }
        override suspend fun createIngredient(input: IngredientInput) = call("createIngredient") {
            made += input
            Ingredient(50L + made.size, input.name, null, null, null, null, null, false)
        }
        override suspend fun readLines(lines: List<RecipeLineInput>) = call("readLines ${lines.size}") {
            lines.mapIndexed { i, line -> MappedLine(IngredientLine(line.amount, line.unit, null, null, line.text, line.group), read.getOrNull(i), null, null) }
        }
        override suspend fun createRecipe(input: RecipeInput) = call("createRecipe") { sent += input; detail(30, input) }
        override suspend fun updateRecipe(id: Long, input: RecipeInput) = call("updateRecipe $id") { sent += input; detail(id, input) }
        override suspend fun setRecipeKeeps(id: Long, keeps: RecipeKeeps) = call("setRecipeKeeps $id") { keptDays = keeps.days; recipe ?: detail(id, sent.last()) }
    }

    private class Screen(val server: FakeServer, val state: RecipeEditorState, val said: MutableList<String>, val saved: MutableList<Long?>)

    private fun CoroutineScope.screen(
        server: FakeServer,
        recipeId: Long? = null,
        place: RecipeEditorState.Place = RecipeEditorState.Place(RecipeDraft(), if (recipeId == null) RecipeDraft() else null, recipeId),
    ): Screen {
        val said = mutableListOf<String>()
        val saved = mutableListOf<Long?>()
        return Screen(server, RecipeEditorState(server, this, recipeId, place, { Strings.English }, { said += it }, { saved += it }), said, saved)
    }

    private fun TestScope.newRecipe(server: FakeServer = FakeServer(null, listOf(rice))) = screen(server)

    @Test
    fun aNewRecipeLoadsTheIngredientsOnlyAndIsReadyWithAnEmptyForm() = runTest {
        val screen = newRecipe()
        assertFalse(screen.state.ready)
        assertEquals(Load.Loading, screen.state.catalogue)

        screen.state.load()

        assertEquals(listOf("ingredients"), screen.server.asked)
        assertEquals(listOf(rice), screen.state.ingredients)
        assertTrue(screen.state.ready)
        assertEquals(RecipeDraft(), screen.state.draft)
        assertNull(screen.state.failure)
    }

    @Test
    fun aRecipeToEditLoadsAfterTheIngredientsAndIsTheDraftAndWhatIsUnsavedIsMeasuredFromIt() = runTest {
        val screen = screen(FakeServer(stew, listOf(rice)), recipeId = 9)

        screen.state.load()

        assertEquals(listOf("ingredients", "recipe 9"), screen.server.asked)
        assertEquals(stew.toDraft(), screen.state.draft)
        assertEquals(stew.toDraft(), screen.state.baseline)
        assertTrue(screen.state.ready)
    }

    @Test
    fun aDraftThatWasRestoredIsNotReplacedByTheLoad() = runTest {
        val typed = stew.toDraft().copy(title = "Typed over a turned phone")
        val screen = screen(FakeServer(stew, listOf(rice)), recipeId = 9, place = RecipeEditorState.Place(typed, stew.toDraft(), 9))

        screen.state.load()

        assertEquals(listOf("ingredients"), screen.server.asked)
        assertEquals(typed, screen.state.draft)
        assertTrue(screen.state.ready)
    }

    @Test
    fun theIngredientsThatCannotBeLoadedAreShownAsAFailureThatIsRetried() = runTest {
        val server = FakeServer(stew, listOf(rice)).apply { failing["ingredients"] = AppError("Sign in again.") }
        val screen = screen(server, recipeId = 9)

        screen.state.load()
        assertEquals(Load.Failed("Sign in again."), screen.state.failure)
        assertFalse(screen.state.ready)
        assertEquals(listOf("ingredients", "recipe 9"), server.asked, "the recipe is asked for either way, as it always was")

        server.failing.clear()
        val reloads = screen.state.reloads
        screen.state.reload()
        assertEquals(reloads + 1, screen.state.reloads)
        screen.state.load()
        assertNull(screen.state.failure)
        assertTrue(screen.state.ready)
    }

    @Test
    fun aRecipeThatCannotBeLoadedIsAFailureOfItsOwnAndNothingToLose() = runTest {
        val server = FakeServer(stew, listOf(rice)).apply { failing["recipe 9"] = IOException("Unable to resolve host") }
        val screen = screen(server, recipeId = 9)

        screen.state.load()

        assertTrue(screen.state.recipeFailed!!.technical)
        assertEquals(screen.state.recipeFailed, screen.state.failure)
        assertFalse(screen.state.ready)
        assertNull(screen.state.baseline)

        server.failing.clear()
        screen.state.load()
        assertNull(screen.state.recipeFailed)
        assertEquals(stew.toDraft(), screen.state.draft)
    }

    @Test
    fun anIngredientOfTheAccountIsAddedAsARowAtOnceAndItsKeyIsHandedOn() = runTest {
        val screen = newRecipe()
        screen.state.load()
        val keys = mutableListOf<Long>()

        screen.state.add(Found.Mine(rice)) { keys += it }
        advanceUntilIdle()

        assertEquals(listOf(0L), keys)
        assertEquals(listOf(rice.id), screen.state.draft.rows.map { it.ingredientId })
        assertFalse(screen.state.busy)
        assertEquals(listOf("ingredients"), screen.server.asked)
    }

    @Test
    fun aFoodNewToTheAccountBecomesItsIngredientBeforeItsRowAndOnlyOneAddRunsAtATime() = runTest {
        val screen = newRecipe()
        screen.state.load()
        val keys = mutableListOf<Long>()

        screen.state.add(Found.NewFood(oats)) { keys += it }
        assertTrue(screen.state.busy)
        screen.state.add(Found.NewFood(oats)) { keys += it }
        advanceUntilIdle()

        assertEquals(listOf(IngredientInput("Oats", nevoCode = 5)), screen.server.made)
        assertEquals(listOf(0L), keys)
        assertEquals(listOf(51L), screen.state.draft.rows.map { it.ingredientId })
        assertEquals(listOf("Rice", "Oats"), screen.state.ingredients!!.map { it.name }, "the catalogue has it now")
        assertFalse(screen.state.busy)
    }

    @Test
    fun aFoodThatCouldNotBeMadeAnIngredientSaysSoAndAddsNoRow() = runTest {
        val server = FakeServer(null, listOf(rice)).apply { failing["createIngredient"] = AppError("Not allowed.") }
        val screen = newRecipe(server)
        screen.state.load()
        val keys = mutableListOf<Long>()

        screen.state.add(Found.NewFood(oats)) { keys += it }
        advanceUntilIdle()

        assertEquals(listOf(failureSentence(Load.Failed("Not allowed."), CommonMsg.EDITOR_ADD_FAILED)), screen.said)
        assertEquals(emptyList(), keys)
        assertEquals(emptyList(), screen.state.draft.rows)
        assertEquals(listOf(rice), screen.state.ingredients)
        assertFalse(screen.state.busy)
    }

    @Test
    fun aProductMadeInItsFormIsInTheCatalogueAndARow() = runTest {
        val screen = newRecipe()
        screen.state.load()
        val product = Ingredient(70, "Granola", null, null, null, null, null, false)

        val key = screen.state.adopt(product)

        assertEquals(0L, key)
        assertEquals(listOf(rice, product), screen.state.ingredients)
        assertEquals(listOf(70L), screen.state.draft.rows.map { it.ingredientId })
    }

    @Test
    fun pastedLinesBecomeRowsWithTheIngredientsTheServerReadAndTheRowsAreThereOnceItAnswers() = runTest {
        val server = FakeServer(null, listOf(rice)).apply { read = listOf(rice.id, null) }
        val screen = newRecipe(server)
        screen.state.load()

        screen.state.paste("200 g rice\nsalt to taste")
        assertTrue(screen.state.busy)
        advanceTimeBy(50)
        assertEquals(emptyList(), screen.state.draft.rows, "the rows come with the answer")
        advanceUntilIdle()

        assertEquals("readLines 2", server.asked.last())
        assertEquals(listOf(rice.id, null), screen.state.draft.rows.map { it.ingredientId })
        assertEquals(listOf("rice", "salt to taste"), screen.state.draft.rows.map { it.text })
        assertFalse(screen.state.busy)
    }

    @Test
    fun linesThatCouldNotBeLookedUpAreRowsToChooseTheIngredientOfAndTheFailureIsSaid() = runTest {
        val server = FakeServer(null, listOf(rice)).apply { failing["readLines 1"] = IOException("Unable to resolve host") }
        val screen = newRecipe(server)
        screen.state.load()

        screen.state.paste("200 g rice")
        advanceUntilIdle()

        assertEquals(listOf<Long?>(null), screen.state.draft.rows.map { it.ingredientId })
        assertEquals(1, screen.said.size)
        assertTrue(screen.said.single().startsWith("Could not"), screen.said.single())
        assertFalse(screen.state.busy)
    }

    @Test
    fun nothingIsLookedUpForATextWithoutLinesOrWhileSomethingElseRuns() = runTest {
        val screen = newRecipe()
        screen.state.load()

        screen.state.paste("  \n ")
        advanceUntilIdle()
        assertEquals(listOf("ingredients"), screen.server.asked)

        screen.state.paste("200 g rice")
        screen.state.paste("100 g oats")
        advanceUntilIdle()
        assertEquals(listOf("ingredients", "readLines 1"), screen.server.asked)
        assertEquals(1, screen.state.draft.rows.size)
    }

    /** A recipe that can be saved: a name, and a row of rice. */
    private fun TestScope.ready(server: FakeServer = FakeServer(null, listOf(rice))): Screen {
        val screen = newRecipe(server)
        screen.state.draft = RecipeDraft(title = "Rice pudding").adding(rice)
        return screen
    }

    @Test
    fun aNewRecipeIsMadeOnceAndTheScreenIsToldItsId() = runTest {
        val screen = ready()

        screen.state.save()
        assertTrue(screen.state.saving)
        screen.state.save()
        advanceUntilIdle()

        assertEquals(listOf("createRecipe"), screen.server.asked)
        assertEquals("Rice pudding", screen.server.sent.single().title)
        assertEquals(listOf<Long?>(30), screen.saved)
        assertEquals(30L, screen.state.place.savedId)
    }

    @Test
    fun aDraftThatCannotBeSavedAsksNothing() = runTest {
        val screen = newRecipe()
        screen.state.draft = RecipeDraft(title = "No rows")

        screen.state.save()
        advanceUntilIdle()

        assertEquals(emptyList(), screen.server.asked)
        assertFalse(screen.state.saving)
    }

    @Test
    fun aFailedSaveSaysWhyKeepsTheDraftAndCanBeTriedAgainAsTheSameNewRecipe() = runTest {
        val server = FakeServer(null, listOf(rice)).apply { failing["createRecipe"] = AppError("Title taken.") }
        val screen = ready(server)

        screen.state.save()
        advanceUntilIdle()

        assertEquals(listOf(failureSentence(Load.Failed("Title taken."), CommonMsg.SAVE_FAILED)), screen.said)
        assertEquals(emptyList(), screen.saved)
        assertFalse(screen.state.saving)
        assertEquals("Rice pudding", screen.state.draft.title)

        server.failing.clear()
        screen.state.save()
        advanceUntilIdle()
        assertEquals(listOf<Long?>(30), screen.saved)
    }

    @Test
    fun aRecipeEditedIsChangedNotMade() = runTest {
        val screen = screen(FakeServer(stew, listOf(rice)), recipeId = 9)
        screen.state.load()
        screen.state.draft = screen.state.draft.copy(title = "Better stew")

        screen.state.save()
        advanceUntilIdle()

        assertEquals(listOf("ingredients", "recipe 9", "updateRecipe 9"), screen.server.asked)
        assertEquals(listOf<Long?>(9), screen.saved)
    }

    @Test
    fun howLongItKeepsHasItsOwnCallThatIsOnlyMadeWhenItChanged() = runTest {
        val unchanged = ready()
        unchanged.state.save()
        advanceUntilIdle()
        assertEquals(listOf("createRecipe"), unchanged.server.asked)

        val changed = ready()
        changed.state.draft = changed.state.draft.copy(keeps = RecipeKeeps(days = 4))
        changed.state.save()
        advanceUntilIdle()
        assertEquals(listOf("createRecipe", "setRecipeKeeps 30"), changed.server.asked)
        assertEquals(listOf<Long?>(30), changed.saved)

        val notAMeal = ready()
        notAMeal.state.draft = notAMeal.state.draft.copy(keeps = RecipeKeeps(days = 4), meal = false)
        notAMeal.state.save()
        advanceUntilIdle()
        assertEquals(listOf("createRecipe"), notAMeal.server.asked)
    }

    @Test
    fun whenOnlyHowLongItKeepsFailsTheRecipeIsSavedTheScreenStaysAndSavingAgainChangesIt() = runTest {
        val server = FakeServer(null, listOf(rice)).apply { failing["setRecipeKeeps 30"] = IOException("Unable to resolve host") }
        val screen = ready(server)
        val typed = screen.state.draft.copy(keeps = RecipeKeeps(days = 4))
        screen.state.draft = typed

        screen.state.save()
        advanceUntilIdle()

        assertEquals(listOf(Strings.English(RecipesMsg.KEEPS_FAILED)), screen.said)
        assertEquals(emptyList(), screen.saved, "the screen is not left")
        assertFalse(screen.state.saving)
        assertEquals(typed, screen.state.draft, "what is typed is still shown")
        assertEquals(typed.copy(keeps = RecipeKeeps()), screen.state.baseline, "the keeping time is what is still unsaved")

        server.failing.clear()
        screen.state.save()
        advanceUntilIdle()
        assertEquals(listOf("createRecipe", "setRecipeKeeps 30", "updateRecipe 30", "setRecipeKeeps 30"), server.asked)
        assertEquals(listOf<Long?>(30), screen.saved)
    }

    @Test
    fun whatARecreatedActivityKeepsMakesTheSameEditor() = runTest {
        val screen = ready()
        screen.state.save()
        advanceUntilIdle()

        val back = screen(screen.server, recipeId = null, place = screen.state.place)

        assertEquals(screen.state.draft, back.state.draft)
        assertEquals(screen.state.baseline, back.state.baseline)
        assertEquals(30L, back.state.place.savedId)
    }

    @Test
    fun aSaveWithoutAnAnswerInTimeSaysItMayHaveBeenSavedAndKeepsTheDraft() = runTest {
        // No answer within the app's 30 seconds: the server may have made the recipe all the same (issue 437).
        val server = FakeServer(null, listOf(rice)).apply { failing["createRecipe"] = HttpRequestTimeoutException("http://server/api/recipes", 30_000) }
        val screen = ready(server)

        screen.state.save()
        advanceUntilIdle()

        assertEquals(listOf("No answer from the server. It may have been saved all the same."), screen.said)
        assertEquals("Rice pudding", screen.state.draft.title, "what was typed stays")
        assertFalse(screen.state.saving)
    }
}
