package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.api.ActivityLevel
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.LogFoodsInput
import dev.tobins.mealplanner.api.LogTypedInput
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.Sex
import dev.tobins.mealplanner.api.TargetWait
import dev.tobins.mealplanner.api.TypedEntry
import dev.tobins.mealplanner.api.WeightLog
import dev.tobins.mealplanner.server.ServerConfig
import dev.tobins.mealplanner.server.TestTokens
import dev.tobins.mealplanner.server.module
import dev.tobins.mealplanner.server.openDatabase
import dev.tobins.mealplanner.targets.TargetCalculator
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The advice on the calorie target (issue 800), from the diary's entries and the weighings to the weight log the app reads. */
class WeightAdviceTest {
    private val today = LocalDate.parse("2026-11-18")

    private val profile = Profile(80.0, 180.0, 30, Sex.MALE, ActivityLevel.LIGHT, goalKgPerWeek = 0.5, kcalOverride = 2300)

    private fun ApplicationTestBuilder.start(day: () -> LocalDate = { today }): HttpClient {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        val (_, db) = openDatabase(config.databaseUrl)
        application { module(config, db, offerSources = emptyList(), priceSource = null, verifier = TestTokens, today = day) }
        return client("alice")
    }

    private fun ApplicationTestBuilder.client(login: String): HttpClient = createClient {
        install(ContentNegotiation) { json() }
        defaultRequest {
            bearerAuth(login)
            contentType(ContentType.Application.Json)
        }
    }

    /** Logs [kcal] in two meals on each day from [first] to [last], counted back from today. */
    private suspend fun HttpClient.eat(kcal: Double, first: Long, last: Long) {
        for (ago in first downTo last) {
            for (time in listOf("08:00", "18:00")) {
                val response = post("/api/diary/typed") { setBody(LogTypedInput(today.minusDays(ago).toString(), time, TypedEntry("Meal", kcal / 2))) }
                assertEquals(HttpStatusCode.Created, response.status)
            }
        }
    }

    /** Weighs every day from [first] to [last], counted back from today, losing [perWeek] kg a week down to 80 kg. */
    private suspend fun HttpClient.weigh(perWeek: Double, first: Long, last: Long) {
        for (ago in first downTo last) put("/api/weights/${today.minusDays(ago)}") { setBody(80.0 + perWeek / 7 * ago) }
    }

    private suspend fun HttpClient.log(query: String = "") = get("/api/weights$query").body<WeightLog>()

    @Test
    fun theDiaryAndTheWeighingsOfTheSameTwoWeeksSuggestATarget() = testApplication {
        var day = today.minusDays(20)
        val http = start { day }
        http.put("/api/profile") { setBody(profile) }
        day = today
        http.eat(2300.0, first = 12, last = 1)
        http.weigh(0.2, first = 14, last = 0)
        // Today is not over, and a food without known calories adds nothing.
        http.eat(600.0, first = 0, last = 0)
        val spice = http.post("/api/ingredients") { setBody(IngredientInput("Mystery spice")) }.body<Ingredient>()
        http.post("/api/diary/foods") { setBody(LogFoodsInput(today.minusDays(1).toString(), "19:00", listOf(MealFoodInput(spice.id, 5.0, "g")))) }

        val log = http.log()
        val basis = assertNotNull(log.basis)
        assertEquals(listOf<Any?>(12, 10, 2300, 2520), listOf(basis.fullDays, basis.fullDaysNeeded, basis.eatenKcal, basis.usedKcal))
        assertTrue(!basis.foodMissing && !basis.weighingsMissing)
        assertEquals(2, basis.weeks)
        assertEquals(0.2, assertNotNull(basis.lossKgPerWeek), 1e-6)
        assertEquals(0.2, assertNotNull(log.lossKgPerWeek), 1e-6)
        assertEquals(log.lossKgPerWeek, log.actualKgPerWeek)
        assertEquals(2300 to 2050, log.suggestion?.let { it.currentKcal to it.suggestedKcal })

    }

