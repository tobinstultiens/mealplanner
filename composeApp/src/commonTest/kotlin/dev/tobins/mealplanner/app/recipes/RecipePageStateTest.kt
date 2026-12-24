package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.DailyTargets
import dev.tobins.mealplanner.api.DeletedRecipe
import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.DiaryTotals
import dev.tobins.mealplanner.api.MappedLine
import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.OfferExclusionRequest
import dev.tobins.mealplanner.api.RankedRecipes
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeOffer
import dev.tobins.mealplanner.api.RecipeOrder
import dev.tobins.mealplanner.api.RecipePhotoReason
import dev.tobins.mealplanner.api.RecipePick
import dev.tobins.mealplanner.api.RecipeServing
import dev.tobins.mealplanner.api.RecipeSettings
import dev.tobins.mealplanner.api.RecipeSource
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.WeekPicks
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.ScreenMemory
import dev.tobins.mealplanner.app.ServerSettings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.ui.ChangeQueue
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.recipes.IngredientLine
import dev.tobins.mealplanner.units.Dimension
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlinx.serialization.json.Json
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.ResponseException
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.headersOf

private fun weighed(amount: Double, item: String, ingredient: String?, id: Long? = null, group: String? = null) = MappedLine(
    IngredientLine(amount, "g", Dimension.WEIGHT, amount, item, group),
    ingredientId = id,
    ingredientName = ingredient,
    grams = ingredient?.let { amount },
)

/** What the recipe's page loads, sends and shows while that runs or fails, without drawing it. */
@OptIn(ExperimentalCoroutinesApi::class)
class RecipePageStateTest {
    private val chicken = serving(7, "Chicken and leek traybake", protein = 52.0, fibre = 9.0).copy(
        kcal = 610.0,
        savingPerServing = 2.4,
        offers = listOf(RecipeOffer("Chicken thighs", Store.AH, "Chicken thighs 1 kg", "35% off", 2.4)),
    )

    /** A recipe for four, with chicken (linked, on offer), potatoes (linked) and a spice that is linked to nothing. */
    private val detail = RecipeDetail(
        bankRecipe(7, "Chicken and leek traybake").copy(servings = 4),
        listOf(
            weighed(1000.0, "Chicken thighs, skinless", "Chicken thighs", id = 21),
            weighed(800.0, "Potatoes", "Potatoes", id = 22),
            weighed(8.0, "Sumac", ingredient = null),
        ),
        "Roast.",
        emptyList(),
    )

    private fun day(eaten: DiaryTotals, targets: DailyTargets? = DailyTargets(2000, 150, 30)) =
        DiaryDay("2026-12-09", targets, emptyList(), emptyList(), eaten)

    private class FakeServer(var detail: RecipeDetail, var serving: RecipeServing?, var day: DiaryDay) : RecipePageServer {
        var picked: RecipePick? = null
        val calls = mutableListOf<String>()
        var failure: Exception? = null
        var rankingFails = false

        /** Holds the recipe's answer until the test completes it; null answers at once. */
        var recipeHeld: CompletableDeferred<Unit>? = null

        /** What asking for the recipe fails with; null answers it. */
        var recipeFailure: Exception? = null

        override suspend fun recipe(id: Long): RecipeDetail {
            recipeHeld?.await()
            recipeFailure?.let { throw it }
            return detail
        }

        override suspend fun ranked(week: String, order: RecipeOrder): RankedRecipes {
            if (rankingFails) throw IOException("Unable to resolve host")
            return RankedRecipes(week, order, listOfNotNull(serving))
        }

        override suspend fun picks(week: String) = WeekPicks(week, listOfNotNull(picked))

        override suspend fun pick(week: String, recipeId: Long, servings: Int): WeekPicks {
            calls += "pick $recipeId x$servings"
            failure?.let { throw it }
            picked = RecipePick(50, servings, 0, servings, serving!!)
            return picks(week)
        }

        override suspend fun unpick(week: String, recipeId: Long): WeekPicks {
            calls += "unpick $recipeId"
            picked = null
            return picks(week)
        }

        override suspend fun diary(date: String) = day

