package dev.tobins.mealplanner.server

import dev.tobins.mealplanner.api.ProductComparison
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.released.api.FoodBasis
import dev.tobins.mealplanner.released.api.Ingredient
import dev.tobins.mealplanner.released.api.IngredientInput
import dev.tobins.mealplanner.released.api.LabelNutrition
import dev.tobins.mealplanner.released.api.LabelSource
import dev.tobins.mealplanner.released.api.Nutrition
import dev.tobins.mealplanner.server.ingredients.products.BarcodeSource
import dev.tobins.mealplanner.server.ingredients.products.ProductValues
import dev.tobins.mealplanner.server.ingredients.products.StoreListing
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import dev.tobins.mealplanner.api.FoodBasis as NewFoodBasis
import dev.tobins.mealplanner.api.IngredientInput as NewIngredientInput
import dev.tobins.mealplanner.api.LabelNutrition as NewLabelNutrition
import dev.tobins.mealplanner.api.Nutrition as NewNutrition

/**
 * A food whose label came from a Jumbo product (`jumbo:<sku>`, issue 715), which the app writes since the installed one was
 * released, read and saved again by the installed app's types (frozen in `released/`, see `ReleasedAppTest`). The installed
 * app knows no Jumbo source: its `LabelSource` reads the text as no source, and it sends the text back as it read it, so the
 * food stays the product it was made from.
 */
class ReleasedAppReadsJumboSourceTest {
    private val jumbo = object : BarcodeSource {
        override val store = Store.JUMBO
        override suspend fun list(word: String) = listOf(StoreListing("778049ZK", "Jumbo Low carb wraps", values = ProductValues.NONE))
        override suspend fun listing(barcode: String): StoreListing? = null
        override suspend fun values(listing: StoreListing) = ProductValues.NONE
    }

    /** The server, and a client of the installed app ([releasedJson]); [fresh] is one of the app of today. */
    private fun ApplicationTestBuilder.start(fresh: Boolean = false): HttpClient {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        application {
            module(config, openDatabase(config.databaseUrl).second, offerSources = emptyList(), priceSource = null, verifier = TestTokens, productSources = listOf(jumbo))
        }
        return clientOf(fresh)
    }

    private fun ApplicationTestBuilder.clientOf(fresh: Boolean): HttpClient = createClient {
        install(ContentNegotiation) { if (fresh) json() else json(releasedJson) }
        defaultRequest {
            bearerAuth("alice")
            contentType(ContentType.Application.Json)
        }
    }

    private suspend inline fun <reified T> HttpResponse.read(): T {
        assertTrue(status.isSuccess(), "$status: ${bodyAsText()}")
        return releasedJson.decodeFromString<T>(bodyAsText())
    }

    @Test
    fun theInstalledAppReadsAFoodWithAJumboSourceAndSavesItBackAsTheSameProduct() = testApplication {
        val installed = start()
        val today = clientOf(fresh = true)
        // As the app of today saves Jumbo's product from the comparison: its source names the sku, Jumbo gave no barcode.
        val label = NewLabelNutrition(NewFoodBasis.PER_100_G, NewNutrition(214.0, 14.0, 8.0, null, 9.0, null, 21.0, null), source = "jumbo:778049ZK")
        assertTrue(today.post("/api/ingredients") { setBody(NewIngredientInput("Jumbo Low carb wraps", label = label)) }.status.isSuccess())

        val food = installed.get("/api/ingredients").read<List<Ingredient>>().single { it.name == "Jumbo Low carb wraps" }
        assertEquals("jumbo:778049ZK", food.label!!.source, "the text as it was saved")
        assertNull(LabelSource.parse(food.label!!.source), "the installed app knows no Jumbo source: values of another source")
        assertEquals(214.0, food.label!!.per100.kcal, "and counts its values as before")

        // Its form saves a value changed by hand with the source as it read it, without `;changed`.
        val changed = food.label!!.copy(per100 = food.label!!.per100.copy(kcal = 220.0))
        val saved = installed.put("/api/ingredients/${food.id}") { setBody(IngredientInput(food.name, label = changed)) }.read<Ingredient>()
        assertEquals(LabelNutrition(FoodBasis.PER_100_G, changed.per100, "jumbo:778049ZK"), saved.label)

        val products = today.get("/api/products/compare?q=wraps").body<ProductComparison>().products
        assertEquals(listOf(food.id), products.map { it.ingredientId }, "still the product it was made from")
    }
}