    /** The case of issue 826, down and up: accepting a step does not bring the next one from the same weeks. */
    @Test
    fun anAcceptedSuggestionIsNotFollowedByAnotherBeforeSevenDaysOfIt() = testApplication {
        var day = today
        val alice = start { day }
        for ((login, loss, target) in listOf(Triple("alice", 0.0, 2170), Triple("bob", 1.3, 1800))) {
            day = today.minusDays(20)
            val http = if (login == "alice") alice else client(login)
            val own = profile.copy(kcalOverride = target)
            http.put("/api/profile") { setBody(own) }
            day = today
            http.eat(2100.0, first = 14, last = 1)
            http.weigh(loss, first = 14, last = 0)
            val step = assertNotNull(http.log().suggestion, login).suggestedKcal

            http.put("/api/profile") { setBody(own.copy(kcalOverride = step)) }
            val after = http.log()
            assertNull(after.suggestion, login)
            assertEquals(TargetWait.NOT_IN_DIARY_YET, after.basis?.wait, login)
        }
    }

    /** Saving the profile with the same target leaves it as old as it was; only another one is new. */
    @Test
    fun aLowerTargetWaitsForTheDiaryOnlyWhenItIsNew() = testApplication {
        var day = today.minusDays(20)
        val http = start { day }
        http.put("/api/profile") { setBody(profile.copy(kcalOverride = 2050)) }
        day = today
        http.put("/api/profile") { setBody(profile.copy(kcalOverride = 2050, goalKgPerWeek = 0.5)) }
        http.eat(2300.0, first = 12, last = 1)
        http.weigh(0.0, first = 14, last = 0)
        assertEquals(TargetWait.EATING_MORE, http.log().basis?.wait)

        http.put("/api/profile") { setBody(profile.copy(kcalOverride = 2060)) }
        assertEquals(TargetWait.NOT_IN_DIARY_YET, http.log().basis?.wait)
    }

    /** The formula's target moved by the goal, which holds back the step the weeks before it ask for. */
    @Test
    fun aTargetMovedByTheGoalIsNotInTheDiaryYet() = testApplication {
        var day = today.minusDays(20)
        val http = start { day }
        val slowly = profile.copy(goalKgPerWeek = 0.25, kcalOverride = null)
        http.put("/api/profile") { setBody(slowly) }
        day = today
        http.eat(TargetCalculator.targets(slowly).kcal.toDouble(), first = 12, last = 1)
        http.weigh(0.0, first = 14, last = 0)
        http.put("/api/profile") { setBody(slowly.copy(goalKgPerWeek = 0.5)) }
        assertEquals(TargetWait.NOT_IN_DIARY_YET, http.log().basis?.wait)
    }

    /** The days before the last two weeks count with what was eaten on them, so eating less than before is not taken for using less. */
    @Test
    fun olderWeeksCountWithWhatWasEatenOnThem() = testApplication {
        val http = start()
        http.put("/api/profile") { setBody(profile.copy(kcalOverride = 1950)) }
        http.eat(2500.0, first = 28, last = 15)
        http.eat(1950.0, first = 14, last = 1)
        // They use 2500: nothing lost until two weeks ago, and half a kg a week since.
        for (ago in 28L downTo 0L) http.put("/api/weights/${today.minusDays(ago)}") { setBody(80.0 + 0.5 / 7 * minOf(ago, 14L)) }
        val log = http.log()
        val basis = assertNotNull(log.basis)
        assertEquals(listOf<Any?>(4, 2225, 2500), listOf(basis.weeks, basis.eatenKcal, basis.usedKcal))
        assertEquals(0.25, assertNotNull(basis.lossKgPerWeek), 1e-6)
        assertEquals(0.5, assertNotNull(log.lossKgPerWeek), 1e-6, "the last two weeks alone")
        assertNull(log.suggestion)
    }

