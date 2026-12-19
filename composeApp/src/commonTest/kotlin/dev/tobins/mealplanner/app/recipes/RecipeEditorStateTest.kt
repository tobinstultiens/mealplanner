package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.app.ingredients.scannedProduct
import dev.tobins.mealplanner.api.ComparedProduct
import dev.tobins.mealplanner.api.DailyTargets
import dev.tobins.mealplanner.api.Food
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.LabelNutrition
import dev.tobins.mealplanner.api.MappedLine
import dev.tobins.mealplanner.api.MappingRequest
import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.FoundProduct
import dev.tobins.mealplanner.api.LookupProblem
import dev.tobins.mealplanner.api.PackSize
import dev.tobins.mealplanner.api.ProductComparison
import dev.tobins.mealplanner.api.ProductLookup
import dev.tobins.mealplanner.api.ProductVerdict
import dev.tobins.mealplanner.api.ProfileState
import dev.tobins.mealplanner.api.ScannedFood
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.StoreSearch
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.api.RecipeKind
import dev.tobins.mealplanner.api.RecipeLineInput
import dev.tobins.mealplanner.api.RecipeSource
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.api.UsedFood
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ingredients.CameraAccess
import dev.tobins.mealplanner.app.ingredients.CompareServer
import dev.tobins.mealplanner.app.ingredients.CompareState
import dev.tobins.mealplanner.app.ingredients.key
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.failureSentence
import dev.tobins.mealplanner.nutrition.values
import dev.tobins.mealplanner.recipes.HugoRecipeParser
import dev.tobins.mealplanner.recipes.IngredientLine
import dev.tobins.mealplanner.recipes.PlainLines
import dev.tobins.mealplanner.recipes.pasted.RecipeReader
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the recipe editor loads, sends and shows while that runs or fails, without drawing it. */
@OptIn(ExperimentalCoroutinesApi::class)
class RecipeEditorStateTest {
    private fun food(code: Int, en: String) = Food(code, en, en, null, "g", FoodBasis.PER_100_G, Nutrition(100.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0))

    private val rice = Ingredient(1, "Rice", food(1, "Rice"), null, null, null, null, false)
    private val oats = food(5, "Oats")

    private fun summary(id: Long = 9) =
        RecipeSummary(id, "Stew", "dinner", emptyList(), 2, RecipeSource.MANUAL, RecipeKind.MEAL, plannable = true)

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
    private inner class FakeServer(val recipe: RecipeDetail?, var catalogue: List<Ingredient>) : RecipeEditorServer {
        val asked = mutableListOf<String>()
        val failing = mutableMapOf<String, Exception>()
        val sent = mutableListOf<RecipeInput>()
        val made = mutableListOf<IngredientInput>()
        var read = emptyList<Long?>()
        val linked = mutableListOf<MappingRequest>()

        /** The account's daily calorie target; null for an account without a profile. */
        var dayKcal: Int? = null

        /** How often the profile was read: kept apart from [asked], as it is read beside the rest for the line of the day only. */
        var profileReads = 0

        private suspend fun <T> call(name: String, answer: () -> T): T {
            asked += name
            delay(100)
            failing[name]?.let { throw it }
            return answer()
        }

        private fun detail(id: Long, input: RecipeInput) =
            RecipeDetail(RecipeSummary(id, input.title, "dinner", input.tags, input.servings, RecipeSource.MANUAL, RecipeKind.MEAL, plannable = true), emptyList(), input.instructions, emptyList())

        override suspend fun ingredients() = call("ingredients") { catalogue }
        override suspend fun recipe(id: Long) = call("recipe $id") { recipe!! }
        override suspend fun createIngredient(input: IngredientInput) = call("createIngredient") {
            made += input
            Ingredient(50L + made.size, input.name, null, null, null, null, null, false, negligible = input.negligible, label = input.label, portions = input.portions.orEmpty())
                .also { catalogue = catalogue + it }
        }

        /** The account's own foods by barcode, and the stores' products by barcode (issue 640); none for any other. */
        val ownBarcodes = mutableMapOf<String, Ingredient>()
        val storeBarcodes = mutableMapOf<String, ProductLookup>()
        override suspend fun scannedFood(barcode: String) = call("scannedFood $barcode") { ScannedFood(ownBarcodes[barcode]) }
        override suspend fun productByBarcode(barcode: String) = call("productByBarcode $barcode") { storeBarcodes[barcode] ?: ProductLookup() }
        override suspend fun readLines(lines: List<RecipeLineInput>) = call("readLines ${lines.size}") {
            lines.mapIndexed { i, line -> MappedLine(IngredientLine(line.amount, line.unit, null, null, line.text, line.group), read.getOrNull(i), null, null) }
        }
        override suspend fun linkText(request: MappingRequest) = call("linkText") {
            linked += request
            catalogue.firstOrNull { it.id == request.ingredientId }
                ?: Ingredient(60L + linked.size, request.name ?: request.text, request.nevoCode?.let { food(it, request.name ?: request.text) }, null, null, null, null, false)
        }
        override suspend fun profile(): ProfileState {
            profileReads++
            delay(100)
            failing["profile"]?.let { throw it }
            val targets = dayKcal?.let { DailyTargets(it, 130) }
            return ProfileState(null, targets, targets, null)
        }
        /** The foods used lately, as the server lists them (issue 639). */
        var usedLately = emptyList<UsedFood>()
        override suspend fun usedLately() = call("usedLately") { usedLately }
        override suspend fun createRecipe(input: RecipeInput) = call("createRecipe") { sent += input; detail(30, input) }
        override suspend fun updateRecipe(id: Long, input: RecipeInput) = call("updateRecipe $id") { sent += input; detail(id, input) }

        /** The photos sent, by the recipe's id (issue 645). */
        val photos = mutableListOf<Pair<Long, ByteArray>>()
        override suspend fun setPhoto(id: Long, jpeg: ByteArray) = call("setPhoto $id") {
            photos += id to jpeg
            withPicture(recipe ?: detail(id, RecipeInput("Rice pudding", 1)), "/api/recipes/$id/image?v=new")
        }
        override suspend fun removePhoto(id: Long) = call("removePhoto $id") { withPicture(recipe!!, null) }
    }

    private fun withPicture(detail: RecipeDetail, imageUrl: String?) = detail.copy(summary = detail.summary.copy(imageUrl = imageUrl))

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

    @Test
    fun aTypedLineBecomesARowWithItsAmountUnitAndTheFoodTheServerKnows() = runTest {
        val oil = Ingredient(2, "Olive oil", food(2, "Olive oil"), null, 0.91, null, null, false)
        val server = FakeServer(null, listOf(rice, oil)).apply { read = listOf(oil.id) }
        val screen = newRecipe(server)
        screen.state.load()

        assertTrue(screen.state.paste("2 tbsp olive oil"))
        advanceUntilIdle()

        val row = screen.state.draft.rows.single()
        assertEquals(listOf("2", "tbsp", "olive oil", oil.id), listOf(row.amount, row.unit, row.text, row.ingredientId))
        assertEquals("2 tbsp olive oil", row.typed(oil, Strings.English))
        assertEquals(0, screen.state.draft.notCounted(mapOf(oil.id to oil)))
        assertFalse(screen.state.paste("   "), "an empty line is not taken")
    }

    /** A new recipe called Bowl for two, whose server knows rice. */
    private fun TestScope.bowl(): Screen {
        val screen = newRecipe()
        screen.state.draft = RecipeDraft(title = "Bowl", servings = "2")
        return screen
    }

    @Test
    fun aRowWhoseFoodIsUnknownIsFlaggedAndCountedOnceAFoodIsChosenForItsWordWhichIsLinked() = runTest {
        val screen = bowl()
        screen.server.read = listOf(rice.id, null, null)
        screen.state.load()
        screen.state.paste("200 g rice\n100 g oats\n50 g oats, rolled")
        advanceUntilIdle()
        val byId = { screen.state.ingredients!!.associateBy { it.id } }
        assertEquals(2, screen.state.draft.notCounted(byId()))
        assertEquals(RowCount.NO_INGREDIENT, screen.state.draft.rows[1].count(null))
        assertEquals("Not counted yet: choose the food", rowNote(screen.state.draft.rows[1], null, RowCount.NO_INGREDIENT, Strings.English))

        screen.state.choose(screen.state.draft.rows[1].key, Found.NewFood(oats))
        assertTrue(screen.state.busy)
        advanceUntilIdle()

        assertEquals(listOf(MappingRequest("oats", nevoCode = 5, name = "Oats")), screen.server.linked, "the word is linked, for the next recipe")
        val made = screen.state.ingredients!!.single { it.name == "Oats" }
        assertEquals(listOf(rice.id, made.id, null), screen.state.draft.rows.map { it.ingredientId }, "another word stays to choose")
        assertEquals(1, screen.state.draft.notCounted(byId()))
        assertEquals((200.0 + 100.0) / 2, screen.state.draft.nutrition(byId())!!.perServing.kcal)
        assertFalse(screen.state.busy)
    }

    @Test
    fun aFoodChosenForAWordIsTheFoodOfEveryRowWithThatWord() = runTest {
        val screen = bowl()
        screen.server.read = listOf(null, null)
        screen.state.load()
        screen.state.paste("200 g Rice\n1 tbsp rice")
        advanceUntilIdle()

        screen.state.choose(screen.state.draft.rows[0].key, Found.Mine(rice))
        advanceUntilIdle()

        assertEquals(listOf(MappingRequest("Rice", ingredientId = rice.id)), screen.server.linked)
        assertEquals(listOf(rice.id, rice.id), screen.state.draft.rows.map { it.ingredientId })
    }

    @Test
    fun aWordLeftOutOfTheNumbersIsLinkedToAnIngredientLeftOutOnPurposeAndCountsAsWritten() = runTest {
        val screen = bowl()
        screen.server.read = listOf(rice.id, null)
        screen.state.load()
        screen.state.paste("200 g rice\n1 bunch coriander")
        advanceUntilIdle()

        screen.state.leaveOut(screen.state.draft.rows[1].key)
        advanceUntilIdle()

        assertEquals(listOf(IngredientInput("Coriander", negligible = true)), screen.server.made)
        val leftOut = screen.state.ingredients!!.single { it.name == "Coriander" }
        assertEquals(listOf(MappingRequest("coriander", ingredientId = leftOut.id)), screen.server.linked)
        assertEquals(leftOut.id, screen.state.draft.rows[1].ingredientId)
    }