        override suspend fun logRecipe(date: String, recipeId: Long): DiaryDay {
            calls += "log recipe $recipeId on $date"
            failure?.let { throw it }
            return day
        }

        override suspend fun logPick(date: String, pickId: Long): DiaryDay {
            calls += "log pick $pickId on $date"
            picked = picked?.let { it.copy(servingsEaten = it.servingsEaten + 1, servingsLeft = it.servingsLeft - 1) }
            return day
        }

        override suspend fun excludeOffer(request: OfferExclusionRequest) {
            calls += "exclude ${request.store} ${request.title} ${request.ingredientId}"
        }

        /** The changes of the recipe, by name, that fail with this; the others go on answering. */
        val failing = mutableMapOf<String, Exception>()

        /** The changes of the recipe, by name, whose answer waits until the test completes this. */
        val holding = mutableMapOf<String, CompletableDeferred<Unit>>()

        /** A change of the recipe: answered after 100 ms, or when the test lets it go, and remembered. */
        private suspend fun <T> change(name: String, answer: () -> T): T {
            calls += name
            delay(100)
            holding.remove(name)?.await()
            failing[name]?.let { throw it }
            return answer()
        }

        private fun summary(change: (RecipeSummary) -> RecipeSummary) = detail.copy(summary = change(detail.summary)).also { detail = it }

        override suspend fun setAdded(id: Long, added: Boolean) = change("added $id $added") { summary { it.copy(added = added) } }

        override suspend fun rate(id: Long, rating: Int?) = change("rate $id $rating") { summary { it.copy(rating = rating) } }

        override suspend fun setSettings(id: Long, settings: RecipeSettings) =
            change("settings $id ${settings.kind} ${settings.mealSlots}") { summary { it.copy(kind = settings.kind, mealSlots = settings.mealSlots) } }

        override suspend fun copy(id: Long) = change("copy $id") {
            detail.copy(summary = detail.summary.copy(id = 8, title = "${detail.summary.title} (copy)", source = RecipeSource.MANUAL, rating = null))
        }

        override suspend fun delete(id: Long) = change("delete $id") { DeletedRecipe(id, detail.summary.title, toBank = false) }

        override suspend fun deleteForGood(id: Long) = change("delete for good $id") {}

        override suspend fun setPhoto(id: Long, jpeg: ByteArray) =
            change("photo $id ${jpeg.size} bytes") { summary { it.copy(imageUrl = "/api/recipes/$id/image?v=${jpeg.size}") } }

        override suspend fun removePhoto(id: Long) = change("remove photo $id") { summary { it.copy(imageUrl = null) } }
    }

    private class FakeVoice : PicksVoice {
        val said = mutableListOf<String>()

        override suspend fun say(sentence: String) {
            said += sentence
        }
    }

    /** The page of recipe [id] in [scope], which ends as the person leaves it; its [changes] run in the test's own scope, as the app's outlive a page. */
    private fun TestScope.page(
        server: FakeServer,
        voice: FakeVoice = FakeVoice(),
        id: Long = 7,
        scope: CoroutineScope = this,
        changes: ChangeQueue = ChangeQueue(this),
        memory: ScreenMemory = ScreenMemory(),
    ) = RecipePageState(server, scope, changes, memory, id, { Strings.English }, voice, "2026-12-07", "2026-12-09")

    private fun server(eaten: DiaryTotals = DiaryTotals(kcal = 1200.0, proteinG = 80.0, fibreG = 20.0)) = FakeServer(detail, chicken, day(eaten))

    /** The traybake as one of mine, rated three stars, for lunch and dinner. */
    private fun myServer() = server().apply {
        detail = detail.copy(summary = detail.summary.copy(added = true, rating = 3, mealSlots = listOf(MealSlot.LUNCH, MealSlot.DINNER)))
    }

    private val RecipePageState.shown get() = (page as Load.Ready).value.detail.summary

