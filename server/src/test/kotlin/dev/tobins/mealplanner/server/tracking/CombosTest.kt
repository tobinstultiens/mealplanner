package dev.tobins.mealplanner.server.tracking

import app.cash.sqldelight.db.SqlDriver
import dev.tobins.mealplanner.api.ActivityLevel
import dev.tobins.mealplanner.api.Combo
import dev.tobins.mealplanner.api.ComboFood
import dev.tobins.mealplanner.api.ComboFromGroupInput
import dev.tobins.mealplanner.api.ComboInput
import dev.tobins.mealplanner.api.ComboName
import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.DiaryTotals
import dev.tobins.mealplanner.api.EntryTimeInput
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.LabelNutrition
import dev.tobins.mealplanner.api.LogComboInput
import dev.tobins.mealplanner.api.LogFoodsInput
import dev.tobins.mealplanner.api.LogTypedInput
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.Portion
import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.Sex
import dev.tobins.mealplanner.api.TypedEntry
import dev.tobins.mealplanner.server.ServerConfig
import dev.tobins.mealplanner.server.TestTokens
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
import kotlin.test.assertTrue

/**
 * Combos (issue 467): the account's named sets of foods, made by hand or from a group of the day, renamed, changed and
 * deleted, and logged in one go as one group of the day that carries the combo's name and keeps what it logged.
 */
class CombosTest {
    /** Per 100 g: banana 90 kcal, 1 g protein, 0 g fat, 20 g carbs, 2 g fibre; rice 350, 7, 1, 78, 2. */
    private val nevo = listOf(
        "\"NEVO-versie/NEVO-version\"|\"Voedingsmiddelgroep\"|\"Food group\"|\"NEVO-code\"|\"Voedingsmiddelnaam/Dutch food name\"|\"Engelse naam/Food name\"|\"Synoniem\"|\"Hoeveelheid/Quantity\"|\"ENERCC (kcal)\"|\"PROT (g)\"|\"FAT (g)\"|\"FASAT (g)\"|\"CHO (g)\"|\"SUGAR (g)\"|\"FIBT (g)\"|\"NA (mg)\"",
        "NEVO-Online 2025 9.0|Fruit|Fruit|9101|Log banaan|Log banana||per 100g|90|1|0|0|20|15|2|1",
        "NEVO-Online 2025 9.0|Graan|Cereals|9102|Log rijst|Log rice||per 100g|350|7|1|0|78|0|2|5",
    ).joinToString("\r\n")

    private val date = "2026-11-16"
    private lateinit var driver: SqlDriver

    private fun ApplicationTestBuilder.start() {
        val config = ServerConfig(
            port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null,
            nevoFile = createTempFile("nevo", ".csv").toFile().apply { writeText(nevo) },
        )
        val (opened, db) = openDatabase(config.databaseUrl)
        driver = opened
        application { module(config, db, offerSources = emptyList(), priceSource = null, verifier = TestTokens, today = { LocalDate.parse(date) }) }
    }

    private fun ApplicationTestBuilder.clientFor(token: String): HttpClient = createClient {
        install(ContentNegotiation) { json() }
        defaultRequest {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
        }
    }

    /** The protein bar's label: 400 kcal, 30 g protein and 5 g fibre in 100 g, no carbs or fat on it; a bar of 45 g. */
    private val barInput = IngredientInput(
        "Protein bar",
        label = LabelNutrition(FoodBasis.PER_100_G, Nutrition(400.0, 30.0, null, null, null, null, 5.0, null)),
        portions = listOf(Portion("bar", grams = 45.0)),
    )

    /** A banana of 120 g a piece, rice and the protein bar, of the account with a profile. */
    private class Kitchen(val banana: Ingredient, val rice: Ingredient, val bar: Ingredient)

    private suspend fun HttpClient.kitchen(): Kitchen {
        put("/api/profile") { setBody(Profile(80.0, 180.0, 30, Sex.MALE, ActivityLevel.LIGHT, kcalOverride = 2000)) }
        suspend fun ingredient(input: IngredientInput) = post("/api/ingredients") { setBody(input) }.body<Ingredient>()
        return Kitchen(ingredient(IngredientInput("Banana", 9101, gramsPerPiece = 120.0)), ingredient(IngredientInput("Rice", 9102)), ingredient(barInput))
    }