    @Test
    fun aFoodThatCouldNotBeLinkedSaysSoAndTheRowStaysToChoose() = runTest {
        val screen = bowl()
        screen.server.read = listOf(null)
        screen.server.failing["linkText"] = AppError("Not allowed.")
        screen.state.load()
        screen.state.paste("100 g oats")
        advanceUntilIdle()

        screen.state.choose(screen.state.draft.rows[0].key, Found.NewFood(oats))
        advanceUntilIdle()

        assertEquals(listOf(failureSentence(Load.Failed("Not allowed."), RecipesMsg.EDITOR_LINK_FAILED)), screen.said)
        assertEquals(listOf<Long?>(null), screen.state.draft.rows.map { it.ingredientId })
        assertFalse(screen.state.busy)
    }

    @Test
    fun theNumbersPerServingFollowTheServingsAndTheRowsAndARowIsRemoved() = runTest {
        val screen = bowl()
        screen.server.read = listOf(rice.id, rice.id)
        screen.state.load()
        screen.state.paste("200 g rice\n100 g rice")
        advanceUntilIdle()
        val byId = mapOf(rice.id to rice)
        assertEquals(150.0, screen.state.draft.nutrition(byId)!!.perServing.kcal)

        screen.state.draft = screen.state.draft.stepServings(1)
        assertEquals("3", screen.state.draft.servings)
        assertEquals(100.0, screen.state.draft.nutrition(byId)!!.perServing.kcal)

        screen.state.draft = screen.state.draft.removing(screen.state.draft.rows[0].key)
        assertEquals(listOf("100"), screen.state.draft.rows.map { it.amount })
        assertEquals(100.0 / 3, screen.state.draft.nutrition(byId)!!.perServing.kcal!!, 1e-9)

        screen.state.draft = screen.state.draft.removing(screen.state.draft.rows[0].key)
        assertNull(screen.state.draft.nutrition(byId), "nothing to count")
        assertEquals("No ingredients yet", footerText(RecipeNumbers(screen.state.draft, byId), Strings.English))
    }

    /** Issue 639: a recipe of two with an oil of known density, a food counted in pieces, and rice; the server knows all three. */
    private val oil = Ingredient(2, "Olive oil", food(2, "Olive oil"), null, 0.9, null, null, false)
    private val egg = Ingredient(3, "Egg", food(3, "Egg"), 60.0, null, null, null, false)

    /** What a tablespoon of the oil weighs (14.79 ml of the unit table at 0.9 g a ml), and so its kcal at 100 kcal in 100 g, times 2 servings over 2. */
    private val TBSP_G = 14.7868 * 0.9

    private fun TestScope.adding(): Screen {
        val screen = newRecipe(FakeServer(null, listOf(rice, oil, egg)))
        screen.state.draft = RecipeDraft(title = "Bowl", servings = "2")
        return screen
    }

    private fun Screen.numbers() = RecipeNumbers(state.draft, state.ingredients.orEmpty().associateBy { it.id })

    @Test
    fun aFoodFoundIsAddedWithTheAmountSetInItsSheetAndTheNumbersFollow() = runTest {
        val screen = adding()
        screen.state.load()
        screen.state.openSearch()
        screen.state.search("ric")
        screen.state.pick(Found.Mine(rice))
        assertNull(screen.state.searching, "the search gives way to the amount sheet")
        val sheet = screen.state.amount!!
        assertEquals(listOf("100", "g", "Rice"), listOf(sheet.row.amount, sheet.row.unit, sheet.row.text))

        screen.state.changeAmount { it.more().more() }
        // 200 g of rice of 100 kcal per 100 g, in a recipe of two: one serving becomes 100 kcal.
        assertEquals(100.0, screen.state.amount!!.servingAfter(screen.state.draft, mapOf(rice.id to rice)).kcal, 1e-9)
        screen.state.confirmAmount()

        assertNull(screen.state.amount)
        val row = screen.state.draft.rows.single()
        assertEquals(listOf("200", "g", "Rice", rice.id), listOf(row.amount, row.unit, row.text, row.ingredientId))
        assertEquals(100.0, screen.numbers().perServing.kcal, 1e-9)
        assertEquals(1.0, screen.numbers().share(row.key))
        assertTrue(screen.state.draft.canSave)
    }

    @Test
    fun anAmountAndAFoodTypedIntoTheSearchAreAddedInOnePressWithTheFoodTheServerReadsInThem() = runTest {
        val screen = adding()
        screen.server.read = listOf(oil.id)
        screen.state.load()
        screen.state.openSearch()
        screen.state.search("2 el olijfolie")
        // The search found nothing by these words; the server's links know the oil.
        assertNull(screen.state.quick("2 el olijfolie", emptyList()), "not before the server has read it")
        screen.state.readTyped("2 el olijfolie")
        val (line, found) = screen.state.quick("2 el olijfolie", emptyList())!!
        assertEquals(Found.Mine(oil), found)

        screen.state.addQuick(line, found)
        assertNull(screen.state.searching, "the sheet closes")
        val row = screen.state.draft.rows.single()
        assertEquals(listOf("2", "tbsp", "olijfolie", oil.id), listOf(row.amount, row.unit, row.text, row.ingredientId))
        // 2 tbsp of oil is 26.6 g: 26.6 kcal, 13.3 a serving.
        assertEquals(TBSP_G, screen.numbers().perServing.kcal, 1e-6)
        assertEquals("olijfolie", row.ownWords(oil), "the recipe's words differ from the food's: shown under its name")
    }

    @Test
    fun withoutAFoodTheServerReadsTheOnePressRowAddsTheFirstFoodFoundAndAPickTakesTheTypedAmount() = runTest {
        val screen = adding()
        screen.state.load()
        screen.state.openSearch()
        screen.state.search("150 g rice")
        screen.state.readTyped("150 g rice")
        assertEquals(RecipeLineInput(150.0, "g", "rice") to Found.Mine(rice), screen.state.quick("150 g rice", listOf(Found.Mine(rice))))
        assertNull(screen.state.quick("150 g rice", emptyList()), "nothing found, no row")
        assertNull(screen.state.quick("rice", listOf(Found.Mine(rice))), "no amount, no row")

        // A food chosen from the results below takes the typed amount, and is named as itself.
        screen.state.pick(Found.Mine(egg))
        val sheet = screen.state.amount!!
        assertEquals(listOf("150", "g", "Egg"), listOf(sheet.row.amount, sheet.row.unit, sheet.row.text))
    }

    @Test
    fun aNevoFoodAddedBecomesAnIngredientOfTheAccountFirstAndAFailureKeepsTheSheetOpen() = runTest {
        val screen = adding()
        screen.state.load()
        screen.state.openSearch()
        screen.state.pick(Found.NewFood(oats))
        screen.server.failing["createIngredient"] = IOException("offline")
        screen.state.confirmAmount()
        advanceUntilIdle()
        assertTrue(screen.state.amount != null, "still open to try again")
        assertEquals(emptyList(), screen.state.draft.rows)
        assertEquals(1, screen.said.size)

        screen.server.failing.clear()
        screen.state.confirmAmount()
        advanceUntilIdle()
        assertNull(screen.state.amount)
        val made = screen.server.made.single()
        assertEquals("Oats", made.name)
        val row = screen.state.draft.rows.single()
        assertEquals(screen.state.ingredients!!.single { it.name == "Oats" }.id, row.ingredientId)
    }

    @Test
    fun aRowsAmountIsChangedInGramsAndInItsOwnUnitAndARowIsRemovedInItsSheet() = runTest {
        val screen = adding()
        screen.server.read = listOf(oil.id, rice.id)
        screen.state.load()
        screen.state.paste("2 el olijfolie\n200 g rice")
        advanceUntilIdle()
        val (oilRow, riceRow) = screen.state.draft.rows
        assertEquals(TBSP_G + 100, screen.numbers().perServing.kcal, 1e-6)

        // The oil opens in its own unit and counts in it; one more is 3 tbsp, and the recipe keeps reading so.
        screen.state.openRow(oilRow.key)
        assertEquals(listOf("2", "tbsp"), screen.state.amount!!.row.let { listOf(it.amount, it.unit) })
        assertTrue(screen.state.amount!!.changing)
        screen.state.changeAmount { it.more() }
        screen.state.confirmAmount()
        assertEquals(listOf("3", "tbsp"), screen.state.draft.rows[0].let { listOf(it.amount, it.unit) })
        assertEquals(1.5 * TBSP_G + 100, screen.numbers().perServing.kcal, 1e-6)

        // Grams chosen instead: 100 g of oil.
        screen.state.openRow(oilRow.key)
        screen.state.changeAmount { it.choosing(it.chips.first()) }
        screen.state.confirmAmount()
        assertEquals(listOf("100", "g"), screen.state.draft.rows[0].let { listOf(it.amount, it.unit) })
        assertEquals(150.0, screen.numbers().perServing.kcal, 1e-9)

        // The rice changed in grams, then the oil removed.
        screen.state.openRow(riceRow.key)
        screen.state.changeAmount { it.typing("300") }
        screen.state.confirmAmount()
        assertEquals("300", screen.state.draft.rows[1].amount)
        screen.state.openRow(oilRow.key)
        screen.state.removeAmountRow()
        assertEquals(listOf(riceRow.key), screen.state.draft.rows.map { it.key })
        assertEquals(150.0, screen.numbers().perServing.kcal, 1e-9)
        assertNull(screen.state.amount)
    }