    @Test
    fun whatTodayLeavesIsTheTargetsLessWhatWasLoggedAndTheServing() = runTest {
        val state = page(server(DiaryTotals(kcal = 1080.0, proteinG = 81.0, fibreG = 20.0)))
        state.refresh()

        // 2000 - 1080 - 610 kcal; protein 81 + 52 of 150 g, fibre 20 + 9 of 30 g.
        assertEquals(LeftToday(kcalLeft = 310, protein = 133, proteinTarget = 150, fibre = 29, fibreTarget = 30), state.leftToday)
    }

    @Test
    fun aServingThatTakesMoreThanTheDayHasLeftIsOver() {
        val left = leftToday(day(DiaryTotals(kcal = 1700.0)), chicken)

        assertEquals(-310, left?.kcalLeft)
    }

    @Test
    fun withoutTargetsOrAServingNothingIsLeftToSay() {
        assertNull(leftToday(day(DiaryTotals(), targets = null), chicken))
        assertNull(leftToday(null, chicken))
        assertNull(leftToday(day(DiaryTotals()), chicken.copy(kcal = null)))
        // No fibre target: fibre is left out, protein stays.
        assertNull(leftToday(day(DiaryTotals(), DailyTargets(2000, 150)), chicken)?.fibre)
    }

    @Test
    fun theIngredientsStartAtWhatTheRecipeMakesAndScaleToAnotherNumberOfServings() = runTest {
        val state = page(server())
        state.refresh()

        assertEquals(4, state.servings)
        assertEquals(listOf("1000 g", "800 g", "8 g"), state.lines.map { it.amount })

        state.fewer()
        state.fewer()
        assertEquals(2, state.servings)
        assertEquals(listOf("500 g", "400 g", "4 g"), state.lines.map { it.amount })

        state.more()
        assertEquals(listOf("750 g", "600 g", "6 g"), state.lines.map { it.amount })
    }

    @Test
    fun theServingsStayBetweenOneAndWhatAPickTakes() = runTest {
        val state = page(server())
        state.refresh()

        repeat(10) { state.fewer() }
        assertEquals(1, state.servings)
        repeat(60) { state.more() }
        assertEquals(50, state.servings)
    }

    @Test
    fun aLineKeepsItsOfferAndOneNoIngredientIsLinkedToIsUncounted() = runTest {
        val state = page(server())
        state.refresh()

        assertEquals("35% off at AH", state.lines[0].offer?.dealAt(Strings.English))
        assertNull(state.lines[1].offer)
        assertEquals(listOf(null, null, RecipesMsg.LINE_NOT_COUNTED), state.lines.map { it.notCounted })
    }

    @Test
    fun linesWithoutAnAmountAreNotCountedAsMissing() {
        val salt = MappedLine(IngredientLine(null, null, null, null, "Salt to taste", null), null, null, null)

        val lines = pageLines(detail.copy(ingredients = listOf(salt)), chicken, 4, Strings.English)

        assertNull(lines.single().notCounted)
        assertNull(lines.single().amount)
    }

    @Test
    fun aLineOfAFoodWithoutAWeightForItSaysSo() {
        val sticks = MappedLine(IngredientLine(3.0, "stick", Dimension.COUNT, null, "celery", null), 9, "Celery", grams = null)

        val lines = pageLines(detail.copy(ingredients = listOf(sticks, sticks.copy(grams = 120.0), sticks.copy(negligible = true))), chicken, 4, Strings.English)

        assertEquals(listOf(RecipesMsg.LINE_WEIGHT_UNKNOWN, null, null), lines.map { it.notCounted })
    }

    @Test
    fun pickingTakesTheServingsShownAndTakingItBackUnpicks() = runTest {
        val server = server()
        val state = page(server)
        state.refresh()
        state.fewer()

        state.togglePick()
        advanceUntilIdle()
        assertTrue(state.picked)

        state.togglePick()
        advanceUntilIdle()
        assertTrue(!state.picked)
        assertEquals(listOf("pick 7 x3", "unpick 7"), server.calls)
    }

    @Test
    fun logItNowLogsAServingOfTheRecipeAndSaysSo() = runTest {
        val server = server()
        val voice = FakeVoice()
        val state = page(server, voice)
        state.refresh()

        state.logNow()
        advanceUntilIdle()

        assertEquals(listOf("log recipe 7 on 2026-12-09"), server.calls)
        assertEquals(listOf("Logged one serving of Chicken and leek traybake."), voice.said)
    }

