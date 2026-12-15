package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.api.ActivityLevel
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.LogFoodsInput
import dev.tobins.mealplanner.api.LogUsualInput
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.Sex
import dev.tobins.mealplanner.api.UsualAround
import dev.tobins.mealplanner.api.UsualLogged
import dev.tobins.mealplanner.server.ServerConfig
import dev.tobins.mealplanner.server.TestTokens
import dev.tobins.mealplanner.server.module
import dev.tobins.mealplanner.server.openDatabase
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

/** What is usual around an hour (issue 522): three days of the last 30 within two hours of it, in order, a combo as one, each account's own. */
class UsualTest {
    private val today = "2026-11-16"

    private fun ApplicationTestBuilder.start() {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        val (_, db) = openDatabase(config.databaseUrl)
        application { module(config, db, offerSources = emptyList(), priceSource = null, generator = null, verifier = TestTokens, today = { LocalDate.parse(today) }) }
    }

    private fun ApplicationTestBuilder.clientFor(token: String): HttpClient = createClient {
        install(ContentNegotiation) { json() }
        defaultRequest {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
        }
    }

    /** Oats of 40 g (kcal as the account counts them from its label), an apple and a bar, each a food of the account with kcal of its own. */
    private class Kitchen(val oats: Ingredient, val apple: Ingredient, val bar: Ingredient, val nuts: Ingredient, val tea: Ingredient)

    private suspend fun HttpClient.kitchen(): Kitchen {
        put("/api/profile") { setBody(Profile(80.0, 180.0, 30, Sex.MALE, ActivityLevel.LIGHT, kcalOverride = 2000)) }
        suspend fun food(name: String, kcal: Double) = post("/api/ingredients") {
            setBody(IngredientInput(name, label = dev.tobins.mealplanner.api.LabelNutrition(dev.tobins.mealplanner.api.FoodBasis.PER_100_G, dev.tobins.mealplanner.api.Nutrition(kcal, null, null, null, null, null, null, null))))
        }.body<Ingredient>()
        return Kitchen(food("Oats", 400.0), food("Apple", 50.0), food("Bar", 360.0), food("Nuts", 600.0), food("Tea", 1.0))
    }

    /** Logs [foods] on the day [daysAgo] before today at [time]. */
    private suspend fun HttpClient.logged(daysAgo: Long, time: String, vararg foods: MealFoodInput) {
        val date = LocalDate.parse(today).minusDays(daysAgo).toString()
        assertEquals(HttpStatusCode.Created, post("/api/diary/foods") { setBody(LogFoodsInput(date, time, foods.toList())) }.status)
    }

    private suspend fun HttpClient.combo(daysAgo: Long, time: String, name: String, vararg foods: MealFoodInput) {
        val date = LocalDate.parse(today).minusDays(daysAgo).toString()
        assertEquals(HttpStatusCode.Created, post("/api/diary/usual") { setBody(LogUsualInput(date, time, name, foods.toList())) }.status)
    }

    private suspend fun HttpClient.usual(time: String, date: String = today): UsualAround = get("/api/diary/usual?date=$date&time=$time").body()

    private fun UsualAround.names() = usual.map { it.name }

    @Test
    fun aFoodLoggedOnThreeDaysAroundTheHourIsUsualAndOnTwoDaysOrAtAnotherHourItIsNot() = testApplication {
        start()
        val http = clientFor("alice")
        val k = http.kitchen()
        // The apple on three days at 15:10, 16:40 and 17:55; the bar on two days; the oats on three days in the morning.
        listOf(1L to "15:10", 2L to "16:40", 3L to "17:55").forEach { (ago, at) -> http.logged(ago, at, MealFoodInput(k.apple.id, 1.0, "g")) }
        listOf(1L to "16:00", 2L to "16:00").forEach { (ago, at) -> http.logged(ago, at, MealFoodInput(k.bar.id, 1.0, "g")) }
        listOf(1L to "08:00", 2L to "08:00", 3L to "08:00").forEach { (ago, at) -> http.logged(ago, at, MealFoodInput(k.oats.id, 1.0, "g")) }

        assertEquals(listOf("Apple"), http.usual("16:20").names())
        assertEquals("16:00", http.usual("16:20").hour, "the hour it is asked for, rounded down")
        assertEquals(listOf("Oats"), http.usual("08:05").names())
        assertEquals(emptyList(), http.usual("23:00").names(), "nothing is usual around an hour at which nothing was logged")
        // Two hours away still counts (17:55 is 1 h 55 from 16:00, 20:00 is 2 h 05 from 17:55 and 3 h 20 from 16:40), more does not.
        assertEquals(listOf("Apple"), http.usual("17:30").names())
        assertEquals(emptyList(), http.usual("20:00").names())
    }