    /** An app up to v0.1.24 says "the trend matches your goal, keep the target" to a rate without a suggestion. */
    @Test
    fun theInstalledAppGetsARateWithoutASuggestionOnlyWhenTheWeightIsOnTheGoal() = testApplication {
        val http = start()
        http.put("/api/profile") { setBody(profile) }
        http.weigh(0.5, first = 14, last = 0)
        http.eat(2300.0, first = 9, last = 1)
        val nine = http.log()
        assertEquals(listOf<Any?>(null, null), listOf<Any?>(nine.actualKgPerWeek, nine.suggestion), "nine days are too few, on the goal or not")
        assertEquals(0.5, assertNotNull(nine.lossKgPerWeek), 1e-6)
        assertEquals(listOf<Any?>(9, true, null), nine.basis?.let { listOf<Any?>(it.fullDays, it.foodMissing, it.usedKcal) })

        http.eat(2300.0, first = 10, last = 10)
        val ten = http.log()
        assertEquals(0.5, assertNotNull(ten.actualKgPerWeek), 1e-6)
        assertNull(ten.suggestion)

        // Losing 0.25 kg a week with a target that fits all the same, as more than the target was eaten.
        http.weigh(0.25, first = 14, last = 0)
        http.put("/api/profile") { setBody(profile.copy(kcalOverride = 2000)) }
        val overeating = http.log()
        assertNotNull(overeating.basis?.usedKcal)
        assertEquals(listOf<Any?>(null, null), listOf<Any?>(overeating.actualKgPerWeek, overeating.suggestion))
    }

    /** A weight that jumps by a kg is not sure enough to go by: no suggestion, and nothing for an older app to call on the goal. */
    @Test
    fun aWeightThatJumpsTooMuchGivesNoAdviceYet() = testApplication {
        val http = start()
        http.put("/api/profile") { setBody(profile) }
        http.eat(2300.0, first = 14, last = 1)
        for (ago in 14L downTo 0L) http.put("/api/weights/${today.minusDays(ago)}") { setBody(80.0 + 0.4 / 7 * ago + if (ago % 2 == 0L) 1.0 else -1.0) }
        val log = http.log()
        assertEquals(true, log.basis?.unsure)
        assertTrue(assertNotNull(log.basis?.marginKcal) > 500)
        assertNotNull(log.basis?.usedKcal)
        assertEquals(listOf<Any?>(null, null), listOf<Any?>(log.suggestion, log.actualKgPerWeek))
    }

    /** An app before issue 824 would call the way up one that fits the goal better, so it is in a field of its own. */
    @Test
    fun aTargetBelowTheMinimumHasAWayUpToItWhateverWasMeasured() = testApplication {
        val http = start()
        http.put("/api/profile") { setBody(profile.copy(kcalOverride = 1450)) }
        http.eat(1500.0, first = 14, last = 1)
        http.weigh(0.0, first = 14, last = 0)
        val log = http.log()
        assertEquals(1450 to 1500, log.toMinimum?.let { it.currentKcal to it.suggestedKcal })
        assertNull(log.suggestion)

        // On the goal by the weighings, which an app up to v0.1.24 would take as "keep the target".
        http.weigh(0.5, first = 14, last = 0)
        val onGoal = http.log()
        assertNotNull(onGoal.toMinimum)
        assertNull(onGoal.actualKgPerWeek)
    }

    @Test
    fun theTwoWeeksEndBeforeTheAppsOwnDay() = testApplication {
        val http = start()
        http.put("/api/profile") { setBody(profile) }
        http.eat(2300.0, first = 9, last = 0)
        http.weigh(0.2, first = 14, last = 0)
        assertEquals(9, http.log().basis?.fullDays, "the server's today is not over")
        val tomorrow = "?today=${today.plusDays(1)}"
        assertEquals(10, http.log(tomorrow).basis?.fullDays)
        val saved = http.put("/api/weights/$today$tomorrow") { setBody(80.0) }.body<WeightLog>()
        assertEquals(10, saved.basis?.fullDays, "a saved weighing answers for the same day")
        assertNull(http.log("?today=${today.plusDays(9)}").lossKgPerWeek, "stopped since")
        assertEquals(HttpStatusCode.BadRequest, http.get("/api/weights?today=now").status)
    }

    @Test
    fun withoutAProfileThereIsARateButNoAdvice() = testApplication {
        val http = start()
        http.weigh(0.3, first = 14, last = 0)
        http.eat(2300.0, first = 14, last = 1)
        val log = http.log()
        assertEquals(0.3, assertNotNull(log.lossKgPerWeek), 1e-6)
        assertEquals(listOf<Any?>(null, null, null), listOf<Any?>(log.basis, log.suggestion, log.actualKgPerWeek))
        assertTrue(log.profileMissing)
    }
}