    @Test
    fun logItNowOfAPickedRecipeCountsAgainstThePick() = runTest {
        val server = server().apply { picked = RecipePick(50, 3, 0, 3, chicken) }
        val state = page(server)
        state.refresh()

        state.logNow()
        advanceUntilIdle()

        assertEquals(listOf("log pick 50 on 2026-12-09"), server.calls)
        assertEquals(2, ((state.page as Load.Ready).value.pick)?.servingsLeft)
    }

    @Test
    fun aPickWithNoServingLeftIsLoggedAsTheRecipe() = runTest {
        val server = server().apply { picked = RecipePick(50, 1, 1, 0, chicken) }
        val state = page(server)
        state.refresh()

        state.logNow()
        advanceUntilIdle()

        assertEquals(listOf("log recipe 7 on 2026-12-09"), server.calls)
    }

    @Test
    fun aFailedLogIsSaid() = runTest {
        val server = server().apply { failure = IOException("Unable to resolve host") }
        val voice = FakeVoice()
        val state = page(server, voice)
        state.refresh()

        state.logNow()
        advanceUntilIdle()

        assertTrue(voice.said.single().startsWith("Could not log the serving"))
        assertTrue(!state.logging)
    }

    @Test
    fun notThisIngredientSendsTheOfferWithTheIngredientsId() = runTest {
        val server = server()
        val voice = FakeVoice()
        val state = page(server, voice)
        state.refresh()
        val line = state.lines.first()

        state.notThisIngredient(line, line.offer!!)
        advanceUntilIdle()

        assertEquals(listOf("exclude AH Chicken thighs 1 kg 21"), server.calls)
        assertEquals(listOf("Noted: Chicken thighs 1 kg is not Chicken thighs."), voice.said)
    }

    @Test
    fun theRecipeShowsAloneWhenTheRankingCannotBeRead() = runTest {
        val server = server().apply { rankingFails = true }
        val state = page(server)

        state.refresh()

        assertTrue(state.page is Load.Ready)
        assertNull((state.page as Load.Ready).value.serving)
        assertNull(state.leftToday)
        // The recipe's own nutrition, when it has some, stands in for the serving.
        assertNull(state.oneServing)
        assertEquals(listOf(null, null, null), state.lines.map { it.offer })
    }

    @Test
    fun aRecipeWithoutServingsHasNoServingToPick() = runTest {
        val server = server().apply { detail = detail.copy(summary = detail.summary.copy(servings = null)) }
        val state = page(server)
        state.refresh()

        assertTrue(!state.hasServings)
        assertEquals(1, state.servings)
        state.togglePick()
        state.logNow()
        advanceUntilIdle()
        assertEquals(emptyList(), server.calls)
    }

    @Test
    fun aRatingShowsAtOnceAndEveryTapIsSentInTurnSoTheLastOneIsSaved() = runTest {
        val server = myServer()
        val state = page(server)
        state.refresh()

        state.rate(5)
        state.rate(2)
        assertEquals(2, state.stars, "the stars show the last tap before any answer")
        advanceUntilIdle()

        assertEquals(listOf("rate 7 5", "rate 7 2"), server.calls)
        assertEquals(2, state.shown.rating)
        assertEquals(2, state.stars)
    }

    @Test
    fun tappingTheRatingAgainClearsItAndAFailureSaysSoAndShowsWhatTheServerHas() = runTest {
        val server = myServer()
        val voice = FakeVoice()
        val state = page(server, voice)
        state.refresh()
        server.failing["rate 7 4"] = AppError("The server refused.")

        state.rate(4)
        advanceUntilIdle()
        assertEquals(listOf("Could not save the rating: The server refused."), voice.said)
        assertEquals(3, state.stars, "the rating stays as it was")

        state.rate(null)
        advanceUntilIdle()
        assertNull(state.stars)
    }