    @Test
    fun aRowIsGivenAnotherFoodWithItsAmountKeptAndItsWordsClearedAndNothingChangesBeforeChangeTheAmount() = runTest {
        val screen = adding()
        screen.server.read = listOf(rice.id, oil.id)
        screen.state.load()
        screen.state.paste("200 g rice\n2 el olijfolie")
        advanceUntilIdle()
        val (riceRow, oilRow) = screen.state.draft.rows
        val before = screen.state.draft

        // "Another food" opens the search over the row's sheet; Cancel goes back to the sheet as it was.
        screen.state.openRow(riceRow.key)
        screen.state.anotherFood()
        assertTrue(screen.state.choosingAnother)
        screen.state.closeSheets()
        assertNull(screen.state.searching)
        assertEquals(riceRow, screen.state.amount!!.row)

        // The egg in the rice's place: 200 g stays, the recipe's words (issue 701: "rice") are cleared; the recipe changes only on "Change the amount".
        screen.state.anotherFood()
        screen.state.pick(Found.Mine(egg))
        val sheet = screen.state.amount!!
        assertEquals(listOf("200", "g", egg.name, egg.id), listOf(sheet.row.amount, sheet.row.unit, sheet.row.text, sheet.row.ingredientId))
        assertEquals(riceRow.key, sheet.row.key)
        assertEquals(before, screen.state.draft)
        screen.state.confirmAmount()
        assertEquals(listOf(egg.id, egg.name), screen.state.draft.rows[0].let { listOf(it.ingredientId, it.text) })
        assertEquals(listOf(oilRow), screen.state.draft.rows.drop(1))
        // 200 g of egg at 100 kcal per 100 g and the oil, in two servings.
        assertEquals(100 + TBSP_G, screen.numbers().perServing.kcal, 1e-6)
        assertFalse("linkText" in screen.server.asked, "the word is not linked to the new food, as the row's dialog did not")

        // A unit that still counts for the new food stays: 2 tbsp of oil given to the egg is 2 tbsp of egg.
        screen.state.openRow(oilRow.key)
        screen.state.anotherFood()
        screen.state.pick(Found.Mine(egg))
        assertEquals(listOf("2", "tbsp", egg.name), screen.state.amount!!.row.let { listOf(it.amount, it.unit, it.text) })
    }

    /** Issue 657: the recipe's own words of a row are changed in its sheet, saved with the recipe, and emptied are the food's name. */
    @Test
    fun aRowsOwnWordsChangedInItsSheetAreSavedAndCancelKeepsThemAndEmptiedTheyAreTheFoodsName() = runTest {
        val screen = adding()
        screen.server.read = listOf(rice.id, oil.id)
        screen.state.load()
        screen.state.paste("200 g rice\n2 el olijfolie")
        advanceUntilIdle()
        val (riceRow, oilRow) = screen.state.draft.rows

        // Typed, then cancelled: nothing changes.
        screen.state.openRow(riceRow.key)
        assertEquals("rice", screen.state.amount!!.shownWords)
        screen.state.changeAmount { it.naming("basmati, rinsed") }
        assertEquals("rice", screen.state.draft.rows[0].text, "not before Change the amount")
        screen.state.closeSheets()
        assertEquals(riceRow, screen.state.draft.rows[0])

        // Typed and changed; the oil emptied reads as its food's name.
        screen.state.openRow(riceRow.key)
        screen.state.changeAmount { it.naming("basmati, rinsed") }
        screen.state.confirmAmount()
        screen.state.openRow(oilRow.key)
        screen.state.changeAmount { it.naming("") }
        screen.state.confirmAmount()
        assertEquals(listOf("basmati, rinsed", "Olive oil"), screen.state.draft.rows.map { it.text })

        screen.state.save()
        advanceUntilIdle()
        val lines = screen.server.sent.single().lines!!
        assertEquals(listOf("basmati, rinsed", "Olive oil"), lines.map { it.text })
        assertEquals(listOf(rice.id, oil.id), lines.map { it.ingredientId })
        assertEquals(listOf(200.0 to "g", 2.0 to "tbsp"), lines.map { it.amount to it.unit })
    }

    @Test
    fun aRowIsMovedToAnotherGroupInItsSheet() = runTest {
        val screen = adding()
        screen.server.read = listOf(oil.id, rice.id)
        screen.state.load()
        screen.state.paste("# Sauce\n2 el olijfolie\n# Base\n200 g rice")
        advanceUntilIdle()
        assertEquals(listOf("Sauce", "Base"), screen.state.groupNames)
        val oilRow = screen.state.draft.rows.first()

        screen.state.openRow(oilRow.key)
        screen.state.changeAmount { it.inGroup("Base") }
        assertEquals("Sauce", screen.state.draft.rows.first().group, "not before Change the amount")
        screen.state.confirmAmount()
        assertEquals(listOf("Base", "Base"), screen.state.draft.rows.map { it.group })
        assertEquals(oilRow.key, screen.state.draft.rows.last().key, "the last row of its new group")

        screen.state.openRow(oilRow.key)
        screen.state.changeAmount { it.inGroup(null) }
        screen.state.confirmAmount()
        assertNull(screen.state.draft.rows.first().group, "without a group it stands above the first heading")
        assertEquals(oilRow.key, screen.state.draft.rows.first().key)
    }

    @Test
    fun aRecipeWithoutGroupsHasNoneToMoveTo() = runTest {
        val screen = adding()
        screen.server.read = listOf(rice.id)
        screen.state.load()
        screen.state.paste("200 g rice")
        advanceUntilIdle()
        assertEquals(emptyList(), screen.state.groupNames)
    }

    @Test
    fun aFoodOfTheFoodTableGivenToARowBecomesAnIngredientOnChangeTheAmount() = runTest {
        val screen = adding()
        screen.server.read = listOf(rice.id)
        screen.state.load()
        screen.state.paste("200 g rice")
        advanceUntilIdle()
        val row = screen.state.draft.rows.single()
        screen.state.openRow(row.key)
        screen.state.anotherFood()
        screen.state.pick(Found.NewFood(oats))
        assertEquals(emptyList(), screen.server.made, "nothing made before Change the amount")
        screen.state.confirmAmount()
        advanceUntilIdle()
        val made = screen.state.ingredients!!.single { it.name == "Oats" }
        assertEquals(listOf(made.id, "200"), screen.state.draft.rows.single().let { listOf(it.ingredientId, it.amount) })
        assertNull(screen.state.amount)
    }

    /** Issue 640: a pack of AH that the account has no food of, its values per 100 g, sold as a pack of 400 g. */
    private val beans = FoundProduct(
        "ah:4242", "Kidney beans", "AH", FoodBasis.PER_100_G, Nutrition(90.0, 7.0, 0.5, 0.1, 13.0, 1.0, 6.0, 10.0), pack = PackSize(grams = 400.0),
    )

    /** The search open with [word] typed, and the camera opened from it, allowed. */
    private fun Screen.scanning(word: String = "bea"): IngredientScan {
        state.openSearch()
        state.search(word)
        state.scanBarcode()
        return state.scan!!.also { it.cameraAnswered(true) }
    }

    @Test
    fun aBarcodeOfAnOwnFoodOpensItsAmountSheetAndOnlyAddToTheRecipeAddsIt() = runTest {
        val screen = adding()
        screen.server.ownBarcodes["8710000000017"] = egg
        screen.state.load()
        val camera = screen.scanning()
        assertNull(screen.state.amount)

        screen.state.scanned("8710000000017")
        assertTrue(camera.looking)
        assertFalse(camera.reading, "one barcode at a time")
        advanceUntilIdle()

        assertNull(screen.state.scan, "the camera gives way to the amount sheet")
        assertNull(screen.state.searching)
        assertEquals(egg, screen.state.amount!!.food)
        assertEquals(emptyList(), screen.state.draft.rows, "nothing is added before Add to the recipe")
        assertFalse(screen.server.asked.any { it.startsWith("productByBarcode") }, "the account's food needs no store")

        screen.state.confirmAmount()
        assertEquals(egg.id, screen.state.draft.rows.single().ingredientId)
        assertEquals(emptyList(), screen.server.made)
    }

    @Test
    fun aStoresProductBecomesAFoodOfTheAccountWithItsBarcodeOnlyWhenItIsAdded() = runTest {
        val screen = adding()
        screen.server.storeBarcodes["8710400000014"] = ProductLookup(beans)
        screen.state.load()
        screen.scanning()

        // Typed in place of the camera's reading, as where there is no camera.
        screen.state.scan!!.typeNumber()
        screen.state.typedBarcode("8710 4000 0001 4")
        advanceUntilIdle()

        val sheet = screen.state.amount!!
        assertEquals("Kidney beans", sheet.food.name)
        assertEquals(90.0, sheet.food.values!!.per100.kcal)
        assertTrue("pack" in sheet.chips.map { it.name }, "its pack is a portion to choose")
        assertEquals(emptyList(), screen.server.made, "the scan alone saves nothing")

        screen.state.changeAmount { it.typing("200") }
        screen.state.confirmAmount()
        advanceUntilIdle()

        val made = screen.server.made.single()
        assertEquals(listOf("Kidney beans", "8710400000014", "ah:4242"), listOf(made.name, made.barcode, made.label?.source))
        val row = screen.state.draft.rows.single()
        val food = screen.state.ingredients!!.single { it.name == "Kidney beans" }
        assertEquals(listOf(food.id, "200", "g"), listOf(row.ingredientId, row.amount, row.unit))
        // 200 g of 90 kcal per 100 g, in a recipe of two.
        assertEquals(90.0, screen.numbers().perServing.kcal, 1e-9)
    }

    @Test
    fun aStoresPackOfPiecesIsAddedPerPieceAndItsFoodKeepsTheWeightOfOne() = runTest {
        val screen = adding()
        // Jumbo's mini wraps as the barcode lookup gives them (issue 755): 8 in 232 g.
        screen.server.storeBarcodes["8726900008244"] = ProductLookup(
            FoundProduct(
                "jumbo:779649ZK", "Mini wraps", "Jumbo", FoodBasis.PER_100_G, Nutrition(282.0, 9.2, 5.4, 1.2, 46.0, 1.5, 6.2, 204.0),
                pack = PackSize(grams = 232.0), pieces = 8, piece = PackSize(grams = 29.0),
            ),
        )
        screen.state.load()
        screen.scanning(word = "wra")
        screen.state.scanned("8726900008244")
        advanceUntilIdle()

        val chip = screen.state.amount!!.chips.single { it.name == PIECE }
        assertEquals(29.0, chip.weight)
        screen.state.changeAmount { it.choosing(chip) }
        screen.state.confirmAmount()
        advanceUntilIdle()

        assertEquals(29.0, screen.server.made.single().gramsPerPiece)
        assertEquals(listOf("1", PIECE), screen.state.draft.rows.single().let { listOf(it.amount, it.unit) })
    }

