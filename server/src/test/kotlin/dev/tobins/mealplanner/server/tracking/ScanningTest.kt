package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.LabelNutrition
import dev.tobins.mealplanner.api.LogFoodsInput
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.Portion
import dev.tobins.mealplanner.api.ScannedFood
import dev.tobins.mealplanner.server.ServerConfig
import dev.tobins.mealplanner.server.TestTokens
import dev.tobins.mealplanner.server.ingredients.products.RecordedSources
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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The account's own food of a scanned barcode (issue 523): found among the account's foods before any store is asked, and
 * never among another account's; a food saved from AH before its barcode was kept is found through AH's id.
 */
class ScanningTest {
    private val sources = RecordedSources()

    /** A barcode no recording has: AH and Open Food Facts do not know it. */
    private val bar = "8710000000005"

    /** The recorded drink yoghurt: AH knows it as product 61758. */
    private val yoghurt = "8712800035626"

    private fun ApplicationTestBuilder.start() {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        application {
            module(
                config, openDatabase(config.databaseUrl).second, offerSources = emptyList(), priceSource = null,
                verifier = TestTokens, products = sources.finder(),
            )
        }
    }

    private fun ApplicationTestBuilder.clientFor(token: String): HttpClient = createClient {
        install(ContentNegotiation) { json() }
        defaultRequest {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
        }
    }

    private fun label(kcal: Double, source: String? = null) =
        LabelNutrition(FoodBasis.PER_100_G, Nutrition(kcal, 30.0, null, null, null, null, null, null), source)

    private suspend fun HttpClient.food(input: IngredientInput): Ingredient = post("/api/ingredients") { setBody(input) }.body()

    private suspend fun HttpClient.scan(code: String): ScannedFood = get("/api/diary/barcode/$code").body()

    @Test
    fun aBarcodeFindsTheAccountsOwnProductAndNeverAnotherAccounts() = testApplication {
        start()
        val anna = clientFor("anna")
        val bob = clientFor("bob")
        val annasBar = anna.food(IngredientInput("Protein bar", label = label(360.0), portions = listOf(Portion("bar", 55.0)), barcode = bar))
        val bobsBar = bob.food(IngredientInput("Bob's bar", label = label(400.0), barcode = bar))
        // Anna logged her bar twice, the last time as 2 bars.
        anna.post("/api/diary/foods") { setBody(LogFoodsInput("2026-12-14", "16:00", listOf(MealFoodInput(annasBar.id, 1.0, "bar")))) }
        anna.post("/api/diary/foods") { setBody(LogFoodsInput("2026-12-15", "16:00", listOf(MealFoodInput(annasBar.id, 2.0, "bar")))) }
        sources.requests.clear()

        val annas = anna.scan(bar)
        assertEquals(ScannedFood(annasBar.copy(lastUnit = null), timesLogged = 2, lastAmount = 2.0, lastUnit = "bar"), annas.copy(food = annas.food?.copy(lastUnit = null)))
        assertEquals(bobsBar.id to 0, bob.scan(bar).let { it.food?.id to it.timesLogged })
        assertEquals(emptyList(), sources.requests, "no store is asked for a barcode an account has")

        // Carol has no bar of her own: Anna's and Bob's are not hers, and the stores do not know the barcode.
        assertNull(clientFor("carol").scan(bar).food)
    }

    @Test
    fun aFoodSavedFromOpenFoodFactsOrAhIsFoundByItsLabelsSourceAndOnlyAhIsAskedForAhs() = testApplication {
        start()
        val anna = clientFor("anna")
        val fromOff = anna.food(IngredientInput("Muesli", label = label(380.0, "off:$bar;changed")))
        val fromAh = anna.food(IngredientInput("Drink yoghurt", label = label(60.0, "ah:61758")))
        sources.requests.clear()

        assertEquals(fromOff.id, anna.scan(bar).food?.id)
        assertEquals(emptyList(), sources.requests)
        assertEquals(fromAh.id, anna.scan(yoghurt).food?.id)
        assertEquals(listOf("/mobile-services/product/search/v1/gtin/$yoghurt"), sources.requests.map { it.substringAfter(' ') }.filter { "gtin" in it })
        assertNull(clientFor("bob").scan(yoghurt).food, "another account's food from AH is not found")
    }

    @Test
    fun ownOnlyAnswersFromTheAccountsOwnFoodsAndNeverAsksAStore() = testApplication {
        start()
        val anna = clientFor("anna")
        val annasBar = anna.food(IngredientInput("Protein bar", label = label(360.0), barcode = bar))
        anna.food(IngredientInput("Drink yoghurt", label = label(60.0, "ah:61758")))
        clientFor("bob").food(IngredientInput("Bob's yoghurt", label = label(70.0), barcode = yoghurt))
        sources.requests.clear()

        assertEquals(annasBar.id, anna.scan("$bar?ownOnly=true").food?.id)
        // AH knows the yoghurt, and Anna's food came from there, but the stores are left out; Bob's food is not Anna's.
        assertNull(anna.scan("$yoghurt?ownOnly=true").food)
        assertNull(clientFor("carol").scan("$bar?ownOnly=true").food)
        assertEquals(emptyList(), sources.requests, "no store is asked with ownOnly")
    }

    @Test
    fun aBarcodeSavedAgainMovesToTheFoodItWasSavedWithAndATypoIsRefused() = testApplication {
        start()
        val anna = clientFor("anna")
        anna.food(IngredientInput("Old bar", label = label(300.0), barcode = bar))
        val newer = anna.food(IngredientInput("New bar", label = label(350.0), barcode = bar))
        assertEquals(newer.id, anna.scan(bar).food?.id)
        // Changed without a barcode, a food keeps the one it has.
        anna.put("/api/ingredients/${newer.id}") { setBody(IngredientInput("New bar", label = label(355.0))) }
        assertEquals(newer.id, anna.scan(bar).food?.id)

        assertEquals(HttpStatusCode.BadRequest, anna.get("/api/diary/barcode/12ab").status)
        assertEquals(HttpStatusCode.BadRequest, anna.post("/api/ingredients") { setBody(IngredientInput("Typo", barcode = "123")) }.status)
    }
}
