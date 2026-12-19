package dev.tobins.mealplanner.server.tracking

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import dev.tobins.mealplanner.api.ActivityLevel
import dev.tobins.mealplanner.api.DayView
import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.DiaryEntry
import dev.tobins.mealplanner.api.DiaryTotals
import dev.tobins.mealplanner.api.EntryTimeInput
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.LabelNutrition
import dev.tobins.mealplanner.api.LogEntry
import dev.tobins.mealplanner.api.LogFoodInput
import dev.tobins.mealplanner.api.LogFoodsInput
import dev.tobins.mealplanner.api.LogTextInput
import dev.tobins.mealplanner.api.LogTypedInput
import dev.tobins.mealplanner.api.LoggedFood
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.Portion
import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.ProfileState
import dev.tobins.mealplanner.api.RecentFood
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.api.RecipeLineInput
import dev.tobins.mealplanner.api.Sex
import dev.tobins.mealplanner.api.TypedEntry
import dev.tobins.mealplanner.api.UsedFood
import dev.tobins.mealplanner.server.ServerConfig
import dev.tobins.mealplanner.server.TestTokens
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.module
import dev.tobins.mealplanner.server.openDatabase
import dev.tobins.mealplanner.server.serverTime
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
import java.time.format.DateTimeFormatter
import kotlin.io.path.createTempFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The diary (issue 465): every entry at a time of day, what is logged in one request one group, the day by time with its
 * five numbers, of which a food's unknown ones add nothing, the carbs and fat targets set by hand, and the foods logged
 * most recently (issue 467).
 */
class DiaryTest {
    /** Per 100 g: banana 90 kcal, 1 g protein, 0 g fat, 20 g carbs, 2 g fibre; rice 350, 7, 1, 78, 2. */
    private val nevo = listOf(
        "\"NEVO-versie/NEVO-version\"|\"Voedingsmiddelgroep\"|\"Food group\"|\"NEVO-code\"|\"Voedingsmiddelnaam/Dutch food name\"|\"Engelse naam/Food name\"|\"Synoniem\"|\"Hoeveelheid/Quantity\"|\"ENERCC (kcal)\"|\"PROT (g)\"|\"FAT (g)\"|\"FASAT (g)\"|\"CHO (g)\"|\"SUGAR (g)\"|\"FIBT (g)\"|\"NA (mg)\"",
        "NEVO-Online 2025 9.0|Fruit|Fruit|9101|Log banaan|Log banana||per 100g|90|1|0|0|20|15|2|1",
        "NEVO-Online 2025 9.0|Graan|Cereals|9102|Log rijst|Log rice||per 100g|350|7|1|0|78|0|2|5",
    ).joinToString("\r\n")