    /** Issue 538: a photo given to one of my recipes shows once the server has it; one at a time, and a spinner meanwhile. */
    @Test
    fun aPhotoIsSentShownWhenTheServerHasItAndReplacedAndRemoved() = runTest {
        val server = myServer()
        val state = page(server)
        state.refresh()
        assertFalse(state.hasPicture)

        state.setPhoto(ByteArray(3))
        runCurrent()
        assertTrue(state.sendingPhoto)
        state.setPhoto(ByteArray(4))
        advanceUntilIdle()
        assertFalse(state.sendingPhoto)
        assertEquals(listOf("photo 7 3 bytes"), server.calls, "a second photo while one is on its way is not sent")
        assertEquals("/api/recipes/7/image?v=3", state.shown.imageUrl)
        assertTrue(state.hasPicture)

        state.setPhoto(ByteArray(5))
        advanceUntilIdle()
        assertEquals("/api/recipes/7/image?v=5", state.shown.imageUrl, "replaced, at an address of its own")

        state.removePhoto()
        advanceUntilIdle()
        assertNull(state.shown.imageUrl)
        state.removePhoto()
        advanceUntilIdle()
        assertEquals(listOf("photo 7 3 bytes", "photo 7 5 bytes", "remove photo 7"), server.calls, "nothing to remove the second time")
    }

    @Test
    fun aRecipeOfTheBankTakesNoPhoto() = runTest {
        val server = server().apply { detail = detail.copy(summary = detail.summary.copy(added = false)) }
        val state = page(server)
        state.refresh()

        state.setPhoto(ByteArray(3))
        advanceUntilIdle()
        assertEquals(emptyList(), server.calls)
    }

    /** A client whose server answers [status] and [body] to everything, and remembers what it was sent. */
    private fun client(status: HttpStatusCode, body: String, asked: MutableList<String> = mutableListOf()) = ApiClient(
        ServerSettings("http://localhost"),
        engine = MockEngine { request ->
            val sent = request.body as? ByteArrayContent
            asked += "${request.method.value} ${request.url.encodedPath} ${sent?.contentType} ${sent?.bytes()?.size}"
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        },
    )

    @Test
    fun aPhotoIsPutAsAJpegAndRemovedWithADelete() = runTest {
        val asked = mutableListOf<String>()
        val server = client(HttpStatusCode.OK, Json.encodeToString(detail), asked).recipePageServer()

        assertEquals(detail, server.setPhoto(7, ByteArray(12)))
        assertEquals(detail, server.removePhoto(7))
        assertEquals(listOf("PUT /api/recipes/7/photo image/jpeg 12", "DELETE /api/recipes/7/photo null null"), asked)
    }

    @Test
    fun aPhotoTheServerHasNoRoomForOrCannotReadIsSaidInTheAppsWordsAndTheRecipeKeepsItsPicture() = runTest {
        val server = myServer().apply { detail = detail.copy(summary = detail.summary.copy(imageUrl = "/api/recipes/7/image?v=1")) }
        val voice = FakeVoice()
        val state = page(server, voice)
        state.refresh()
        suspend fun refused(status: HttpStatusCode, reason: String) = assertFailsWith<ResponseException> {
            client(status, """{"error":"The server's own words","reason":"$reason"}""").recipePageServer().setPhoto(7, ByteArray(3))
        }
        server.failing["photo 7 3 bytes"] = refused(HttpStatusCode.Conflict, RecipePhotoReason.FULL)
        state.setPhoto(ByteArray(3))
        advanceUntilIdle()
        server.failing["photo 7 3 bytes"] = refused(HttpStatusCode.UnsupportedMediaType, RecipePhotoReason.NOT_A_PICTURE)
        state.setPhoto(ByteArray(3))
        advanceUntilIdle()
        server.failing["photo 7 3 bytes"] = AppError("The server refused.")
        state.setPhoto(ByteArray(3))
        advanceUntilIdle()

        assertEquals(
            listOf(
                Strings.English(RecipesMsg.PHOTOS_FULL),
                Strings.English(RecipesMsg.PHOTO_UNREADABLE),
                "Could not save the photo: The server refused.",
            ),
            voice.said,
        )
        assertEquals("/api/recipes/7/image?v=1", state.shown.imageUrl)
        assertFalse(state.sendingPhoto, "another can be tried")
    }

