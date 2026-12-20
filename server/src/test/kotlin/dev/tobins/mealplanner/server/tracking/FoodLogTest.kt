package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.api.ActivityLevel
import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.DiaryEntry
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.LabelNutrition
import dev.tobins.mealplanner.api.LogFoodsInput
import dev.tobins.mealplanner.api.LogTypedInput
import dev.tobins.mealplanner.api.LoggedFood
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.Portion
import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.Sex
import dev.tobins.mealplanner.api.TypedEntry
import app.cash.sqldelight.db.SqlDriver
import dev.tobins.mealplanner.server.ServerConfig
import dev.tobins.mealplanner.server.TestTokens
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.module
import dev.tobins.mealplanner.server.openDatabase
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.time.LocalDate
import kotlin.io.path.createTempFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Food picked from the catalogue and logged (issue 362), now through the diary's routes: counted from the food's values
 * when it is logged or its amount changed, in the day's totals, and kept as it was whatever happens to the food afterwards.
 */
class FoodLogTest {
    /** Per 100 g: rice 350 kcal, 7 g protein, 2 g fibre. */
    private val nevo = listOf(
        "\"NEVO-versie/NEVO-version\"|\"Voedingsmiddelgroep\"|\"Food group\"|\"NEVO-code\"|\"Voedingsmiddelnaam/Dutch food name\"|\"Engelse naam/Food name\"|\"Synoniem\"|\"Hoeveelheid/Quantity\"|\"ENERCC (kcal)\"|\"PROT (g)\"|\"FAT (g)\"|\"FASAT (g)\"|\"CHO (g)\"|\"SUGAR (g)\"|\"FIBT (g)\"|\"NA (mg)\"",
        "NEVO-Online 2025 9.0|Graan|Cereals|9102|Log rijst|Log rice||per 100g|350|7|1|0|78|0|2|5",
    ).joinToString("\r\n")

    private val week = "2026-11-16"
    private lateinit var db: Database
    private lateinit var driver: SqlDriver

    private fun ApplicationTestBuilder.start() {
        val config = ServerConfig(
            port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null,
            nevoFile = createTempFile("nevo", ".csv").toFile().apply { writeText(nevo) },
        )
        val opened = openDatabase(config.databaseUrl)
        driver = opened.first
        db = opened.second
        application { module(config, db, offerSources = emptyList(), priceSource = null, verifier = TestTokens, today = { LocalDate.parse(week) }) }
    }

    private fun ApplicationTestBuilder.clientFor(token: String): HttpClient = createClient {
        install(ContentNegotiation) { json() }
        defaultRequest {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
        }
    }

    /** The protein bar's label: 400 kcal, 30 g protein and 5 g fibre in 100 g, and a bar of 45 g. */
    private val barInput = IngredientInput(
        "Protein bar",
        label = LabelNutrition(FoodBasis.PER_100_G, Nutrition(400.0, 30.0, null, null, null, null, 5.0, null)),
        portions = listOf(Portion("bar", grams = 45.0)),
    )

    /** A profile, rice and the protein bar. */
    private class Kitchen(val rice: Ingredient, val bar: Ingredient)

    private suspend fun HttpClient.kitchen(): Kitchen {
        put("/api/profile") { setBody(Profile(80.0, 180.0, 30, Sex.MALE, ActivityLevel.LIGHT, kcalOverride = 2000)) }
        suspend fun ingredient(input: IngredientInput) = post("/api/ingredients") { setBody(input) }.body<Ingredient>()
        return Kitchen(ingredient(IngredientInput("Rice", 9102)), ingredient(barInput))
    }

    /** Logs [amount] of [unit] of [ingredient] at noon on [date], as the diary's log-food screen does. */
    private suspend fun HttpClient.logFood(ingredient: Ingredient, amount: Double, unit: String, date: String = week): HttpResponse =
        post("/api/diary/foods") { setBody(LogFoodsInput(date, "12:00", listOf(MealFoodInput(ingredient.id, amount, unit)))) }

    private suspend fun HttpClient.day(date: String = week): DiaryDay = get("/api/diary/$date").body()

    private suspend fun HttpClient.changeFood(id: Long, food: MealFoodInput): HttpResponse = put("/api/diary/entries/$id/food") { setBody(food) }

    private suspend fun HttpClient.typeOver(id: Long, entry: TypedEntry): HttpResponse = put("/api/diary/entries/$id/typed") { setBody(entry) }

    private fun ok(response: HttpResponse, status: HttpStatusCode = HttpStatusCode.OK): HttpResponse =
        response.also { assertEquals(status, it.status, "${it.status}") }

    private suspend fun answer(response: HttpResponse, status: HttpStatusCode): String {
        assertEquals(status, response.status, response.bodyAsText())
        return response.bodyAsText()
    }

    private fun rounded(value: Double?) = value?.let { Math.round(it * 100) / 100.0 }

    /** The day's entries, logged at a time or not, in the order the diary gives them. */
    private val DiaryDay.entries get() = untimed + groups.flatMap { it.entries }