    private val date = "2026-11-16"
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
        application { module(config, db, offerSources = emptyList(), priceSource = null, verifier = TestTokens, today = { LocalDate.parse(date) }) }
    }

    private fun ApplicationTestBuilder.clientFor(token: String): HttpClient = createClient {
        install(ContentNegotiation) { json() }
        defaultRequest {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
        }
    }

    private val profile = Profile(80.0, 180.0, 30, Sex.MALE, ActivityLevel.LIGHT, kcalOverride = 2000)

    /** The protein bar's label: 400 kcal, 30 g protein and 5 g fibre in 100 g, no carbs or fat on it; a bar of 45 g. */
    private val barInput = IngredientInput(
        "Protein bar",
        label = LabelNutrition(FoodBasis.PER_100_G, Nutrition(400.0, 30.0, null, null, null, null, 5.0, null)),
        portions = listOf(Portion("bar", grams = 45.0)),
    )

    /** A banana of 120 g a piece, rice and the protein bar, of the account with a profile. */
    private class Kitchen(val banana: Ingredient, val rice: Ingredient, val bar: Ingredient)

    private suspend fun HttpClient.kitchen(): Kitchen {
        put("/api/profile") { setBody(profile) }
        suspend fun ingredient(input: IngredientInput) = post("/api/ingredients") { setBody(input) }.body<Ingredient>()
        return Kitchen(ingredient(IngredientInput("Banana", 9101, gramsPerPiece = 120.0)), ingredient(IngredientInput("Rice", 9102)), ingredient(barInput))
    }

    private suspend fun HttpClient.logFoods(time: String?, vararg foods: MealFoodInput): DiaryDay =
        created(post("/api/diary/foods") { setBody(LogFoodsInput(date, time, foods.toList())) })

    private suspend fun HttpClient.diary(): DiaryDay = get("/api/diary/$date").body()

    private suspend fun created(response: HttpResponse): DiaryDay = answer(response, HttpStatusCode.Created).let { response.body() }

    private suspend fun ok(response: HttpResponse): DiaryDay = answer(response, HttpStatusCode.OK).let { response.body() }

    private suspend fun answer(response: HttpResponse, status: HttpStatusCode): String {
        assertEquals(status, response.status, response.bodyAsText())
        return response.bodyAsText()
    }

    private fun rounded(value: Double?) = value?.let { Math.round(it * 100) / 100.0 }

    /** The five numbers of [entry], rounded; null where unknown. */
    private fun numbers(entry: DiaryEntry) = listOf(entry.kcal, entry.proteinG, entry.carbsG, entry.fatG, entry.fibreG).map(::rounded)

    private fun numbers(totals: DiaryTotals) = listOf(totals.kcal, totals.proteinG, totals.carbsG, totals.fatG, totals.fibreG).map(::rounded)

    /** How many groups the log holds, of every account. */
    private fun groupsStored(): Long? =
        driver.executeQuery(null, "SELECT count(*) FROM foodLogGroup", { cursor ->
            cursor.next()
            QueryResult.Value(cursor.getLong(0))
        }, 0).value

    /** The day as times and descriptions, group by group: what a timeline shows. */
    private fun timeline(day: DiaryDay) = day.groups.map { group -> group.time to group.entries.map { it.description } }

    @Test
    fun aFoodLoggedAtHalfPastThreeIsInTheDayAtThatTimeWithTheTotalsOfAllFiveNumbers() = testApplication {
        start()
        val http = clientFor("alice")
        val k = http.kitchen()

        // A banana of 120 g at 15:30: 108 kcal, 1.2 g protein, 24 g carbs, no fat and 2.4 g fibre.
        val logged = http.logFoods("15:30", MealFoodInput(k.banana.id, 1.0, "piece"))
        val banana = logged.groups.single().entries.single()
        assertEquals("15:30" to "15:30", logged.groups.single().time to banana.time)
        assertEquals(LoggedFood(k.banana.id, "Banana", 1.0, "piece"), banana.food)
        assertEquals(listOf(108.0, 1.2, 24.0, 0.0, 2.4), numbers(banana))
        assertEquals(listOf(108.0, 1.2, 24.0, 0.0, 2.4), numbers(logged.eaten))

        // A bar at 08:00, earlier in the day: its label has no carbs or fat, which stay unknown and add nothing.
        val day = http.logFoods("08:00:00", MealFoodInput(k.bar.id, 1.0, "bar"))
        assertEquals(listOf("08:00" to listOf("1 bar Protein bar"), "15:30" to listOf("1 piece Banana")), timeline(day))
        assertEquals(listOf(180.0, 13.5, null, null, 2.25), numbers(day.groups.first().entries.single()))
        assertEquals(listOf(288.0, 14.7, 24.0, 0.0, 4.65), numbers(day.eaten))
        assertEquals(day.copy(addedEntryIds = emptyList()), http.diary(), "the day reads back as logged")
        assertEquals(emptyList(), day.untimed)
        assertEquals(2000, day.targets?.kcal)

        // The installed app's day has both, with the numbers it knows.
        val old = http.get("/api/days/$date").body<DayView>()
        assertEquals(listOf(108.0, 180.0), old.extras.map { it.kcal })
        assertEquals(listOf(288.0, 14.7, 4.65), listOf(old.eatenKcal, old.eatenProteinG, old.eatenFibreG).map(::rounded))
    }

    @Test
    fun foodsLoggedInOneRequestAreOneGroupOfTheDay() = testApplication {
        start()
        val http = clientFor("alice")
        val k = http.kitchen()

        // Rice and a banana for lunch, then a bar at the same time but on its own.
        val lunch = http.logFoods("12:00", MealFoodInput(k.rice.id, 150.0, "g"), MealFoodInput(k.banana.id, 1.0, "piece"))
        val group = lunch.groups.single()
        assertEquals(listOf("150 g Rice", "1 piece Banana"), group.entries.map { it.description }, "in the order they were sent")
        assertTrue(group.entries.all { it.time == "12:00" })
        val day = http.logFoods("12:00", MealFoodInput(k.bar.id, 1.0, "bar"))
        assertEquals(listOf("12:00" to listOf("150 g Rice", "1 piece Banana"), "12:00" to listOf("1 bar Protein bar")), timeline(day))
        assertEquals(group.id, day.groups.first().id, "the lunch is the group it was")
        // 150 g rice: 525 kcal, 10.5 g protein, 117 g carbs, 1.5 g fat, 3 g fibre; with the banana and the bar.
        assertEquals(listOf(813.0, 25.2, 141.0, 1.5, 7.65), numbers(day.eaten))

        // One food that cannot be logged logs none of them.
        val refused = http.post("/api/diary/foods") {
            setBody(LogFoodsInput(date, "13:00", listOf(MealFoodInput(k.rice.id, 50.0, "g"), MealFoodInput(k.rice.id, 1.0, "piece"))))
        }
        answer(refused, HttpStatusCode.BadRequest)
        answer(http.post("/api/diary/foods") { setBody(LogFoodsInput(date, "13:00", emptyList())) }, HttpStatusCode.BadRequest)
        assertEquals(day.copy(addedEntryIds = emptyList()), http.diary())
    }

    @Test
    fun anEntrysTimeChangedMovesItsPlaceInTheDay() = testApplication {
        start()
        val http = clientFor("alice")
        val k = http.kitchen()
        http.logFoods("08:00", MealFoodInput(k.bar.id, 1.0, "bar"))
        val before = http.logFoods("12:00", MealFoodInput(k.rice.id, 150.0, "g"), MealFoodInput(k.banana.id, 1.0, "piece"))
        val lunch = before.groups.last()
        val banana = lunch.entries.last()

        // The banana eaten at 07:30 instead: first in the day, in a group of its own; the lunch keeps the rice.
        val moved = ok(http.put("/api/diary/entries/${banana.id}/time") { setBody(EntryTimeInput("07:30")) })
        assertEquals(
            listOf("07:30" to listOf("1 piece Banana"), "08:00" to listOf("1 bar Protein bar"), "12:00" to listOf("150 g Rice")),
            timeline(moved),
        )
        assertEquals(lunch.id, moved.groups.last().id)
        assertEquals(banana.copy(time = "07:30"), moved.groups.first().entries.single(), "only its time changed")
        assertEquals(before.eaten, moved.eaten, "the totals do not depend on the time")

        // The bar, alone in its group, moves with it to the evening; the same time again changes nothing.
        val bar = moved.groups[1]
        val evening = ok(http.put("/api/diary/entries/${bar.entries.single().id}/time") { setBody(EntryTimeInput("20:15")) })
        assertEquals(listOf("07:30", "12:00", "20:15"), evening.groups.map { it.time })
        assertEquals(bar.id, evening.groups.last().id)
        assertEquals(evening, ok(http.put("/api/diary/entries/${bar.entries.single().id}/time") { setBody(EntryTimeInput("20:15")) }))

        // An entry from before times is given one: it joins the timeline in a group of its own.
        driver.execute(null, "INSERT INTO foodLog (userId, date, description, kcal, proteinG) SELECT userId, '$date', 'Old apple', 80, 0.5 FROM foodLog LIMIT 1", 0)
        val old = http.diary().untimed.single()
        assertEquals(DiaryEntry(old.id, date, null, "Old apple", 80.0, 0.5), old)
        val timed = ok(http.put("/api/diary/entries/${old.id}/time") { setBody(EntryTimeInput("10:00")) })
        assertEquals(listOf("07:30", "10:00", "12:00", "20:15"), timed.groups.map { it.time })
        assertEquals(emptyList(), timed.untimed)

        answer(http.put("/api/diary/entries/${old.id}/time") { setBody(EntryTimeInput("25:00")) }, HttpStatusCode.BadRequest)
        answer(http.put("/api/diary/entries/999999/time") { setBody(EntryTimeInput("10:00")) }, HttpStatusCode.NotFound)
    }

    @Test
    fun anEntryWithoutATimeGetsTheTimeItIsLoggedAtAlsoFromTheInstalledApp() = testApplication {
        start()
        val http = clientFor("alice")
        val k = http.kitchen()
        val clock = DateTimeFormatter.ofPattern("HH:mm")
        val before = serverTime().format(clock)
        http.logFoods(null, MealFoodInput(k.rice.id, 50.0, "g"))
        http.post("/api/log/foods") { setBody(LogFoodInput(date, k.banana.id, 1.0, "piece")) }
        http.post("/api/log") { setBody(LogEntry(0, date, "Apple", 80.0, 0.5)) }
        created(http.post("/api/diary/typed") { setBody(LogTypedInput(date, entry = TypedEntry("Tea", 2.0))) })
        val after = serverTime().format(clock)

        val day = http.diary()
        assertEquals(4, day.groups.size, "each request a group of its own")
        assertTrue(day.groups.all { it.time == before || it.time == after }, "${day.groups.map { it.time }} not $before or $after")
        assertEquals(emptyList(), day.untimed)
    }

    @Test
    fun aTypedEntryCountsTheNumbersTypedAndAnEntryIsChangedAndRemoved() = testApplication {
        start()
        val http = clientFor("alice")
        val k = http.kitchen()

        // A typed snack with what is known of it: no fat and no fibre were typed, so they are unknown.
        val typed = created(http.post("/api/diary/typed") { setBody(LogTypedInput(date, "10:00", TypedEntry(" Yoghurt ", 150.0, 10.0, carbsG = 12.0))) })
        val yoghurt = typed.groups.single().entries.single()
        assertEquals(DiaryEntry(yoghurt.id, date, "10:00", "Yoghurt", 150.0, 10.0, carbsG = 12.0), yoghurt)
        // Typed over with all five; and by the installed app, which knows kcal and protein only.
        val retyped = ok(http.put("/api/diary/entries/${yoghurt.id}/typed") { setBody(TypedEntry("Greek yoghurt", 200.0, 18.0, 8.0, 10.0, 0.0)) })
        assertEquals(listOf(200.0, 18.0, 8.0, 10.0, 0.0), numbers(retyped.groups.single().entries.single()))
        assertEquals(listOf(200.0, 18.0, 8.0, 10.0, 0.0), numbers(retyped.eaten))
        http.put("/api/log/${yoghurt.id}") { setBody(LogTextInput("Yoghurt", 150.0, 10.0)) }
        assertEquals(listOf(150.0, 10.0, null, null, null), numbers(http.diary().groups.single().entries.single()))

        // A food's amount changed is counted again, carbs and fat too, and keeps its time and group.
        val lunch = http.logFoods("12:00", MealFoodInput(k.rice.id, 100.0, "g"), MealFoodInput(k.bar.id, 1.0, "bar")).groups.last()
        val rice = lunch.entries.first()
        val more = ok(http.put("/api/diary/entries/${rice.id}/food") { setBody(MealFoodInput(k.rice.id, 200.0, "g")) })
        val recounted = more.groups.last().entries.first()
        assertEquals(lunch.copy(entries = listOf(recounted) + lunch.entries.drop(1)), more.groups.last())
        assertEquals(Triple(rice.id, "12:00", "200 g Rice"), Triple(recounted.id, recounted.time, recounted.description))
        assertEquals(listOf(700.0, 14.0, 156.0, 2.0, 4.0), numbers(recounted))
        answer(http.put("/api/diary/entries/${yoghurt.id}/food") { setBody(MealFoodInput(k.rice.id, 1.0, "g")) }, HttpStatusCode.Conflict)

        // Removed: the day without it; the group goes with its last entry.
        val withoutRice = ok(http.delete("/api/diary/entries/${rice.id}"))
        assertEquals(listOf("10:00" to listOf("Yoghurt"), "12:00" to listOf("1 bar Protein bar")), timeline(withoutRice))
        val bar = withoutRice.groups.last().entries.single()
        assertEquals(listOf("10:00"), timeline(ok(http.delete("/api/diary/entries/${bar.id}"))).map { it.first })
        assertEquals(listOf(typed.groups.single().id), db.trackingQueries.selectLogForDate(1, date).executeAsList().map { it.groupId })
        assertEquals(1L, groupsStored(), "the lunch's group is gone")
        http.delete("/api/log/${yoghurt.id}")
        assertEquals(DiaryDay(date, http.diary().targets, emptyList(), emptyList(), DiaryTotals()), http.diary())
        answer(http.delete("/api/diary/entries/${yoghurt.id}"), HttpStatusCode.NotFound)

        // What cannot be typed or logged.
        for (wrong in listOf(TypedEntry(" ", 10.0), TypedEntry("Soup", -1.0), TypedEntry("Soup", 10.0, carbsG = -2.0), TypedEntry("Soup", 10.0, fatG = 5000.0))) {
            answer(http.post("/api/diary/typed") { setBody(LogTypedInput(date, "10:00", wrong)) }, HttpStatusCode.BadRequest)
        }
        answer(http.post("/api/diary/typed") { setBody(LogTypedInput(date, "noon", TypedEntry("Soup", 10.0))) }, HttpStatusCode.BadRequest)
        answer(http.post("/api/diary/typed") { setBody(LogTypedInput("16-11-2026", "10:00", TypedEntry("Soup", 10.0))) }, HttpStatusCode.BadRequest)
        assertEquals(emptyList(), http.diary().groups)
    }

    @Test
    fun anEntryLoggedBeforeAFoodWasCorrectedKeepsItsNumbersAndTheNextLogCountsByTheNewOnes() = testApplication {
        start()
        val http = clientFor("alice")
        val k = http.kitchen()
        val before = http.logFoods("08:00", MealFoodInput(k.bar.id, 1.0, "bar")).groups.single().entries.single()
        assertEquals(listOf(180.0, 13.5, null, null, 2.25), numbers(before))

        // The label was mistyped: 400 kcal should have been 500, and the food is corrected as the app's form does it.
        val corrected = barInput.copy(label = LabelNutrition(FoodBasis.PER_100_G, Nutrition(500.0, 30.0, null, null, null, null, 5.0, null)))
        http.put("/api/ingredients/${k.bar.id}") { setBody(corrected) }

        val day = http.logFoods("12:00", MealFoodInput(k.bar.id, 1.0, "bar"))
        assertEquals(listOf(180.0, 13.5, null, null, 2.25), numbers(day.groups.first().entries.single()), "the entry of before keeps its numbers")
        assertEquals(listOf(225.0, 13.5, null, null, 2.25), numbers(day.groups.last().entries.single()), "the next log counts by the new values")
    }

    @Test
    fun theFoodsLoggedMostRecentlyAreListedEachOnceWithTheAmountAndUnitUsedLast() = testApplication {
        start()
        val http = clientFor("alice")
        val k = http.kitchen()
        suspend fun recent() = http.get("/api/diary/recent-foods").body<List<RecentFood>>()
        fun pickedAt(entry: DiaryEntry, at: String) = driver.execute(null, "UPDATE foodLog SET pickedAt = '$at' WHERE id = ${entry.id}", 0)
        assertEquals(emptyList(), recent())

        val (banana, rice) = http.logFoods("08:00", MealFoodInput(k.banana.id, 1.0, "piece"), MealFoodInput(k.rice.id, 150.0, "g")).groups.single().entries
        val bar = http.logFoods("12:00", MealFoodInput(k.bar.id, 1.0, "bar")).groups.last().entries.single()
        val bananas = http.logFoods("15:00", MealFoodInput(k.banana.id, 2.0, "piece")).groups.last().entries.single()
        created(http.post("/api/diary/typed") { setBody(LogTypedInput(date, "16:00", TypedEntry("Tea", 2.0))) })
        // When each was picked, set by hand: the rice half a second after the bar. Compared as text, the bar's whole second,
        // written without a fraction, would sort after the rice.
        pickedAt(banana, "2026-11-16T08:00:00Z")
        pickedAt(rice, "2026-11-16T12:00:00.500Z")
        pickedAt(bar, "2026-11-16T12:00:00Z")
        pickedAt(bananas, "2026-11-16T15:00:00Z")
        val bananaLast = RecentFood(k.banana.id, "Banana", 2.0, "piece")
        val barOnce = RecentFood(k.bar.id, "Protein bar", 1.0, "bar")
        assertEquals(listOf(bananaLast, RecentFood(k.rice.id, "Rice", 150.0, "g"), barOnce), recent(), "newest first, each once, the typed entry not among them")

        // The rice's amount changed now: it is the newest, in that amount.
        ok(http.put("/api/diary/entries/${rice.id}/food") { setBody(MealFoodInput(k.rice.id, 200.0, "g")) })
        val riceNow = RecentFood(k.rice.id, "Rice", 200.0, "g")
        assertEquals(listOf(riceNow, bananaLast, barOnce), recent())

        // A food renamed is listed by its name now; one gone from the catalogue cannot be logged again and is not listed.
        http.put("/api/ingredients/${k.banana.id}") { setBody(IngredientInput("Ripe banana", 9101, gramsPerPiece = 120.0)) }
        driver.execute(null, "DELETE FROM ingredient WHERE id = ${k.bar.id}", 0)
        assertEquals(listOf(riceNow, bananaLast.copy(name = "Ripe banana")), recent())

        // At most 20: of 21 foods logged at once, the last ones logged.
        val more = (1..21).map { http.post("/api/ingredients") { setBody(IngredientInput("Food $it", gramsPerPiece = 100.0)) }.body<Ingredient>() }
        http.logFoods("20:00", *more.map { MealFoodInput(it.id, 1.0, "piece") }.toTypedArray())
        assertEquals(more.reversed().take(20).map { it.name }, recent().map { it.name })

        // Issue 764: every food logged, however long ago, by the same rule; the recent ones are its first 20.
        val logged = http.get("/api/diary/logged-foods").body<List<RecentFood>>()
        assertEquals(more.reversed().map { it.name } + listOf("Rice", "Ripe banana"), logged.map { it.name })
        assertEquals(listOf(riceNow, bananaLast.copy(name = "Ripe banana")), logged.takeLast(2), "each in the amount and unit used last")
        assertEquals(logged.take(20), recent())
    }

    /**
     * Issue 639: the foods used lately, which the recipe editor's search lists, are those put into my recipes first, the
     * recipe saved last first and in the order of its lines, then those logged lately; each once, at most ten. A line that
     * means a food only through its words is not one the account picked.
     */
    @Test
    fun theFoodsUsedLatelyAreThoseOfMyRecipesSavedLastFirstThenThoseLoggedLately() = testApplication {
        start()
        val http = clientFor("alice")
        val k = http.kitchen()
        suspend fun usedLately() = http.get("/api/foods/used-lately").body<List<UsedFood>>()
        suspend fun recipe(title: String, vararg lines: RecipeLineInput) =
            http.post("/api/recipes") { setBody(RecipeInput(title, 1, lines = lines.toList())) }.body<RecipeDetail>()
        fun editedAt(recipe: RecipeDetail, at: String) = driver.execute(null, "UPDATE recipe SET editedAt = '$at' WHERE id = ${recipe.summary.id}", 0)
        assertEquals(emptyList(), usedLately())

        // Logged in the diary only: those, newest first.
        http.logFoods("08:00", MealFoodInput(k.banana.id, 1.0, "piece"))
        assertEquals(listOf(UsedFood(k.banana.id, "Banana")), usedLately())

        // Two recipes: the one saved last first, each line's food in its order, then the diary's not among them yet.
        val older = recipe("Rice bowl", RecipeLineInput(150.0, "g", "rice", k.rice.id), RecipeLineInput(1.0, "piece", "banana", k.banana.id))
        val newer = recipe("Bar and rice", RecipeLineInput(1.0, "bar", "protein bar", k.bar.id), RecipeLineInput(100.0, "g", "rice", k.rice.id), RecipeLineInput(1.0, "piece", "rijst"))
        // Saved half a second apart: compared as text, the whole second, written without a fraction, would sort after it.
        editedAt(older, "2026-11-16T12:00:00.500Z")
        editedAt(newer, "2026-11-16T12:00:00Z")
        assertEquals(listOf(UsedFood(k.rice.id, "Rice"), UsedFood(k.banana.id, "Banana"), UsedFood(k.bar.id, "Protein bar")), usedLately())
        editedAt(newer, "2026-11-16T13:00:00Z")
        assertEquals(listOf(UsedFood(k.bar.id, "Protein bar"), UsedFood(k.rice.id, "Rice"), UsedFood(k.banana.id, "Banana")), usedLately())

        // At most ten: twelve foods logged lately fill what the recipes leave.
        val more = (1..12).map { http.post("/api/ingredients") { setBody(IngredientInput("Food $it", gramsPerPiece = 100.0)) }.body<Ingredient>() }
        http.logFoods("20:00", *more.map { MealFoodInput(it.id, 1.0, "piece") }.toTypedArray())
        assertEquals(listOf("Protein bar", "Rice", "Banana") + more.reversed().take(7).map { it.name }, usedLately().map { it.name })
    }

    @Test
    fun theCarbsAndFatTargetsAreSavedAndReadAndEmptyUntilSetByHand() = testApplication {
        start()
        val http = clientFor("alice")
        suspend fun targets() = http.get("/api/profile").body<ProfileState>().targets?.let { it.carbsG to it.fatG }

        http.put("/api/profile") { setBody(profile) }
        assertEquals(null to null, targets(), "no target until one is set")
        val saved = http.put("/api/profile") { setBody(profile.copy(carbsOverrideG = 220, fatOverrideG = 65)) }.body<ProfileState>()
        assertEquals(220 to 65, saved.targets?.let { it.carbsG to it.fatG })
        assertEquals(220 to 65, saved.profile?.let { it.carbsOverrideG to it.fatOverrideG })
        assertEquals(220 to 65, targets())
        assertEquals(220 to 65, http.diary().targets?.let { it.carbsG to it.fatG }, "the diary's day has them")
        assertEquals(null to null, saved.suggested?.let { it.carbsG to it.fatG }, "nothing is suggested for them")

        // An app that does not know them saves the profile without them: they stay, also from an app built on this type
        // whose screen leaves them null, as it does not write a null. A null sent on purpose takes one away.
        http.put("/api/profile") { setBody("""{"weightKg":80.0,"heightCm":180.0,"ageYears":30,"sex":"MALE","activity":"LIGHT","kcalOverride":1900}""") }
        assertEquals(220 to 65, targets())
        http.put("/api/profile") { setBody(profile) }
        assertEquals(220 to 65, targets())
        http.put("/api/profile") { setBody("""{"weightKg":80.0,"heightCm":180.0,"ageYears":30,"sex":"MALE","activity":"LIGHT","fatOverrideG":null}""") }
        assertEquals(220 to null, targets())
        assertEquals(HttpStatusCode.BadRequest, http.put("/api/profile") { setBody(profile.copy(carbsOverrideG = 2000)) }.status)
        assertEquals(220 to null, targets())
    }
}