    @Test
    fun theFoodLoggedOnMostDaysComesFirstAndTheLatestLoggedDecidesATie() = testApplication {
        start()
        val http = clientFor("alice")
        val k = http.kitchen()
        // Four days of the apple, three of the bar and of the oats; the oats were logged last.
        (1L..4L).forEach { http.logged(it, "16:00", MealFoodInput(k.apple.id, 1.0, "g")) }
        (2L..4L).forEach { http.logged(it, "16:00", MealFoodInput(k.bar.id, 1.0, "g")) }
        listOf(1L, 3L, 5L).forEach { http.logged(it, "16:30", MealFoodInput(k.oats.id, 1.0, "g")) }

        assertEquals(listOf("Apple", "Oats", "Bar"), http.usual("16:00").names())
    }

    @Test
    fun atMostThreeAreOfferedWithTheAmountAndKcalOfTheirLastTime() = testApplication {
        start()
        val http = clientFor("alice")
        val k = http.kitchen()
        listOf(k.apple, k.bar, k.oats, k.nuts).forEach { food -> (1L..3L).forEach { http.logged(it, "16:00", MealFoodInput(food.id, 100.0, "g")) } }
        http.logged(0, "15:00", MealFoodInput(k.apple.id, 200.0, "g"))
        val offered = http.usual("16:00")
        assertEquals(3, offered.usual.size)
        val apple = offered.usual.first { it.name == "Apple" }
        assertEquals(listOf(200.0), apple.items.map { it.amount }, "the amount of the last time")
        assertEquals(100.0, apple.kcal, 0.001)
    }

    @Test
    fun aComboCountsAsOneAndItsFoodsOnTheirOwnDoNotCount() = testApplication {
        start()
        val http = clientFor("alice")
        val k = http.kitchen()
        val pair = arrayOf(MealFoodInput(k.apple.id, 100.0, "g"), MealFoodInput(k.bar.id, 50.0, "g"))
        // Logged as the combo on three days: one offer, named so, and neither the apple nor the bar.
        (1L..3L).forEach { http.combo(it, "16:00", "Afternoon snack", *pair) }
        // The same foods on two days without a name, which make no usual food, and tea on three days.
        (4L..5L).forEach { http.logged(it, "16:00", *pair) }
        (1L..3L).forEach { http.logged(it, "16:30", MealFoodInput(k.tea.id, 200.0, "g")) }

        val offered = http.usual("16:00").usual
        assertEquals(listOf("Tea", "Afternoon snack"), offered.map { it.name }, "the tea was logged last")
        val snack = offered.last()
        assertEquals(true, snack.combo)
        assertEquals(listOf("Apple", "Bar"), snack.items.map { it.name })
        assertEquals(listOf(100.0, 50.0), snack.items.map { it.amount })
        assertEquals(50.0 + 180.0, snack.kcal, 0.001)
    }

    @Test
    fun aDayOlderThanThirtyDaysDoesNotCount() = testApplication {
        start()
        val http = clientFor("alice")
        val k = http.kitchen()
        http.logged(1, "16:00", MealFoodInput(k.apple.id, 1.0, "g"))
        http.logged(2, "16:00", MealFoodInput(k.apple.id, 1.0, "g"))
        http.logged(30, "16:00", MealFoodInput(k.apple.id, 1.0, "g"))
        assertEquals(emptyList(), http.usual("16:00").names(), "30 days ago is the 31st day back")
        http.logged(29, "16:00", MealFoodInput(k.apple.id, 1.0, "g"))
        assertEquals(listOf("Apple"), http.usual("16:00").names())
    }

    @Test
    fun anotherAccountsLogIsNeverRead() = testApplication {
        start()
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        val k = alice.kitchen()
        (1L..3L).forEach { alice.logged(it, "16:00", MealFoodInput(k.apple.id, 1.0, "g")) }
        bob.kitchen()
        assertEquals(emptyList(), bob.usual("16:00").names())
        assertEquals(listOf("Apple"), alice.usual("16:00").names())
    }

    @Test
    fun loggingWhatWasUsualAnswersTheDayWithTheGroupNamedAsTheComboIs() = testApplication {
        start()
        val http = clientFor("alice")
        val k = http.kitchen()
        val response = http.post("/api/diary/usual") {
            setBody(LogUsualInput(today, "16:00", "Afternoon snack", listOf(MealFoodInput(k.apple.id, 100.0, "g"), MealFoodInput(k.bar.id, 50.0, "g"))))
        }
        assertEquals(HttpStatusCode.Created, response.status)
        val logged = response.body<UsualLogged>()
        val day = logged.day
        assertEquals(day.groups.single().entries.map { it.id }, logged.entryIds, "the ids of what this request created")
        assertEquals("Afternoon snack", day.groups.single().name)
        assertEquals(2, day.groups.single().entries.size)
        assertEquals(HttpStatusCode.BadRequest, http.post("/api/diary/usual") { setBody(LogUsualInput(today, "16:00", null, emptyList())) }.status)
        assertEquals(HttpStatusCode.BadRequest, http.get("/api/diary/usual?date=$today").status)
    }
}