    /** kcal, protein and fibre of [entry], rounded. */
    private fun numbers(entry: DiaryEntry) = listOf(entry.kcal, entry.proteinG, entry.fibreG).map(::rounded)

    /** kcal, protein and fibre the day adds up to, rounded. */
    private fun eaten(day: DiaryDay) = listOf(day.eaten.kcal, day.eaten.proteinG, day.eaten.fibreG).map(::rounded)

    @Test
    fun aProductLoggedInItsPortionCountsItsValuesInTheDayAndFollowsItsAmount() = testApplication {
        start()
        val http = clientFor("alice")
        val k = http.kitchen()
        // One bar of 45 g: 180 kcal, 13.5 g protein, 2.25 g fibre.
        val logged = ok(http.logFood(k.bar, 1.0, "bar"), HttpStatusCode.Created).body<DiaryDay>()
        val entry = logged.entries.single()
        assertEquals("1 bar Protein bar", entry.description, "the line in English")
        assertEquals(LoggedFood(k.bar.id, "Protein bar", 1.0, "bar"), entry.food)
        assertEquals(listOf(180.0, 13.5, 2.25), numbers(entry))
        assertEquals(listOf(180.0, 13.5, 2.25), eaten(logged))
        // A bar is what it starts in the next time it is picked, as in a recipe.
        assertEquals("bar", http.get("/api/ingredients").body<List<Ingredient>>().single { it.id == k.bar.id }.lastUnit)

        // Two bars instead: recounted, and the totals follow; then 30 g, in another of its units.
        val two = ok(http.changeFood(entry.id, MealFoodInput(k.bar.id, 2.0, "bar"))).body<DiaryDay>()
        assertEquals(listOf(360.0, 27.0, 4.5), numbers(two.entries.single()))
        assertEquals("2 bar Protein bar", two.entries.single().description)
        assertEquals(listOf(360.0, 27.0, 4.5), eaten(two))
        val grams = ok(http.changeFood(entry.id, MealFoodInput(k.bar.id, 30.0, "g"))).body<DiaryDay>().entries.single()
        assertEquals(listOf(120.0, 9.0, 1.5), numbers(grams))
        assertEquals("30 g Protein bar" to LoggedFood(k.bar.id, "Protein bar", 30.0, "g"), grams.description to grams.food)
        assertEquals(Triple(entry.id, week, entry.time), Triple(grams.id, grams.date, grams.time), "the same entry, on its day at its time")

        // Removed: the day is empty again.
        assertEquals(listOf(0.0, 0.0, 0.0), eaten(ok(http.delete("/api/diary/entries/${entry.id}")).body<DiaryDay>()))
        assertEquals(emptyList(), http.day().entries)
    }

    @Test
    fun aLoggedFoodKeepsItsNumbersWhenItsValuesChangeAndWhenItIsGone() = testApplication {
        start()
        val http = clientFor("alice")
        val k = http.kitchen()
        val yesterday = "2026-11-15"
        val entry = ok(http.logFood(k.bar, 1.0, "bar", date = yesterday), HttpStatusCode.Created).body<DiaryDay>().entries.single()
        val typed = ok(http.post("/api/diary/typed") { setBody(LogTypedInput(yesterday, "15:00", TypedEntry("Apple", 80.0, 0.5))) }, HttpStatusCode.Created)
            .body<DiaryDay>().entries.last()
        assertEquals(DiaryEntry(typed.id, yesterday, "15:00", "Apple", 80.0, 0.5), typed, "a typed entry has no food and no fibre")
        val before = http.day(yesterday)
        assertEquals(listOf(260.0, 14.0, 2.25), eaten(before))

        // The label read again with other values: the day that is over keeps what was logged.
        ok(http.put("/api/ingredients/${k.bar.id}") { setBody(barInput.copy(label = LabelNutrition(FoodBasis.PER_100_G, Nutrition(200.0, 20.0, null, null, null, null, 2.0, null)))) })
        assertEquals(before, http.day(yesterday))
        // Saved again in the amount and unit it has, by any client and in any case of the portion: not recounted.
        for (unit in listOf("bar", "Bar")) {
            assertEquals(before, ok(http.changeFood(entry.id, MealFoodInput(k.bar.id, 1.0, unit))).body<DiaryDay>())
        }
        assertEquals(before, http.day(yesterday))
        // Its amount changed counts the values of now: two bars of 45 g are 180 kcal.
        assertEquals(listOf(180.0, 18.0, 1.8), numbers(ok(http.changeFood(entry.id, MealFoodInput(k.bar.id, 2.0, "bar"))).body<DiaryDay>().entries.first()))
        val recounted = http.day(yesterday)

        // The product gone from the catalogue: the entry reads and counts as it did, and says its food is gone.
        driver.execute(null, "DELETE FROM ingredient WHERE id = ${k.bar.id}", 0)
        val gone = http.day(yesterday)
        assertEquals(recounted.entries.map { it.copy(food = it.food?.copy(ingredientId = null)) }, gone.entries)
        assertEquals("2 bar Protein bar", gone.entries.first().description)
        assertNull(gone.entries.first().food?.ingredientId)
        assertEquals(recounted.eaten, gone.eaten)
        // It cannot be recounted, and is typed over instead: a typed entry from then on.
        val refused = answer(http.changeFood(entry.id, MealFoodInput(k.rice.id, 50.0, "g")), HttpStatusCode.Conflict)
        assertTrue("Protein bar is no longer among your foods" in refused, refused)
        val retyped = ok(http.typeOver(entry.id, TypedEntry(" Protein bar ", 200.0, 20.0))).body<DiaryDay>()
        assertEquals(DiaryEntry(entry.id, yesterday, entry.time, "Protein bar", 200.0, 20.0), retyped.entries.first())
        assertEquals(listOf(280.0, 20.5, 0.0), eaten(retyped))

        // A typed entry has no food to recount; it is typed over and removed.
        assertEquals(HttpStatusCode.Conflict, http.changeFood(typed.id, MealFoodInput(k.rice.id, 50.0, "g")).status)
        val twoApples = DiaryEntry(typed.id, yesterday, "15:00", "Two apples", 160.0, 1.0)
        assertEquals(twoApples, ok(http.typeOver(typed.id, TypedEntry("Two apples", 160.0, 1.0))).body<DiaryDay>().entries.last())
        ok(http.delete("/api/diary/entries/${typed.id}"))
        assertEquals(listOf(entry.id), http.day(yesterday).entries.map { it.id })
    }