    @Test
    fun aBarcodeNobodyKnowsAddsNothingAndTheSearchSaysSoWithItsWordKept() = runTest {
        val screen = adding()
        // A store's product without values cannot be counted either.
        screen.server.storeBarcodes["4000000000006"] = ProductLookup(FoundProduct("off:4000000000006", "Cola zero", pack = PackSize(ml = 330.0)))
        screen.state.load()
        for (code in listOf("8712345678906", "4000000000006")) {
            screen.scanning(word = "bea")
            screen.state.scanned(code)
            advanceUntilIdle()

            assertNull(screen.state.scan)
            assertEquals("bea", screen.state.searching, "back to the search, as it was")
            assertEquals(code, screen.state.unknownBarcode)
            assertNull(screen.state.amount)
            assertEquals(emptyList(), screen.state.draft.rows)
            assertEquals(emptyList(), screen.server.made)
        }
        screen.state.search("bean")
        assertNull(screen.state.unknownBarcode, "said until the search changes")
    }

    @Test
    fun aBarcodeOnlyOpenFoodFactsCouldHaveKnownOnAServerWithoutItIsUnknownAndKeepsItsWordAndBarcodeForTheNewProduct() = runTest {
        val screen = adding()
        screen.server.storeBarcodes["8712345678906"] = ProductLookup(problems = listOf(LookupProblem.OFF_NOT_CONFIGURED))
        screen.state.load()
        screen.scanning(word = "bea")
        screen.state.scanned("8712345678906")
        advanceUntilIdle()

        assertNull(screen.state.scan, "the camera closes")
        assertEquals("bea", screen.state.searching)
        assertEquals("8712345678906", screen.state.unknownBarcode)
        assertTrue(screen.state.unknownBarcodeNotAsked)
        assertEquals(emptyList(), screen.said, "nothing is said over the camera")
        val place = Json.decodeFromString(RecipeEditorState.Place.serializer(), Json.encodeToString(RecipeEditorState.Place.serializer(), screen.state.place))
        assertTrue(screen(screen.server, recipeId = null, place = place).state.unknownBarcodeNotAsked, "a turned phone keeps it")

        screen.state.openNewProduct()
        assertEquals("8712345678906", screen.state.newProductBarcode)

        // A store that could not be asked besides: a passing failure, said over the camera, which reads again.
        screen.state.productClosed()
        screen.state.openSearch()
        val again = screen.scanning(word = "bea")
        screen.server.storeBarcodes["8710400000014"] = ProductLookup(problems = listOf(LookupProblem.AH_FAILED, LookupProblem.OFF_NOT_CONFIGURED))
        screen.state.scanned("8710400000014")
        advanceUntilIdle()
        assertTrue(screen.state.scan === again)
        assertNull(screen.state.unknownBarcode)
        assertFalse(screen.state.unknownBarcodeNotAsked)
        assertEquals(1, screen.said.size)

        // The word changed after the message: it is gone.
        screen.scanning(word = "bea")
        screen.state.scanned("8712345678906")
        advanceUntilIdle()
        assertTrue(screen.state.unknownBarcodeNotAsked)
        screen.state.search("bean")
        assertFalse(screen.state.unknownBarcodeNotAsked)
    }

    @Test
    fun theProductFormOpenedFromTheMessageOfAnUnknownBarcodeCarriesItAndNoOtherDoes() = runTest {
        val screen = adding()
        screen.state.load()
        screen.scanning(word = "bea")
        screen.state.scanned("8712345678906")
        advanceUntilIdle()

        screen.state.openNewProduct()
        assertEquals("8712345678906", screen.state.newProductBarcode)
        val place = Json.decodeFromString(RecipeEditorState.Place.serializer(), Json.encodeToString(RecipeEditorState.Place.serializer(), screen.state.place))
        assertEquals("8712345678906", screen(screen.server, recipeId = null, place = place).state.newProductBarcode, "a turned phone keeps it")
        screen.state.productClosed()
        assertNull(screen.state.newProductBarcode)

        // The word changed after the message: it is gone, and so is the barcode.
        screen.state.openSearch()
        screen.scanning(word = "bea")
        screen.state.scanned("8712345678906")
        advanceUntilIdle()
        screen.state.search("bean")
        screen.state.openNewProduct()
        assertNull(screen.state.newProductBarcode)

        // A search that found nothing, with no scan.
        screen.state.openSearch()
        screen.state.search("zzyzx")
        screen.state.openNewProduct()
        assertNull(screen.state.newProductBarcode)
    }

    @Test
    fun closingTheCameraGoesBackToTheSearchAsItWasAndALookupThatFailedIsSaidWithTheCameraReadingAgain() = runTest {
        val screen = adding()
        screen.state.load()
        screen.scanning(word = "kidney")
        screen.state.closeScan()
        assertNull(screen.state.scan)
        assertEquals("kidney", screen.state.searching)

        val camera = screen.scanning(word = "kidney")
        screen.server.failing["scannedFood 8710400000014"] = IOException("offline")
        screen.state.scanned("8710400000014")
        advanceUntilIdle()
        assertTrue(screen.state.scan === camera, "the camera stays")
        assertTrue(camera.reading)
        assertNull(camera.lastRead)
        assertEquals(1, screen.said.size)

        // A store that could not be asked is no product nobody knows.
        screen.server.storeBarcodes["8710400000014"] = ProductLookup(problems = listOf(LookupProblem.AH_FAILED))
        screen.server.failing.clear()
        screen.state.scanned("8710400000014")
        advanceUntilIdle()
        assertTrue(screen.state.scan === camera)
        assertNull(screen.state.unknownBarcode)
        assertEquals(2, screen.said.size)

        // Closed while it looks up: what it finds comes too late and opens nothing.
        screen.server.ownBarcodes["8710400000014"] = egg
        screen.state.scanned("8710400000014")
        screen.state.closeScan()
        advanceUntilIdle()
        assertNull(screen.state.amount)
        assertEquals("kidney", screen.state.searching)
    }

    @Test
    fun aPackScannedForAnotherFoodComesBackToTheRowsSheet() = runTest {
        val screen = adding()
        screen.server.read = listOf(rice.id)
        screen.server.storeBarcodes["8710400000014"] = ProductLookup(beans)
        screen.state.load()
        screen.state.paste("200 g rice")
        advanceUntilIdle()
        screen.state.openRow(screen.state.draft.rows.single().key)
        screen.state.anotherFood()
        screen.state.scanBarcode()
        screen.state.scan!!.cameraAnswered(true)
        screen.state.scanned("8710400000014")
        advanceUntilIdle()

        val sheet = screen.state.amount!!
        assertTrue(sheet.changing)
        assertEquals(listOf("Kidney beans", "200"), listOf(sheet.food.name, sheet.row.amount))
        assertEquals(emptyList(), screen.server.made)
        screen.state.confirmAmount()
        advanceUntilIdle()
        val made = screen.state.ingredients!!.single { it.name == "Kidney beans" }
        assertEquals(made.id, screen.state.draft.rows.single().ingredientId)
    }

    @Test
    fun theCameraOpenFromTheSearchIsKeptOverARecreatedActivityWithARefusal() = runTest {
        val screen = adding()
        screen.state.load()
        screen.scanning(word = "bea").cameraAnswered(false)
        val place = Json.decodeFromString(RecipeEditorState.Place.serializer(), Json.encodeToString(RecipeEditorState.Place.serializer(), screen.state.place))
        val back = screen(screen.server, recipeId = null, place = place)
        assertEquals("bea", back.state.searching)
        assertEquals(CameraAccess.REFUSED, back.state.scan!!.camera, "a turn of the phone does not ask again")
    }

    @Test
    fun aStoresProductIsNamedAsNoOtherFoodAndOneThatCannotBeCountedIsNone() {
        val catalogue = listOf(Ingredient(7, "kidney beans", null, null, null, null, null, false))
        val input = scannedProduct(beans, "8710400000014", catalogue, Strings.English)!!
        assertEquals("Kidney beans (2)", input.name)
        assertEquals(listOf("pack"), input.portions!!.map { it.name })
        assertNull(scannedProduct(beans.copy(basis = null), "1", emptyList(), Strings.English), "per what is not known")
        assertNull(scannedProduct(beans.copy(per100 = beans.per100.copy(kcal = null)), "1", emptyList(), Strings.English), "no kcal")
    }

    /** Issue 682: a store's product of the comparison, as the server lists it: Jumbo's wraps with their barcode, pack and piece. */
    private val wraps = ComparedProduct(
        Store.JUMBO, "778049ZK", "Jumbo Low carb wraps", "Jumbo", "4 stuks", 2.29, ean = "8718452012345",
        basis = FoodBasis.PER_100_G, per100 = Nutrition(214.0, 14.0, 8.0, null, 9.0, null, 21.0, null),
        pack = PackSize(grams = 160.0), pieces = 4, piece = PackSize(grams = 40.0), fetchedAt = "2026-12-17T09:00:00Z",
    )

    @Test
    fun theComparisonOpensWithTheWordTypedWithoutItsAmountAndBackKeepsTheWord() = runTest {
        val screen = adding()
        screen.state.load()
        assertNull(screen.state.compareWord, "no search sheet, no band")
        screen.state.openSearch()
        assertNull(screen.state.compareWord, "nothing typed yet")
        screen.state.search("t")
        assertNull(screen.state.compareWord, "one letter asks the stores nothing")
        screen.state.compare()
        assertNull(screen.state.comparing)

        screen.state.search("200 g  tortilla wraps")
        assertEquals("tortilla wraps", screen.state.compareWord)
        screen.state.compare()
        assertEquals("tortilla wraps", screen.state.comparing, "the words, not the amount")
        assertEquals("200 g  tortilla wraps", screen.state.searching, "the sheet waits under it")
        val place = Json.decodeFromString(RecipeEditorState.Place.serializer(), Json.encodeToString(RecipeEditorState.Place.serializer(), screen.state.place))
        assertEquals("tortilla wraps", screen(screen.server, recipeId = null, place = place).state.comparing, "a turned phone keeps it open")

        screen.state.closeCompare()
        assertNull(screen.state.comparing)
        assertEquals("200 g  tortilla wraps", screen.state.searching, "Back is the search with its word")
        assertNull(screen.state.amount)
        assertEquals(emptyList(), screen.server.made)
    }

