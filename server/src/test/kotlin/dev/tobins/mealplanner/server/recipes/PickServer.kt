package dev.tobins.mealplanner.server.recipes

import app.cash.sqldelight.db.SqlDriver
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.PickInput
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.api.WeekPicks
import dev.tobins.mealplanner.server.ServerConfig
import dev.tobins.mealplanner.server.TestTokens
import dev.tobins.mealplanner.server.module
import dev.tobins.mealplanner.server.openDatabase
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.bearerAuth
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
import java.time.LocalDate
import kotlin.io.path.createTempFile
import kotlin.test.assertEquals

/** The Monday the server's today is in the tests of the picks and the ranking (issue 471). */
internal const val PICK_WEEK = "2026-11-16"

/**
 * Per 100 g: beef 150 kcal, 20 g protein, 4 g fat, 0 g carbs, 1 g fibre; chicken 110, 23, 2, 0, 0; lentils 120, 9, 0, 17,
 * 7; lettuce 15, 1, 0, 2, 2.
 */
private val PICK_NEVO = listOf(
    "\"NEVO-versie/NEVO-version\"|\"Voedingsmiddelgroep\"|\"Food group\"|\"NEVO-code\"|\"Voedingsmiddelnaam/Dutch food name\"|\"Engelse naam/Food name\"|\"Synoniem\"|\"Hoeveelheid/Quantity\"|\"ENERCC (kcal)\"|\"PROT (g)\"|\"FAT (g)\"|\"FASAT (g)\"|\"CHO (g)\"|\"SUGAR (g)\"|\"FIBT (g)\"|\"NA (mg)\"",
    "NEVO-Online 2025 9.0|Vlees|Meat and poultry|9201|Pick rundvlees|Pick beef||per 100g|150|20|4|2|0|0|1|50",
    "NEVO-Online 2025 9.0|Vlees|Meat and poultry|9202|Pick kip|Pick chicken||per 100g|110|23|2|1|0|0|0|60",
    "NEVO-Online 2025 9.0|Peulvruchten|Legumes|9203|Pick linzen|Pick lentils||per 100g|120|9|0|0|17|1|7|2",
    "NEVO-Online 2025 9.0|Groente|Vegetables|9204|Pick sla|Pick lettuce||per 100g|15|1|0|0|2|1|2|5",
).joinToString("\r\n")

/**
 * A server on [PICK_WEEK] with the NEVO foods above. Beef and chicken cost €10 a kg at AH, lentils €4 and lettuce €5; that
 * week chicken is on offer at AH (30% off) and beef at Jumbo (half price). Its driver, for what no route does.
 */
internal fun ApplicationTestBuilder.pickServer(): SqlDriver {
    val config = ServerConfig(
        port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null,
        nevoFile = createTempFile("nevo", ".csv").toFile().apply { writeText(PICK_NEVO) },
    )
    val (driver, db) = openDatabase(config.databaseUrl)
    for ((name, perKg) in listOf("Beef" to 10.0, "Chicken" to 10.0, "Lentils" to 4.0, "Lettuce" to 5.0)) {
        db.priceQueries.upsertPrice(name, "AH", "AH $name", "1 kg", perKg, perKg, "2026-11-15T00:00:00Z", null, null, null)
    }
    db.planQueries.insertOffer("AH", "AH Chicken 1 kg", "30% korting", 7.0, 10.0, "1 kg", null, PICK_WEEK, "2026-11-22", null, null)
    db.planQueries.insertOffer("JUMBO", "Jumbo Beef 1 kg", "50% korting", 5.0, 10.0, "1 kg", null, PICK_WEEK, "2026-11-22", null, null)
    application { module(config, db, offerSources = emptyList(), priceSource = null, generator = null, verifier = TestTokens, today = { LocalDate.parse(PICK_WEEK) }) }
    return driver
}

internal fun ApplicationTestBuilder.pickClient(token: String): HttpClient = createClient {
    install(ContentNegotiation) { json() }
    defaultRequest {
        bearerAuth(token)
        contentType(ContentType.Application.Json)
    }
}

/** The account's beef, chicken, lentils and lettuce, each its NEVO food above. */
internal class PickKitchen(val beef: Ingredient, val chicken: Ingredient, val lentils: Ingredient, val lettuce: Ingredient)

internal suspend fun HttpClient.pickKitchen(): PickKitchen {
    suspend fun ingredient(name: String, nevoCode: Int) = post("/api/ingredients") { setBody(IngredientInput(name, nevoCode)) }.body<Ingredient>()
    return PickKitchen(ingredient("Beef", 9201), ingredient("Chicken", 9202), ingredient("Lentils", 9203), ingredient("Lettuce", 9204))
}

/** One of my recipes of [servings] and [ingredients] (`amount | unit | item` lines), linked by name to the kitchen's foods. */
internal suspend fun HttpClient.newRecipe(title: String, servings: Int, ingredients: String): RecipeSummary =
    answer(post("/api/recipes") { setBody(RecipeInput(title, servings, ingredients, "Cook.")) }, HttpStatusCode.Created).body<RecipeDetail>().summary

/** Picks recipe [recipeId] for [week] with [servings], or changes its servings; the week as it is then. */
internal suspend fun HttpClient.pick(recipeId: Long, servings: Int, week: String = PICK_WEEK): WeekPicks =
    answer(put("/api/picks/$week/$recipeId") { setBody(PickInput(servings)) }, HttpStatusCode.OK).body()

internal suspend fun answer(response: HttpResponse, status: HttpStatusCode): HttpResponse {
    assertEquals(status, response.status, response.bodyAsText())
    return response
}

/** [value] to the cent or the hundredth of a gram, to compare numbers worked out with doubles. */
internal fun rounded(value: Double?): Double? = value?.let { Math.round(it * 100) / 100.0 }