    private suspend fun HttpClient.newCombo(name: String, vararg foods: MealFoodInput): Combo =
        answer(post("/api/combos") { setBody(ComboInput(name, foods.toList())) }, HttpStatusCode.Created).let { it.body() }

    private suspend fun HttpClient.combos(): List<Combo> = get("/api/combos").body()

    private suspend fun HttpClient.logCombo(id: Long, time: String): DiaryDay =
        answer(post("/api/diary/combos") { setBody(LogComboInput(date, time, id)) }, HttpStatusCode.Created).body()

    private suspend fun HttpClient.diary(): DiaryDay = get("/api/diary/$date").body()

    private suspend fun answer(response: HttpResponse, status: HttpStatusCode): HttpResponse {
        assertEquals(status, response.status, response.bodyAsText())
        return response
    }

    private fun rounded(value: Double) = Math.round(value * 100) / 100.0

    private fun numbers(totals: DiaryTotals) = listOf(totals.kcal, totals.proteinG, totals.carbsG, totals.fatG, totals.fibreG).map(::rounded)

    /** The day as group names and descriptions, group by group. */
    private fun timeline(day: DiaryDay) = day.groups.map { group -> group.name to group.entries.map { it.description } }

    private fun deleteFood(food: Ingredient) = driver.execute(null, "DELETE FROM ingredient WHERE id = ${food.id}", 0)

    @Test
    fun aComboIsMadeRenamedChangedAndDeleted() = testApplication {
        start()
        val http = clientFor("alice")
        val k = http.kitchen()

        // Made with its name trimmed, and a portion in any case kept as the food spells it.
        val snack = http.newCombo(" Snack ", MealFoodInput(k.banana.id, 1.0, "piece"), MealFoodInput(k.bar.id, 1.0, "Bar"))
        assertEquals(Combo(snack.id, "Snack", listOf(ComboFood(k.banana.id, "Banana", 1.0, "piece"), ComboFood(k.bar.id, "Protein bar", 1.0, "bar"))), snack)
        val breakfast = http.newCombo("breakfast", MealFoodInput(k.rice.id, 80.0, "g"))
        assertEquals(listOf(breakfast, snack), http.combos(), "by name, in any case")

        // Renamed: its foods stay.
        val renamed = answer(http.put("/api/combos/${snack.id}/name") { setBody(ComboName("Afternoon snack")) }, HttpStatusCode.OK).body<Combo>()
        assertEquals(snack.copy(name = "Afternoon snack"), renamed)

        // Changed: its name and foods replaced, in the order sent.
        val changed = answer(
            http.put("/api/combos/${snack.id}") { setBody(ComboInput("Snack", listOf(MealFoodInput(k.bar.id, 2.0, "bar"), MealFoodInput(k.rice.id, 50.0, "g")))) },
            HttpStatusCode.OK,
        ).body<Combo>()
        assertEquals(Combo(snack.id, "Snack", listOf(ComboFood(k.bar.id, "Protein bar", 2.0, "bar"), ComboFood(k.rice.id, "Rice", 50.0, "g"))), changed)
        assertEquals(listOf(breakfast, changed), http.combos())

        // What cannot be a combo changes nothing.
        val wrong = listOf(
            ComboInput(" ", listOf(MealFoodInput(k.rice.id, 50.0, "g"))) to HttpStatusCode.BadRequest,
            ComboInput("Snack", emptyList()) to HttpStatusCode.BadRequest,
            ComboInput("Snack", listOf(MealFoodInput(k.rice.id, 0.0, "g"))) to HttpStatusCode.BadRequest,
            ComboInput("Snack", listOf(MealFoodInput(k.rice.id, 1.0, "bar"))) to HttpStatusCode.BadRequest,
            ComboInput("Snack", List(FoodLogging.MAX_FOODS + 1) { MealFoodInput(k.rice.id, 1.0, "g") }) to HttpStatusCode.BadRequest,
            ComboInput("Snack", listOf(MealFoodInput(999999, 1.0, "g"))) to HttpStatusCode.NotFound,
        )
        for ((input, status) in wrong) {
            answer(http.post("/api/combos") { setBody(input) }, status)
            answer(http.put("/api/combos/${snack.id}") { setBody(input) }, status)
        }
        answer(http.put("/api/combos/${snack.id}/name") { setBody(ComboName("")) }, HttpStatusCode.BadRequest)
        assertEquals(listOf(breakfast, changed), http.combos())

        // Deleted; once gone, it is not there to rename, change or delete.
        answer(http.delete("/api/combos/${snack.id}"), HttpStatusCode.NoContent)
        assertEquals(listOf(breakfast), http.combos())
        answer(http.delete("/api/combos/${snack.id}"), HttpStatusCode.NotFound)
        answer(http.put("/api/combos/${snack.id}/name") { setBody(ComboName("Back")) }, HttpStatusCode.NotFound)
        answer(http.put("/api/combos/${snack.id}") { setBody(ComboInput("Back", listOf(MealFoodInput(k.rice.id, 1.0, "g")))) }, HttpStatusCode.NotFound)
        answer(http.delete("/api/combos/snack"), HttpStatusCode.BadRequest)
    }