    @Test
    fun aRatingTappedAsThePageIsLeftIsSentAllTheSameAndTheRecipeOpenedAgainShowsIt() = runTest {
        val server = myServer()
        val memory = ScreenMemory()
        val changes = ChangeQueue(this)
        val screen = Job(coroutineContext[Job])
        val state = page(server, scope = CoroutineScope(coroutineContext + screen), changes = changes, memory = memory)
        state.refresh()
        val held = CompletableDeferred<Unit>().also { server.holding["rate 7 5"] = it }

        state.rate(5)
        runCurrent()
        // Back right after the tap (issue 433), and the page opened again before the rating is in: it asks after it.
        screen.cancel()
        val again = page(server, changes = changes, memory = memory)
        launch { again.refresh() }
        runCurrent()
        held.complete(Unit)
        advanceUntilIdle()

        assertEquals("rate 7 5", server.calls.first())
        assertEquals(5, again.stars)
    }

    @Test
    fun duplicateOpensTheCopyMadeOfIt() = runTest {
        val server = myServer()
        val state = page(server)
        state.refresh()
        val opened = mutableListOf<RecipeDetail>()

        state.duplicate { opened += it }
        state.duplicate { opened += it }
        advanceUntilIdle()

        assertEquals(listOf("copy 7"), server.calls, "a second tap while the first runs makes no second copy")
        assertEquals("Chicken and leek traybake (copy)", opened.single().summary.title)
    }

    @Test
    fun undoOnTheCopysPageDeletesTheCopyAndOpensTheOriginalAgain() = runTest {
        val server = myServer()
        val state = page(server, id = 8)
        state.refresh()
        var opened: Long? = null

        state.undoCopy(RecipeUndoOffer.Copied(copyId = 8, originalId = 7)) { opened = it }
        advanceUntilIdle()

        assertEquals(listOf("delete for good 8"), server.calls)
        assertEquals(7, opened)
    }

    @Test
    fun undoTappedBeforeTheCopysPageIsLoadedDeletesTheCopyAndOpensTheOriginalAgain() = runTest {
        val loadHeld = CompletableDeferred<Unit>()
        val server = myServer().apply { recipeHeld = loadHeld }
        val state = page(server, id = 8)
        launch { state.refresh() }
        runCurrent()
        assertEquals(Load.Loading, state.page)
        var opened: Long? = null

        state.undoCopy(RecipeUndoOffer.Copied(copyId = 8, originalId = 7)) { opened = it }
        advanceUntilIdle()

        assertEquals(listOf("delete for good 8"), server.calls)
        assertEquals(7, opened)
        assertFalse(state.acting)
        loadHeld.complete(Unit)
    }

    @Test
    fun undoOnACopysPageThatFailedToLoadDeletesTheCopyAndOpensTheOriginalAgain() = runTest {
        val server = myServer().apply { recipeFailure = IOException("Unable to resolve host") }
        val state = page(server, id = 8)
        state.refresh()
        assertTrue(state.page is Load.Failed)
        var opened: Long? = null

        state.undoCopy(RecipeUndoOffer.Copied(copyId = 8, originalId = 7)) { opened = it }
        advanceUntilIdle()

        assertEquals(listOf("delete for good 8"), server.calls)
        assertEquals(7, opened)
    }

    @Test
    fun anUndoOfACopyTheServerRefusesSaysWhyAndThePageStays() = runTest {
        val loadHeld = CompletableDeferred<Unit>()
        val server = myServer().apply { recipeHeld = loadHeld }
        server.failing["delete for good 8"] = AppError("Recipe 8 is planned on Friday.")
        val voice = FakeVoice()
        val state = page(server, voice, id = 8)
        launch { state.refresh() }
        runCurrent()
        var opened = false

        state.undoCopy(RecipeUndoOffer.Copied(copyId = 8, originalId = 7)) { opened = true }
        advanceUntilIdle()

        assertFalse(opened)
        assertEquals(listOf("Could not delete: Recipe 8 is planned on Friday."), voice.said)
        assertFalse(state.acting)
        loadHeld.complete(Unit)
    }