    @Test
    fun aFoodIsLoggedOnlyInAnAmountItCanBeIn() = testApplication {
        start()
        val http = clientFor("alice")
        val k = http.kitchen()
        assertEquals(HttpStatusCode.BadRequest, http.logFood(k.rice, 1.0, "piece").status, "rice has no weight per piece")
        assertEquals(HttpStatusCode.BadRequest, http.logFood(k.rice, 0.0, "g").status)
        assertEquals(HttpStatusCode.BadRequest, http.logFood(k.rice, 6000.0, "g").status)
        assertEquals(HttpStatusCode.BadRequest, http.logFood(k.rice, 50.0, "g", date = "16-11-2026").status)
        assertEquals(HttpStatusCode.NotFound, http.logFood(k.rice.copy(id = 999_999), 1.0, "g").status)
        assertTrue(http.day().entries.isEmpty(), "nothing was logged")

        // A portion's name in any case, kept as the portion spells it; an entry that is not there is not changed.
        val entry = ok(http.logFood(k.bar, 1.0, "BAR"), HttpStatusCode.Created).body<DiaryDay>().entries.single()
        assertEquals("bar", entry.food?.unit)
        assertEquals(HttpStatusCode.BadRequest, http.changeFood(entry.id, MealFoodInput(k.bar.id, 1.0, "slice")).status)
        assertEquals(HttpStatusCode.BadRequest, http.typeOver(entry.id, TypedEntry(" ", 10.0, 1.0)).status)
        assertEquals(HttpStatusCode.NotFound, http.changeFood(999_999, MealFoodInput(k.bar.id, 1.0, "bar")).status)
        assertEquals(HttpStatusCode.NotFound, http.typeOver(999_999, TypedEntry("Apple", 80.0, 0.5)).status)
        assertEquals(listOf(entry), http.day().entries)
    }

    @Test
    fun aFoodCountedInAPortionIsLoggedIn150GramsAndTheDiaryKeepsTheGrams() = testApplication {
        // Issue 521: the amount sheet offers grams for a food counted in a portion; the log needs nothing new for it.
        start()
        val http = clientFor("alice")
        val k = http.kitchen()

        val day = ok(http.post("/api/diary/foods") { setBody(LogFoodsInput(week, "16:00", listOf(MealFoodInput(k.bar.id, 150.0, "g")))) }, HttpStatusCode.Created).body<DiaryDay>()
        assertEquals(day.copy(addedEntryIds = emptyList()), http.get("/api/diary/$week").body<DiaryDay>())

        val entry = day.groups.single().entries.single()
        assertEquals(LoggedFood(k.bar.id, "Protein bar", 150.0, "g"), entry.food, "150 g, not bars")
        assertEquals("150 g Protein bar", entry.description)
        assertEquals(listOf(600.0, 45.0, 7.5), listOf(entry.kcal, entry.proteinG, entry.fibreG).map(::rounded), "150 g of 400 kcal, 30 g protein and 5 g fibre in 100 g")
    }

    @Test
    fun aLoggedFoodIsWordedInEnglish() {
        assertEquals("2 bar Protein bar", FoodLogging.describe("Protein bar", 2.0, "bar"))
        assertEquals("1 piece Banana", FoodLogging.describe("Banana", 1.0, "piece"))
        assertEquals("1.5 pieces Banana", FoodLogging.describe("Banana", 1.5, "piece"))
        assertEquals("0.33 g Salt", FoodLogging.describe("Salt", 1.0 / 3, "g"))
        assertEquals("150 ml Milk", FoodLogging.describe("Milk", 150.0, "ml"))
    }
}