    @Test
    fun aComboLoggedIsOneNamedGroupOfTheDayThatStaysAsLoggedWhenTheComboChanges() = testApplication {
        start()
        val http = clientFor("alice")
        val k = http.kitchen()
        val lunch = http.newCombo("Lunch", MealFoodInput(k.rice.id, 150.0, "g"), MealFoodInput(k.banana.id, 1.0, "piece"))

        // 150 g rice: 525 kcal, 10.5 g protein, 117 g carbs, 1.5 g fat, 3 g fibre; a banana 108, 1.2, 24, 0, 2.4.
        val day = http.logCombo(lunch.id, "12:30")
        val group = day.groups.single()
        assertEquals(Triple("Lunch", "12:30", listOf("150 g Rice", "1 piece Banana")), Triple(group.name, group.time, group.entries.map { it.description }))
        assertEquals(listOf(633.0, 11.7, 141.0, 1.5, 5.4), numbers(day.eaten))
        assertEquals(day.copy(addedEntryIds = emptyList()), http.diary(), "the day reads back as logged")

        // The combo changed, renamed and its food's values changed: the group stays as it was logged.
        http.put("/api/combos/${lunch.id}") { setBody(ComboInput("Big lunch", listOf(MealFoodInput(k.rice.id, 300.0, "g")))) }
        http.put("/api/ingredients/${k.banana.id}") { setBody(IngredientInput("Banana", 9102, gramsPerPiece = 120.0)) }
        assertEquals(day.copy(addedEntryIds = emptyList()), http.diary())

        // Logged again, it logs what it holds now, by the values of now, in a group of its own.
        val again = http.logCombo(lunch.id, "18:00")
        assertEquals(listOf("Lunch" to listOf("150 g Rice", "1 piece Banana"), "Big lunch" to listOf("300 g Rice")), timeline(again))
        assertEquals(listOf(1683.0, 32.7, 375.0, 4.5, 11.4), numbers(again.eaten))
        answer(http.post("/api/diary/combos") { setBody(LogComboInput(date, "noon", lunch.id)) }, HttpStatusCode.BadRequest)

        // Deleted, it leaves both groups with their names.
        http.delete("/api/combos/${lunch.id}")
        assertEquals(again.copy(addedEntryIds = emptyList()), http.diary())
        answer(http.post("/api/diary/combos") { setBody(LogComboInput(date, "19:00", lunch.id)) }, HttpStatusCode.NotFound)

        // An entry moved to another time leaves the named group for one without a name; the group keeps its name.
        val rice = again.groups.first().entries.first()
        val moved = answer(http.put("/api/diary/entries/${rice.id}/time") { setBody(EntryTimeInput("07:00")) }, HttpStatusCode.OK).body<DiaryDay>()
        assertEquals(listOf(null to listOf("150 g Rice"), "Lunch" to listOf("1 piece Banana"), "Big lunch" to listOf("300 g Rice")), timeline(moved))
        // Foods logged one by one have no name.
        assertEquals(null, http.post("/api/diary/foods") { setBody(LogFoodsInput(date, "20:00", listOf(MealFoodInput(k.bar.id, 1.0, "bar")))) }.body<DiaryDay>().groups.last().name)
    }