    @Test
    fun anUndoOfACopyTappedWhileAChangeIsOnItsWayIsSentOnceItHasEnded() = runTest {
        val server = myServer()
        val state = page(server, id = 8)
        state.refresh()
        var opened: Long? = null

        state.setMeal(false)
        runCurrent()
        state.undoCopy(RecipeUndoOffer.Copied(copyId = 8, originalId = 7)) { opened = it }
        advanceUntilIdle()

        assertEquals(listOf("settings 8 COMPONENT [LUNCH, DINNER]", "delete for good 8"), server.calls)
        assertEquals(7, opened)
        assertFalse(state.acting)
    }

    @Test
    fun deleteLeavesThePageWithWhatTheBarNeedsAndSendsNothingMadeAfterIt() = runTest {
        val server = myServer()
        val state = page(server)
        state.refresh()
        val left = mutableListOf<DeletedRecipe>()

        state.delete { left += it }
        state.rate(5)
        advanceUntilIdle()

        assertEquals(listOf(DeletedRecipe(7, "Chicken and leek traybake", toBank = false)), left)
        assertEquals(listOf("delete 7"), server.calls, "the rating made after the deletion is not sent")
    }

    @Test
    fun aDeletionTheServerRefusesSaysWhyAndThePageStays() = runTest {
        val server = myServer()
        val voice = FakeVoice()
        val state = page(server, voice)
        state.refresh()
        server.failing["delete 7"] = AppError("It is planned on Friday.")
        var left = false

        state.delete { left = true }
        advanceUntilIdle()

        assertFalse(left)
        assertEquals(listOf("Could not delete: It is planned on Friday."), voice.said)
        assertFalse(state.acting)
    }

    @Test
    fun aDeletionAnsweredAfterThePageWasLeftDoesNotTakeThePersonFromWhereTheyWent() = runTest {
        val server = myServer()
        val screen = Job(coroutineContext[Job])
        val state = page(server, scope = CoroutineScope(coroutineContext + screen))
        state.refresh()
        var left = false

        state.delete { left = true }
        runCurrent()
        screen.cancel()
        advanceUntilIdle()

        assertEquals(listOf("delete 7"), server.calls)
        assertFalse(left)
    }

    @Test
    fun notAMealKeepsTheSlotsAndCanBeTurnedBack() = runTest {
        val server = myServer()
        val voice = FakeVoice()
        val state = page(server, voice)
        state.refresh()
        assertTrue(state.isMeal)

        state.setMeal(false)
        advanceUntilIdle()
        assertFalse(state.isMeal)

        state.setMeal(true)
        advanceUntilIdle()
        assertTrue(state.isMeal)

        assertEquals(listOf("settings 7 COMPONENT [LUNCH, DINNER]", "settings 7 MEAL [LUNCH, DINNER]"), server.calls)
        assertEquals(listOf("“Chicken and leek traybake” stays out of This week", "“Chicken and leek traybake” is a meal again"), voice.said)
    }

    @Test
    fun aBankRecipeHasNoRatingUntilItIsAddedAndUndoPutsItBack() = runTest {
        val server = server().apply { detail = detail.copy(summary = detail.summary.copy(added = false)) }
        val state = page(server)
        state.refresh()
        assertFalse(state.mine)

        state.rate(4)
        state.duplicate { }
        runCurrent()
        assertNull(state.stars)
        assertEquals(emptyList(), server.calls, "a bank recipe is rated and copied only once it is mine")

        val offered = mutableListOf<RecipeUndoOffer.Added>()
        state.add { offered += it }
        state.add { offered += it }
        advanceUntilIdle()
        assertTrue(state.mine)
        assertEquals(listOf(RecipeUndoOffer.Added(7, "Chicken and leek traybake", unlinked = 0)), offered)

        state.undoAdd()
        advanceUntilIdle()
        assertEquals(listOf("added 7 true", "added 7 false"), server.calls)
        assertFalse(state.mine)
    }
}