    @Test
    fun useInTheRecipeOpensTheProductsAmountSheetAndOnlyAddToTheRecipeSavesIt() = runTest {
        val screen = adding()
        screen.state.load()
        screen.state.openSearch()
        screen.state.search("200 g tortilla wraps")
        screen.state.compare()

        screen.state.useCompared(wraps, savedFood = null)
        assertNull(screen.state.comparing, "the comparison gives way to the amount sheet")
        assertNull(screen.state.searching)
        val sheet = screen.state.amount!!
        assertEquals("Jumbo Low carb wraps", sheet.food.name)
        assertEquals(listOf("200", "g"), listOf(sheet.row.amount, sheet.row.unit), "in the amount typed with the word")
        assertEquals(emptyList(), screen.server.made, "nothing is saved before Add to the recipe")
        assertEquals(emptyList(), screen.state.draft.rows)

        screen.state.confirmAmount()
        advanceUntilIdle()
        val made = screen.server.made.single()
        assertEquals(listOf("Jumbo Low carb wraps", "8718452012345", 40.0), listOf(made.name, made.barcode, made.gramsPerPiece))
        assertEquals(214.0, made.label!!.per100.kcal)
        assertTrue("pack" in made.portions.orEmpty().map { it.name }, "its pack is a portion")
        val row = screen.state.draft.rows.single()
        assertEquals(screen.state.ingredients!!.single { it.name == "Jumbo Low carb wraps" }.id, row.ingredientId)
        assertNull(screen.state.amount)
    }

    @Test
    fun aProductSavedFromTheComparisonIsThatFoodAndOneThatCannotBeCountedOpensNothing() = runTest {
        val screen = adding()
        screen.state.load()
        screen.state.openSearch()
        screen.state.search("tortilla")
        screen.state.compare()

        // Without values: the comparison stays.
        screen.state.useCompared(wraps.copy(basis = null), savedFood = null)
        assertEquals("tortilla", screen.state.comparing)
        assertNull(screen.state.amount)

        // Saved from the comparison meanwhile: the editor reads the account's foods again and adds that one, no second.
        val saved = Ingredient(77, "Jumbo Low carb wraps", null, 40.0, null, null, null, false)
        screen.server.catalogue = screen.server.catalogue + saved
        screen.state.useCompared(wraps, savedFood = saved.id)
        advanceUntilIdle()
        assertNull(screen.state.comparing)
        assertEquals(saved, screen.state.amount!!.food)
        screen.state.confirmAmount()
        advanceUntilIdle()
        assertEquals(saved.id, screen.state.draft.rows.single().ingredientId)
        assertEquals(emptyList(), screen.server.made)
    }

    /**
     * Issue 715: a product the server says is one of the account's foods already ([ComparedProduct.ingredientId]), saved in
     * an earlier visit, is that food when "Use in the recipe" is pressed, as the comparison hands it over ([CompareState.foodOf]):
     * the row is that food's, and no food is made.
     */
    @Test
    fun useInTheRecipeOnAProductAlreadyAmongTheFoodsAddsThatFoodAndMakesNone() = runTest {
        val known = Ingredient(
            77, "Jumbo Low carb wraps", null, 40.0, null, null, null, false,
            label = LabelNutrition(FoodBasis.PER_100_G, wraps.per100, source = "jumbo:778049ZK"),
        )
        val screen = newRecipe(FakeServer(null, listOf(rice, oil, egg, known)))
        screen.state.draft = RecipeDraft(title = "Bowl", servings = "2")
        screen.state.load()
        advanceUntilIdle()
        screen.state.openSearch()
        screen.state.search("200 g tortilla wraps")
        screen.state.compare()

        val comparison = comparisonAnswering(listOf(wraps.copy(ingredientId = known.id)))
        val product = comparison.listed.single()
        assertNull(comparison.saved[product.key], "not saved in this visit")
        screen.state.useCompared(product, comparison.foodOf(product))
        advanceUntilIdle()
        assertNull(screen.state.comparing)
        assertEquals(known, screen.state.amount!!.food)
        screen.state.confirmAmount()
        advanceUntilIdle()
        assertEquals(known.id, screen.state.draft.rows.single().ingredientId)
        assertEquals(emptyList(), screen.server.made, "no second food")
        assertFalse("createIngredient" in screen.server.asked)
    }

    /** Issue 721: the foods cannot be read again, so a marked product is not made a second food: a notice, nothing added. */
    @Test
    fun aProductAmongTheFoodsWhenTheFoodsCannotBeReadAgainAddsNothingAndSaysSo() = runTest {
        val screen = adding()
        screen.state.load()
        screen.state.openSearch()
        screen.state.search("wraps")
        screen.state.compare()
        screen.server.failing["ingredients"] = IOException("offline")

        screen.state.useCompared(wraps, savedFood = 77)
        advanceUntilIdle()
        assertEquals("wraps", screen.state.comparing, "the comparison stays")
        assertNull(screen.state.amount)
        assertEquals(emptyList(), screen.server.made)
        assertFalse("createIngredient" in screen.server.asked)
        assertEquals(1, screen.said.size)
        assertTrue(screen.said.single().startsWith("That product is one of your foods, but your foods could not be fetched"), screen.said.single())

        // Later the foods read: the food is there, and it is added.
        screen.server.failing.clear()
        val saved = Ingredient(77, "Jumbo Low carb wraps", null, 40.0, null, null, null, false)
        screen.server.catalogue = screen.server.catalogue + saved
        screen.state.useCompared(wraps, savedFood = 77)
        advanceUntilIdle()
        assertEquals(saved, screen.state.amount!!.food)
    }

    /** Issue 721: the marked food was deleted since: with values the product is a new food again, without a notice says it cannot be counted. */
    @Test
    fun aProductWhoseFoodWasDeletedIsANewFoodWithValuesAndANoticeWithout() = runTest {
        val screen = adding()
        screen.state.load()
        screen.state.openSearch()
        screen.state.search("wraps")
        screen.state.compare()

        screen.state.useCompared(wraps.copy(basis = null), savedFood = 77)
        advanceUntilIdle()
        assertEquals("wraps", screen.state.comparing, "not closed with nothing")
        assertNull(screen.state.amount)
        assertEquals(1, screen.said.size)
        assertTrue(screen.said.single().contains("cannot be counted"), screen.said.single())

        screen.state.useCompared(wraps, savedFood = 77)
        advanceUntilIdle()
        assertNull(screen.state.comparing)
        assertEquals("Jumbo Low carb wraps", screen.state.amount!!.food.name)
        assertEquals(emptyList(), screen.server.made, "made only when it is added")
    }

    /** The comparison of "wraps", whose stores answered [products] (Jumbo's), as the recipe opened it. */
    private fun TestScope.comparisonAnswering(products: List<ComparedProduct>): CompareState {
        val server = object : CompareServer {
            override suspend fun compare(word: String, store: Store) =
                ProductComparison(word, products.filter { it.store == store }, listOf(StoreSearch(store, "2026-12-17T09:00:00Z")))
            override suspend fun ingredients() = error("the comparison saves nothing here")
            override suspend fun createIngredient(input: IngredientInput) = error("the comparison saves nothing here")
            override suspend fun judge(store: Store, id: String, verdict: ProductVerdict?) = Unit
        }
        val state = CompareState(server, this, { Strings.English }, {}, CompareState.Place(typed = "wraps", word = "wraps"))
        state.ask()
        runCurrent()
        return state
    }

    @Test
    fun aProductOfTheComparisonForAnotherFoodComesBackToTheRowsSheet() = runTest {
        val screen = adding()
        screen.server.read = listOf(rice.id)
        screen.state.load()
        screen.state.paste("200 g rice")
        advanceUntilIdle()
        screen.state.openRow(screen.state.draft.rows.single().key)
        screen.state.anotherFood()
        screen.state.search("wraps")
        screen.state.compare()
        assertEquals("wraps", screen.state.comparing, "the search of Another food has the band too")

        screen.state.useCompared(wraps, savedFood = null)
        val sheet = screen.state.amount!!
        assertTrue(sheet.changing)
        assertEquals(listOf("Jumbo Low carb wraps", "200"), listOf(sheet.food.name, sheet.row.amount))
        assertEquals(emptyList(), screen.server.made)
        screen.state.confirmAmount()
        advanceUntilIdle()
        assertEquals(screen.state.ingredients!!.single { it.name == "Jumbo Low carb wraps" }.id, screen.state.draft.rows.single().ingredientId)
    }

    @Test
    fun aSheetCancelledChangesNothing() = runTest {
        val screen = adding()
        screen.server.read = listOf(rice.id)
        screen.state.load()
        screen.state.paste("200 g rice")
        advanceUntilIdle()
        val before = screen.state.draft
        screen.state.openRow(before.rows.single().key)
        screen.state.changeAmount { it.typing("900") }
        screen.state.closeSheets()
        assertEquals(before, screen.state.draft)
        screen.state.openSearch()
        screen.state.pick(Found.Mine(egg))
        screen.state.closeSheets()
        assertEquals(before, screen.state.draft)
    }

    @Test
    fun theFoodsUsedLatelyAreListedInTheServersOrderAsTheSearchOpensWithoutAFoodGoneFromTheCatalogue() = runTest {
        val screen = adding()
        screen.server.usedLately = listOf(UsedFood(egg.id, "Egg"), UsedFood(99, "Gone"), UsedFood(rice.id, "Rice"), UsedFood(oil.id, "Olive oil"))
        screen.state.load()
        assertFalse("usedLately" in screen.server.asked, "not before the search opens")
        screen.state.openSearch()
        advanceUntilIdle()
        assertEquals(listOf(egg, rice, oil), screen.state.usedLately)

        // A server that does not have them yet: the search is whole without them, and nothing is said.
        val older = adding()
        older.server.failing["usedLately"] = IOException("404")
        older.state.load()
        older.state.openSearch()
        advanceUntilIdle()
        assertEquals(emptyList(), older.state.usedLately)
        assertEquals(emptyList(), older.said)
    }