    @Test
    fun aComboIsMadeFromAGroupOfTheDay() = testApplication {
        start()
        val http = clientFor("alice")
        val k = http.kitchen()
        val day = http.post("/api/diary/foods") {
            setBody(LogFoodsInput(date, "08:00", listOf(MealFoodInput(k.rice.id, 80.0, "g"), MealFoodInput(k.banana.id, 1.0, "piece"), MealFoodInput(k.bar.id, 1.0, "bar"))))
        }.body<DiaryDay>()
        val breakfast = day.groups.single()

        // The bar is gone from the catalogue since: a combo holds the foods still there, in the order logged.
        deleteFood(k.bar)
        val before = http.diary()
        val made = answer(http.post("/api/combos/from-group") { setBody(ComboFromGroupInput(breakfast.id, " Breakfast ")) }, HttpStatusCode.Created).body<Combo>()
        assertEquals(Combo(made.id, "Breakfast", listOf(ComboFood(k.rice.id, "Rice", 80.0, "g"), ComboFood(k.banana.id, "Banana", 1.0, "piece"))), made)
        assertEquals(listOf(made), http.combos())
        assertEquals(before, http.diary(), "the group is as it was")

        // Logged, it counts what those foods counted in the group.
        val logged = http.logCombo(made.id, "09:00").groups.last()
        assertEquals(breakfast.entries.take(2).map { it.description to it.kcal }, logged.entries.map { it.description to it.kcal })

        // A group of a typed entry has no food to make one of; a group not there, or a name that is none, neither.
        val typed = http.post("/api/diary/typed") { setBody(LogTypedInput(date, "10:00", TypedEntry("Tea", 2.0))) }.body<DiaryDay>().groups.last()
        answer(http.post("/api/combos/from-group") { setBody(ComboFromGroupInput(typed.id, "Tea")) }, HttpStatusCode.Conflict)
        answer(http.post("/api/combos/from-group") { setBody(ComboFromGroupInput(999999, "Nothing")) }, HttpStatusCode.NotFound)
        answer(http.post("/api/combos/from-group") { setBody(ComboFromGroupInput(breakfast.id, " ")) }, HttpStatusCode.BadRequest)
        assertEquals(listOf(made), http.combos())
    }

    @Test
    fun aComboWithADeletedFoodKeepsItsNameSaysItIsGoneAndLogsTheRest() = testApplication {
        start()
        val http = clientFor("alice")
        val k = http.kitchen()
        val snack = http.newCombo("Snack", MealFoodInput(k.banana.id, 1.0, "piece"), MealFoodInput(k.bar.id, 1.0, "bar"))

        // The bar deleted: the combo keeps its name, and says it is gone by having no food.
        deleteFood(k.bar)
        val withGone = http.combos().single()
        assertEquals(listOf(ComboFood(k.banana.id, "Banana", 1.0, "piece"), ComboFood(null, "Protein bar", 1.0, "bar")), withGone.foods)

        // Logged, it logs the banana alone, in a group with the combo's name.
        val day = http.logCombo(snack.id, "15:00")
        assertEquals(listOf("Snack" to listOf("1 piece Banana")), timeline(day))
        assertEquals(listOf(108.0, 1.2, 24.0, 0.0, 2.4), numbers(day.eaten))

        // Renamed, it keeps the gone food; with no food left there is nothing to log.
        val renamed = answer(http.put("/api/combos/${snack.id}/name") { setBody(ComboName("Old snack")) }, HttpStatusCode.OK).body<Combo>()
        assertEquals(withGone.foods, renamed.foods)
        deleteFood(k.banana)
        assertEquals(listOf(ComboFood(null, "Banana", 1.0, "piece"), ComboFood(null, "Protein bar", 1.0, "bar")), http.combos().single().foods)
        val logged = http.diary()
        val refused = answer(http.post("/api/diary/combos") { setBody(LogComboInput(date, "16:00", snack.id)) }, HttpStatusCode.Conflict).bodyAsText()
        assertTrue("Old snack" in refused, refused)
        assertEquals(logged, http.diary(), "nothing more was logged")

        // Changed, it holds the foods sent: the gone ones cannot be sent, so they are gone from it.
        val changed = answer(http.put("/api/combos/${snack.id}") { setBody(ComboInput("Snack", listOf(MealFoodInput(k.rice.id, 50.0, "g")))) }, HttpStatusCode.OK).body<Combo>()
        assertEquals(listOf(ComboFood(k.rice.id, "Rice", 50.0, "g")), changed.foods)
    }
}
