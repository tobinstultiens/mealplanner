package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.DailyTargets
import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.DiaryTotals
import dev.tobins.mealplanner.api.MappedLine
import dev.tobins.mealplanner.api.OfferExclusionRequest
import dev.tobins.mealplanner.api.RankedRecipes
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeOffer
import dev.tobins.mealplanner.api.RecipeOrder
import dev.tobins.mealplanner.api.RecipePick
import dev.tobins.mealplanner.api.RecipeServing
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.WeekPicks
import dev.tobins.mealplanner.app.ScreenMemory
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.recipes.IngredientLine
import dev.tobins.mealplanner.units.Dimension
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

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

        override suspend fun recipe(id: Long) = detail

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
    }

    private class FakeVoice : PicksVoice {
        val said = mutableListOf<String>()

        override suspend fun say(sentence: String) {
            said += sentence
        }
    }

    private fun TestScope.page(server: FakeServer, voice: FakeVoice = FakeVoice()) =
        RecipePageState(server, this, ScreenMemory(), 7, { Strings.English }, voice, "2026-12-07", "2026-12-09")

    private fun server(eaten: DiaryTotals = DiaryTotals(kcal = 1200.0, proteinG = 80.0, fibreG = 20.0)) = FakeServer(detail, chicken, day(eaten))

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
        assertEquals(listOf(false, false, true), state.lines.map { it.uncounted })
    }

    @Test
    fun linesWithoutAnAmountAreNotCountedAsMissing() {
        val salt = MappedLine(IngredientLine(null, null, null, null, "Salt to taste", null), null, null, null)

        val lines = pageLines(detail.copy(ingredients = listOf(salt)), chicken, 4, Strings.English)

        assertEquals(listOf(false), lines.map { it.uncounted })
        assertNull(lines.single().amount)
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
}