    @Test
    fun anOpenSheetWithWhatIsTypedInItIsKeptOverARecreatedActivity() = runTest {
        val screen = adding()
        screen.state.load()
        screen.state.openSearch()
        screen.state.search("2 el olijfolie")
        fun again(from: Screen) = screen(from.server, recipeId = null, place = Json.decodeFromString(RecipeEditorState.Place.serializer(), Json.encodeToString(RecipeEditorState.Place.serializer(), from.state.place)))
        assertEquals("2 el olijfolie", again(screen).state.searching)

        screen.state.pick(Found.Mine(rice))
        screen.state.changeAmount { it.typing("175") }
        val back = again(screen)
        assertEquals("175", back.state.amount!!.row.amount)
        assertEquals(rice, back.state.amount!!.food)

        // "Another food" open over a row's sheet, with a word typed.
        screen.state.confirmAmount()
        screen.state.openRow(screen.state.draft.rows.single().key)
        screen.state.anotherFood()
        screen.state.search("eg")
        val over = again(screen)
        assertTrue(over.state.choosingAnother)
        assertEquals("eg", over.state.searching)
        assertEquals("175", over.state.amount!!.row.amount)

        // The recipe's own words half typed in a row's sheet (issue 657).
        screen.state.closeSheets()
        screen.state.changeAmount { it.naming("long grain, ") }
        assertEquals("long grain, ", again(screen).state.amount!!.shownWords)
    }

    @Test
    fun theAccountsCalorieTargetIsReadBesideTheRestForTheLineOfTheDay() = runTest {
        val server = FakeServer(null, listOf(rice)).also { it.dayKcal = 2100 }
        val screen = newRecipe(server)
        screen.state.load()
        assertTrue(screen.state.ready, "the editor does not wait for it")
        advanceUntilIdle()

        assertEquals(2100, screen.state.dayKcal)
        assertEquals(1, server.profileReads)
    }

    @Test
    fun anAccountWithoutATargetOrWhoseProfileCouldNotBeReadHasNoLineOfTheDayAndNothingIsSaid() = runTest {
        val none = newRecipe()
        none.state.load()
        advanceUntilIdle()
        assertNull(none.state.dayKcal)

        val server = FakeServer(null, listOf(rice)).also { it.dayKcal = 2100; it.failing["profile"] = IOException("offline") }
        val failed = newRecipe(server)
        failed.state.load()
        advanceUntilIdle()
        assertNull(failed.state.dayKcal)
        assertEquals(emptyList(), failed.said)
        assertTrue(failed.state.ready)
    }

    @Test
    fun wholeRecipeChosenIsKeptOverARecreatedActivity() = runTest {
        val screen = ready()
        assertFalse(screen.state.wholeRecipe, "one serving first")
        screen.state.wholeRecipe = true

        val back = screen(screen.server, recipeId = null, place = Json.decodeFromString(RecipeEditorState.Place.serializer(), Json.encodeToString(RecipeEditorState.Place.serializer(), screen.state.place)))

        assertTrue(back.state.wholeRecipe)
    }

    @Test
    fun theServingsStayWithinOneToAHundred() {
        assertEquals("1", RecipeDraft(servings = "1").stepServings(-1).servings)
        assertEquals("100", RecipeDraft(servings = "100").stepServings(1).servings)
        assertEquals("2", RecipeDraft(servings = "").stepServings(1).servings, "none read as 1")
    }

    @Test
    fun aRecipeWithGroupsAndTagsIsOpenedAndSavedWithoutLosingThem() = runTest {
        val lines = "```ingredients\n# Stew\n200 | g | rice\n# To serve\n1 | tbsp | rice\n```"
        val held = stew.copy(
            summary = stew.summary.copy(tags = listOf("quick", "meal prep")),
            ingredients = HugoRecipeParser().parse("x.md", lines).ingredients.map { MappedLine(it, rice.id, rice.name, null) },
        )
        val screen = screen(FakeServer(held, listOf(rice)), recipeId = 9)
        screen.state.load()

        screen.state.save()
        advanceUntilIdle()

        val sent = screen.server.sent.single()
        assertEquals(listOf("quick", "meal prep"), sent.tags)
        assertEquals(listOf("Stew", "To serve"), sent.lines!!.map { it.group })
        assertEquals(listOf<Long?>(9), screen.saved)
    }

    /** A recipe that can be saved: a name, and a row of rice. */
    private fun TestScope.ready(server: FakeServer = FakeServer(null, listOf(rice))): Screen {
        val screen = newRecipe(server)
        screen.state.draft = RecipeDraft(title = "Rice pudding").pasting(PlainLines.read("200 g rice"), listOf(rice.id))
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

    /** [ready] with "New group" pressed and nothing added under it: the heading "Sauce" has no ingredient. */
    private fun TestScope.withEmptyGroup(): Screen = ready().also { it.state.draft = it.state.draft.startingGroup("Sauce") }

    /** [ready] with "New group" pressed twice in a row, each time with nothing added under the one before. */
    private fun TestScope.withTwoEmptyGroups(): Screen = ready().also { it.state.draft = it.state.draft.startingGroup("Sauce").startingGroup("To serve") }

    @Test
    fun aSaveWithAnEmptyGroupNamesItAndSavesNothingYet() = runTest {
        val screen = withEmptyGroup()

        screen.state.save()
        advanceUntilIdle()

        assertEquals(listOf("Sauce"), screen.state.askingAbout)
        assertEquals(emptyList(), screen.server.asked)
        assertFalse(screen.state.saving)
    }

    @Test
    fun goingBackKeepsTheEmptyGroupAndTheDraftAsTheyWere() = runTest {
        val screen = withEmptyGroup()
        val before = screen.state.draft
        screen.state.save()

        screen.state.keepEditing()
        advanceUntilIdle()

        assertEquals(emptyList(), screen.state.askingAbout)
        assertEquals(before, screen.state.draft)
        assertEquals(emptyList(), screen.server.asked)
    }

    @Test
    fun savingAnywaySavesTheRecipeWithoutTheEmptyGroup() = runTest {
        val screen = withEmptyGroup()
        screen.state.save()

        screen.state.saveWithoutThem()
        advanceUntilIdle()

        assertEquals(listOf("createRecipe"), screen.server.asked)
        assertEquals(listOf<String?>(null), screen.server.sent.single().lines!!.map { it.group })
        assertEquals(emptyList(), screen.state.askingAbout)
        assertEquals(listOf<Long?>(30), screen.saved)
    }

    @Test
    fun aGroupWithAnIngredientIsNotAskedAbout() = runTest {
        val screen = ready()
        screen.state.draft = screen.state.draft.copy(rows = screen.state.draft.rows.map { it.copy(group = "Sauce") }).startingGroup("Sauce")

        screen.state.save()
        advanceUntilIdle()

        assertEquals(emptyList(), screen.state.askingAbout)
        assertEquals(listOf("createRecipe"), screen.server.asked)
    }

    @Test
    fun aGroupWhoseRowsWereAllRemovedIsEmptyToo() = runTest {
        val screen = ready()
        val row = screen.state.draft.rows.single()
        screen.state.draft = screen.state.draft.changing(row.key) { it.copy(group = "Sauce") }
        screen.state.draft = screen.state.draft.removing(row.key)

        assertEquals(listOf("Sauce"), screen.state.draft.emptyGroups)
    }

    @Test
    fun twoGroupsMadeInARowAreBothInTheDraftAndSaveAsksAboutBoth() = runTest {
        val screen = withTwoEmptyGroups()

        screen.state.save()
        advanceUntilIdle()

        assertEquals(listOf("Sauce", "To serve"), screen.state.draft.emptyGroups)
        assertEquals(listOf("Sauce", "To serve"), screen.state.askingAbout)
        assertEquals(emptyList(), screen.server.asked)
    }

    @Test
    fun keepingEditingKeepsBothEmptyGroups() = runTest {
        val screen = withTwoEmptyGroups()
        val before = screen.state.draft
        screen.state.save()

        screen.state.keepEditing()

        assertEquals(before, screen.state.draft)
        assertEquals(listOf("Sauce", "To serve"), screen.state.draft.emptyGroups)
    }

    @Test
    fun savingAnywaySavesWithoutEitherEmptyGroup() = runTest {
        val screen = withTwoEmptyGroups()
        screen.state.save()

        screen.state.saveWithoutThem()
        advanceUntilIdle()

        assertEquals(listOf<String?>(null), screen.server.sent.single().lines!!.map { it.group })
        assertEquals(emptyList(), screen.state.askingAbout)
        assertEquals(listOf<Long?>(30), screen.saved)
    }

    @Test
    fun anEmptyGroupRenamedKeepsItsPlaceAndRenamedToNothingIsGone() = runTest {
        val screen = withTwoEmptyGroups()

        screen.state.draft = screen.state.draft.renaming("Sauce", "Gravy")
        assertEquals(listOf("Gravy", "To serve"), screen.state.draft.emptyGroups)

        screen.state.draft = screen.state.draft.renaming("Gravy", " ")
        assertEquals(listOf("To serve"), screen.state.draft.emptyGroups)
    }

    @Test
    fun aGroupOfALoadedRecipeRemovedIsAnUnsavedChangeAndSavesItsLinesWithoutAGroup() = runTest {
        val grouped = stew.copy(
            ingredients = HugoRecipeParser().parse("x.md", "```ingredients\n# Sauce\n200 | g | rice\n100 | g | rice\n```").ingredients
                .map { MappedLine(it, rice.id, rice.name, null) },
        )
        val screen = screen(FakeServer(grouped, listOf(rice)), recipeId = 9)
        screen.state.load()
        assertEquals(listOf("Sauce", "Sauce"), screen.state.draft.rows.map { it.group })

        screen.state.draft = screen.state.draft.ungrouping("Sauce")

        // The leave guard compares the draft with the baseline: "Discard your changes?" asks.
        assertNotEquals(screen.state.baseline, screen.state.draft)
        screen.state.save()
        advanceUntilIdle()
        assertEquals(listOf("ingredients", "recipe 9", "updateRecipe 9"), screen.server.asked)
        assertEquals(listOf<String?>(null, null), screen.server.sent.single().lines!!.map { it.group })
        assertEquals(listOf(200.0, 100.0), screen.server.sent.single().lines!!.map { it.amount })
    }

    @Test
    fun emptyGroupsSurviveARecreatedActivityAndCountAsAnUnsavedChange() = runTest {
        val screen = withTwoEmptyGroups()
        val before = screen.state.draft.withoutEmptyGroups()

        val back = screen(screen.server, recipeId = null, place = Json.decodeFromString(RecipeEditorState.Place.serializer(), Json.encodeToString(RecipeEditorState.Place.serializer(), screen.state.place)))

        assertEquals(listOf("Sauce", "To serve"), back.state.draft.emptyGroups)
        assertEquals("To serve", back.state.draft.addingTo)
        // The leave guard compares the draft with the baseline: a new empty group alone makes them differ.
        assertNotEquals(before, back.state.draft)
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
    fun aRecipeRenamedAndSavedSendsTheMealTypesTheServerHolds() = runTest {
        // The editor shows neither the meal types nor the rotation, but the server holds both and a save must not reset them.
        val held = stew.copy(summary = stew.summary.copy(mealSlots = listOf(MealSlot.LUNCH, MealSlot.SNACK), inRotation = false))
        val screen = screen(FakeServer(held, listOf(rice)), recipeId = 9)
        screen.state.load()
        screen.state.draft = screen.state.draft.copy(title = "Better stew")

        screen.state.save()
        advanceUntilIdle()

        val sent = screen.server.sent.single()
        assertEquals("Better stew", sent.title)
        assertEquals(listOf(MealSlot.LUNCH, MealSlot.SNACK), sent.mealSlots)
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

    /** The sample text of the paste screen in `docs/design/recipes-ux/New.dc.html`. */
    private val designSample = """
        Coconut chicken with spinach
        Serves 2 · 50 min

        700 g chicken thigh fillet
        400 ml coconut milk
        300 g spinach
        1 lemon, juiced
        1 bunch coriander

        Brown the chicken in a heavy pan.
        Add the coconut milk and the lemon juice, cover and cook gently for 40 minutes.
        Stir in the spinach until it wilts.
    """.trimIndent()

    @Test
    fun aCopyOfARecipeOpensUnsavedSoNothingIsSentUntilSaveAndSaveMakesOneNewRecipe() = runTest {
        val copy = stew.copyDraft()
        val server = FakeServer(null, listOf(rice))
        val screen = screen(server, place = RecipeEditorState.Place.newRecipe(copied = copy))

        screen.state.load()

        assertEquals(listOf("ingredients"), server.asked, "opening it sends nothing")
        assertTrue(screen.state.ready)
        assertEquals("${stew.summary.title} (copy)", screen.state.draft.title)
        assertEquals(stew.summary.servings.toString(), screen.state.draft.servings)
        assertEquals(stew.instructions, screen.state.draft.instructions)
        assertEquals(stew.ingredients.map { it.line.item }, screen.state.draft.rows.map { it.text })
        assertEquals(stew.ingredients.map { it.ingredientId }, screen.state.draft.rows.map { it.ingredientId })
        assertTrue(screen.state.draft != screen.state.baseline, "unsaved, so leaving asks")

        screen.state.save()
        advanceUntilIdle()

        assertEquals(listOf("ingredients", "createRecipe"), server.asked)
        assertEquals(listOf<Long?>(30), screen.saved)
    }

    /** The editor as "Read it" opens it with [text]: a new recipe filled from the text ([RecipeEditorState.Place.pasted]). */
    private fun TestScope.pasted(text: String, server: FakeServer = FakeServer(null, listOf(rice))) =
        screen(server, place = RecipeEditorState.Place.newRecipe(RecipeReader.read(text)))

    @Test
    fun readItFillsTheEditorWithTheNameServingsStepsAndARowPerLineLookedUpAsTypedOnes() = runTest {
        val server = FakeServer(null, listOf(rice)).apply { read = listOf(rice.id, null, null, null, null) }
        val screen = pasted(designSample, server)
        assertFalse(screen.state.ready, "the rows are read first")

        screen.state.load()

        assertEquals(listOf("ingredients", "readLines 5"), server.asked)
        assertTrue(screen.state.ready)
        val draft = screen.state.draft
        assertEquals("Coconut chicken with spinach", draft.title)
        assertEquals("2", draft.servings)
        assertEquals("50" to 50, draft.time to draft.minutes, "the time field says it")
        assertEquals(
            "Brown the chicken in a heavy pan.\nAdd the coconut milk and the lemon juice, cover and cook gently for 40 minutes.\nStir in the spinach until it wilts.",
            draft.instructions,
        )
        assertEquals(
            listOf("700 g chicken thigh fillet", "400 ml coconut milk", "300 g spinach", "1 lemon, juiced", "1 bunch coriander"),
            draft.rows.map { "${it.amount} ${it.unit} ${it.text}".replace(" piece ", " ") },
        )
        assertEquals(listOf(rice.id, null, null, null, null), draft.rows.map { it.ingredientId }, "a food not known is to choose, as for a typed line")
        assertEquals(emptyList(), screen.said)
    }

    @Test
    fun aReadRecipeIsNotSavedUntilSaveAndLeavingItIsLeavingUnsavedChanges() = runTest {
        val screen = pasted(designSample)
        screen.state.load()

        assertEquals(RecipeDraft(), screen.state.baseline, "a new recipe")
        assertTrue(screen.state.draft != screen.state.baseline, "what was read is unsaved")
        assertEquals(listOf("ingredients", "readLines 5"), screen.server.asked, "nothing is sent until Save")

        screen.state.save()
        advanceUntilIdle()
        assertEquals("Coconut chicken with spinach", screen.server.sent.single().title)
        assertEquals(2, screen.server.sent.single().servings)
    }

    /**
     * Issue 539: the answer of a chat assistant to the app's request, as its own "copy" or a long press copies it: a
     * sentence, the fixed form in a code fence with bold labels, and a sentence after it.
     */
    @Test
    fun anAnswerInTheFixedFormWithTextBeforeAndAfterItIsReadIntoTheDraft() = runTest {
        val answer = """
            Sure! Here's a recipe that uses the leek on offer:

            ```
            MEAL PLANNER RECIPE
            **Name:** Leek and potato soup
            **Serves:** 4
            **Time:** 35 min

            **Ingredients:**
            - 2 leek
            - 600 g potatoes
            - 1 l vegetable stock

            **Steps:**
            1. Slice the leeks and dice the potatoes.
            2. Simmer in the stock for 25 minutes, then blend.
            ```

            Each serving is about 250 kcal. Let me know if you want it creamier!
        """.trimIndent()
        val server = FakeServer(null, listOf(rice)).apply { read = listOf(null, null, null) }
        val screen = pasted(answer, server)

        screen.state.load()

        assertEquals(listOf("ingredients", "readLines 3"), server.asked)
        val draft = screen.state.draft
        assertEquals("Leek and potato soup", draft.title)
        assertEquals("4", draft.servings)
        assertEquals(35, draft.minutes)
        assertEquals(listOf("2 leek", "600 g potatoes", "1 l vegetable stock"), draft.rows.map { "${it.amount} ${it.unit} ${it.text}".replace(" piece ", " ") })
        assertEquals("1. Slice the leeks and dice the potatoes.\n2. Simmer in the stock for 25 minutes, then blend.", draft.instructions)
        assertTrue("kcal" !in draft.instructions, "the text after the form, with its kcal, is not read")
        assertTrue(draft != screen.state.baseline, "unsaved")
    }

    /** Issue 538: the time is typed in minutes, loaded with the recipe, and sent with every save: 0 when there is none. */
    @Test
    fun theTimeIsTypedInMinutesLoadedWithTheRecipeAndSentWithEverySave() = runTest {
        val screen = screen(FakeServer(stew.copy(summary = stew.summary.copy(minutes = 45)), listOf(rice)), recipeId = 9)
        screen.state.load()
        assertEquals("45", screen.state.draft.time)

        screen.state.draft = screen.state.draft.timing("1 h 30")
        assertEquals("130" to 130, screen.state.draft.time to screen.state.draft.minutes, "digits only")
        assertTrue(screen.state.draft != screen.state.baseline, "a changed time is unsaved")
        screen.state.draft = screen.state.draft.timing("123456")
        assertEquals("1234", screen.state.draft.time, "at most four digits, which the server takes")
        assertEquals(1234, screen.state.draft.input().minutes)

        screen.state.draft = screen.state.draft.timing("")
        assertNull(screen.state.draft.minutes)
        assertTrue(screen.state.draft.canSave, "a recipe needs no time")
        screen.state.save()
        advanceUntilIdle()
        assertEquals(listOf(0), screen.server.sent.map { it.minutes }, "0 takes the time away")
    }

    @Test
    fun aTimeOfZeroIsNoTime() {
        val draft = RecipeDraft().timing("0")
        assertEquals("0" to null, draft.time to draft.minutes)
        assertEquals(RecipeDraft().timing("").minutes, draft.minutes)
    }

    @Test
    fun aPastedTimeLongerThanARecipeCanSayIsLeftOut() = runTest {
        val screen = pasted("Bread\nTime: 200 hours\n500 g flour\nBake.")
        assertEquals("" to null, screen.state.draft.time to screen.state.draft.minutes)
    }

    @Test
    fun typeItInsteadOpensTheEmptyEditor() = runTest {
        val screen = screen(FakeServer(null, listOf(rice)), place = RecipeEditorState.Place.newRecipe(null))

        screen.state.load()

        assertEquals(RecipeEditorState.Place(RecipeDraft(), RecipeDraft(), null), RecipeEditorState.Place.newRecipe(null))
        assertEquals(listOf("ingredients"), screen.server.asked)
        assertEquals(RecipeDraft(), screen.state.draft)
        assertTrue(screen.state.ready)
    }

    @Test
    fun aTextWithoutIngredientsOpensTheEditorWithTheTextAsTheStepsAndSaysSoOnce() = runTest {
        val text = "Toast with butter\nToast the bread.\nPut butter on it."
        val screen = pasted(text)

        screen.state.load()
        advanceUntilIdle()

        assertEquals(listOf("ingredients"), screen.server.asked, "no lines to look up")
        assertTrue(screen.state.ready)
        assertEquals(text, screen.state.draft.instructions)
        assertEquals("", screen.state.draft.title, "no name is guessed")
        assertEquals(emptyList(), screen.state.draft.rows)
        assertEquals(listOf("No ingredients were found in the text: all of it is in the steps."), screen.said)

        // Not again over a re-created activity.
        val back = screen(screen.server, place = screen.state.place)
        back.state.load()
        advanceUntilIdle()
        assertEquals(emptyList(), back.said)
    }

    @Test
    fun linesStillToLookUpAreLookedUpByTheEditorARecreatedActivityMakes() = runTest {
        val server = FakeServer(null, listOf(rice)).apply { read = listOf(rice.id) }
        val first = pasted("Rice\n200 g rice\nBoil it.", server)
        // The activity is made again before the first one had the lines read.
        val back = screen(server, place = first.state.place)

        back.state.load()

        assertEquals(listOf(rice.id), back.state.draft.rows.map { it.ingredientId })
        assertNull(back.state.place.toRead)
    }

    @Test
    fun aFailedLookupStillOpensTheEditorWithEveryLineAsARowToChooseTheFoodOf() = runTest {
        val server = FakeServer(null, listOf(rice)).apply { failing["readLines 5"] = IOException("offline") }
        val screen = pasted(designSample, server)

        screen.state.load()
        advanceUntilIdle()

        assertTrue(screen.state.ready)
        assertEquals(5, screen.state.draft.rows.size)
        assertTrue(screen.state.draft.rows.all { it.ingredientId == null })
        assertEquals(1, screen.said.size)
    }

    @Test
    fun aPastedRecipesStepsArriveAsRows() = runTest {
        val screen = pasted(designSample)
        assertEquals(
            listOf(
                "Brown the chicken in a heavy pan.",
                "Add the coconut milk and the lemon juice, cover and cook gently for 40 minutes.",
                "Stir in the spinach until it wilts.",
            ),
            screen.state.draft.steps.map { it.text },
        )
    }

    /** Issue 641: a step pressed opens; it moves with "Move up", is typed in place, and is removed; "Add" adds the next. */
    @Test
    fun aStepIsAddedOpenedMovedChangedAndRemovedAndTheOpenOneFollowsIt() = runTest {
        val screen = newRecipe()
        screen.state.load()
        val state = screen.state
        assertFalse(state.addStep("  "), "no words, no step")
        assertTrue(state.addStep("Brown the chicken."))
        assertTrue(state.addStep("Stir in the spinach."))
        assertTrue(state.addStep("Add the coconut milk."))
        assertEquals("1. Brown the chicken.\n2. Stir in the spinach.\n3. Add the coconut milk.", state.draft.instructionsText)

        state.pressStep(2)
        assertEquals(2, state.openStep)
        state.moveStep(-1)
        assertEquals(1, state.openStep, "the open step moved with its words")
        assertEquals("1. Brown the chicken.\n2. Add the coconut milk.\n3. Stir in the spinach.", state.draft.instructionsText)
        state.typeStep("Add the coconut milk, cover and cook.")
        assertEquals("Add the coconut milk, cover and cook.", state.draft.steps[1].text)
        state.pressStep(1)
        assertNull(state.openStep, "a second press closes it")

        state.pressStep(0)
        state.removeStep()
        assertNull(state.openStep)
        assertEquals("1. Add the coconut milk, cover and cook.\n2. Stir in the spinach.", state.draft.instructionsText)
    }

    @Test
    fun aStepWhoseWordsWereAllTakenOutGoesWhenItCloses() = runTest {
        val screen = newRecipe()
        screen.state.load()
        val state = screen.state
        state.addStep("One.")
        state.addStep("Two.")
        state.addStep("Three.")
        state.pressStep(0)
        state.typeStep("")
        assertEquals(3, state.draft.steps.size, "it stays while it is open")
        state.pressStep(2)
        assertEquals(listOf("Two.", "Three."), state.draft.steps.map { it.text })
        assertEquals(1, state.openStep, "the step pressed is the one open, one place up")
    }

    @Test
    fun theOpenStepAndItsWordsAreKeptInThePlace() = runTest {
        val screen = screen(FakeServer(stew, listOf(rice)), recipeId = 9)
        screen.state.load()
        screen.state.pressStep(0)
        screen.state.typeStep("Half typ")
        val place = screen.state.place
        val again = screen(FakeServer(stew, listOf(rice)), recipeId = 9, place = place)
        assertEquals(0, again.state.openStep)
        assertEquals("Half typ", again.state.draft.steps[0].text)
        assertTrue(again.state.draft != again.state.baseline, "a changed step is unsaved")
    }

    @Test
    fun aRecipeOpenedAndSavedWithoutAChangeToItsStepsSendsItsTextAsItWas() = runTest {
        val server = FakeServer(stew, listOf(rice))
        val screen = screen(server, recipeId = 9)
        screen.state.load()
        screen.state.pressStep(0)
        screen.state.pressStep(0)
        assertEquals(screen.state.baseline, screen.state.draft, "opening a step changes nothing")
        screen.state.save()
        advanceUntilIdle()
        assertEquals(stew.instructions, server.sent.last().instructions)
    }

    @Test
    fun aChoiceSetsTheTimeAnotherReplacesItAndAPressOnTheChosenOneClearsIt() = runTest {
        val state = newRecipe().state
        state.chooseTime(45)
        assertEquals(45, state.draft.minutes)
        state.chooseTime(15)
        assertEquals(15, state.draft.minutes)
        state.chooseTime(15)
        assertNull(state.draft.minutes)
        assertEquals("", state.draft.time)
    }

    @Test
    fun aTypedTimeThatIsNoneOfTheChoicesIsKeptAndAChoiceReplacesIt() = runTest {
        val screen = ready()
        screen.state.draft = screen.state.draft.timing("50")
        assertTrue(50 !in TIME_CHOICES)
        screen.state.save()
        advanceUntilIdle()
        assertEquals(50, screen.server.sent.single().minutes)

        val other = ready()
        other.state.draft = other.state.draft.timing("50")
        other.state.chooseTime(30)
        assertEquals(30, other.state.draft.minutes)
    }

    @Test
    fun aPhotoChosenForANewRecipeIsSentAfterTheRecipeIsMadeAndTheScreenIsToldOnlyThen() = runTest {
        val screen = ready()
        val jpeg = byteArrayOf(1, 2, 3)
        screen.state.choosePhoto(jpeg)
        assertTrue(screen.state.unsaved)
        assertTrue(screen.state.hasPhoto)
        advanceUntilIdle()
        assertEquals(emptyList(), screen.server.asked, "nothing is stored before Save")

        screen.state.save()
        advanceUntilIdle()

        assertEquals(listOf("createRecipe", "setPhoto 30"), screen.server.asked)
        assertEquals(30L, screen.server.photos.single().first)
        assertTrue(jpeg.contentEquals(screen.server.photos.single().second))
        assertEquals(listOf<Long?>(30), screen.saved)
    }

    @Test
    fun aPhotoChosenAndLeftWithoutSaveIsNeverSent() = runTest {
        val screen = ready()
        screen.state.choosePhoto(byteArrayOf(1, 2, 3))
        // Cancel closes the editor and calls nothing: the state is let go of.
        advanceUntilIdle()
        assertEquals(emptyList(), screen.server.asked)
        assertTrue(screen.server.photos.isEmpty())
    }

    @Test
    fun aPhotoChosenAndRemovedAgainIsNotSentAndIsNoChange() = runTest {
        val screen = ready()
        screen.state.choosePhoto(byteArrayOf(1, 2, 3))
        screen.state.removePhoto()
        assertFalse(screen.state.hasPhoto)
        screen.state.save()
        advanceUntilIdle()
        assertEquals(listOf("createRecipe"), screen.server.asked)
    }

    @Test
    fun aSavedRecipesPhotoTakenOffIsRemovedOnSaveOnlyAndIsAnUnsavedChangeUntilThen() = runTest {
        val server = FakeServer(withPicture(stew, "/api/recipes/9/image?v=a"), listOf(rice))
        val screen = screen(server, recipeId = 9)
        screen.state.load()
        assertEquals("/api/recipes/9/image?v=a", screen.state.picture)
        assertFalse(screen.state.unsaved)

        screen.state.removePhoto()
        assertTrue(screen.state.unsaved)
        assertFalse(screen.state.hasPhoto)
        advanceUntilIdle()
        assertEquals(listOf("ingredients", "recipe 9"), server.asked)

        screen.state.save()
        advanceUntilIdle()
        assertEquals(listOf("ingredients", "recipe 9", "updateRecipe 9", "removePhoto 9"), server.asked)
        assertEquals(listOf<Long?>(9), screen.saved)
    }

    @Test
    fun aSavedRecipeWithoutAPhotoChangeSavesAsBefore() = runTest {
        val server = FakeServer(withPicture(stew, "/api/recipes/9/image?v=a"), listOf(rice))
        val screen = screen(server, recipeId = 9)
        screen.state.load()
        screen.state.save()
        advanceUntilIdle()
        assertEquals(listOf("ingredients", "recipe 9", "updateRecipe 9"), server.asked)
    }

    @Test
    fun aPhotoThatFailsLeavesTheRecipeSavedAndTheEditorOpenAndTheNextSaveSendsIt() = runTest {
        val screen = ready()
        screen.server.failing["setPhoto 30"] = IOException("offline")
        screen.state.choosePhoto(byteArrayOf(1, 2, 3))
        screen.state.save()
        advanceUntilIdle()

        assertEquals(listOf("createRecipe", "setPhoto 30"), screen.server.asked)
        assertEquals(emptyList(), screen.saved, "the editor stays")
        assertFalse(screen.state.saving)
        assertTrue(screen.said.single().startsWith("Could not save the photo"), screen.said.single())
        assertTrue(screen.state.unsaved, "the photo is still to send")
        assertEquals(screen.state.baseline, screen.state.draft, "the recipe itself is saved")

        screen.server.failing.clear()
        screen.state.save()
        advanceUntilIdle()
        assertEquals(listOf("createRecipe", "setPhoto 30", "updateRecipe 30", "setPhoto 30"), screen.server.asked)
        assertEquals(listOf<Long?>(30), screen.saved)
    }

    @Test
    fun aChosenPhotoIsKeptOverARecreatedActivityButNotOverTheEndOfTheProcess() = runTest {
        val screen = ready()
        val jpeg = byteArrayOf(4, 5, 6)
        screen.state.choosePhoto(jpeg)
        val place = screen.state.place

        val again = screen(FakeServer(null, listOf(rice)), place = place)
        assertTrue(jpeg.contentEquals(again.state.newPhoto))
        assertTrue(again.state.unsaved)

        // A new process starts without what the last one held: the place's key finds nothing.
        place.photoKey?.let(ChosenPhotos::drop)
        val afterDeath = screen(FakeServer(null, listOf(rice)), place = place)
        assertNull(afterDeath.state.newPhoto)
        assertFalse(afterDeath.state.hasPhoto)
    }
}
