package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.PickInput
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.api.ShopsSetting
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.server.ServerConfig
import dev.tobins.mealplanner.server.TestTokens
import dev.tobins.mealplanner.server.addWholeBank
import dev.tobins.mealplanner.server.module
import dev.tobins.mealplanner.server.openDatabase
import dev.tobins.mealplanner.server.prices.offers.OfferSource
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
import java.io.File
import java.time.LocalDate
import kotlin.io.path.createTempDirectory
import kotlin.io.path.createTempFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** "Stores I shop at" as an account setting, and the offers and saving per store on the shopping list of the week's picks. */
class ShopsTest {
    private class FixedOffers(override val store: Store, val offers: List<Offer>) : OfferSource {
        override suspend fun fetch() = offers
    }

    private val week = "2026-11-16"

    /**
     * Five chicken and five beef dinners of 1.2 kg of meat for four. Chicken costs €20 a kg and beef €10, and Jumbo has
     * chicken at 70% off this week.
     */
    private fun ApplicationTestBuilder.start(): HttpClient {
        val nevo = listOf(
            "\"NEVO-versie/NEVO-version\"|\"Voedingsmiddelgroep\"|\"Food group\"|\"NEVO-code\"|\"Voedingsmiddelnaam/Dutch food name\"|\"Engelse naam/Food name\"|\"Synoniem\"|\"Hoeveelheid/Quantity\"|\"ENERCC (kcal)\"|\"PROT (g)\"|\"FAT (g)\"|\"FASAT (g)\"|\"CHO (g)\"|\"SUGAR (g)\"|\"FIBT (g)\"|\"NA (mg)\"",
            "NEVO-Online 2025 9.0|Vlees|Meat and poultry|2336|Rundvlees rauw|Beef raw||per 100g|200|20|13|5|0|0|0|60",
            "NEVO-Online 2025 9.0|Vlees|Meat and poultry|1634|Kipfilet rauw|Chicken fillet raw||per 100g|200|20|13|5|0|0|0|60",
        ).joinToString("\r\n")
        val repo = createTempDirectory("cooking").toFile()
        for (i in 0..4) {
            for (meat in listOf("beef", "chicken fillet")) {
                File(repo, "content/recipes/$meat-$i.md").apply { parentFile.mkdirs() }
                    .writeText("---\ntitle: ${meat.substringBefore(' ').replaceFirstChar { it.uppercase() }} $i\n---\n```ingredients\nservings: 4\n1200 | g | $meat\n```")
            }
        }
        val config = ServerConfig(
            port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = repo,
            nevoFile = createTempFile("nevo", ".csv").toFile().apply { writeText(nevo) },
        )
        val jumbo = FixedOffers(Store.JUMBO, listOf(Offer(Store.JUMBO, "Jumbo Kipfilet 1 kg", "70% korting", packSize = "1 kg", validFrom = week, validUntil = "2026-11-22")))
        application { module(config, openDatabase(config.databaseUrl).second, listOf(jumbo), priceSource = null, verifier = TestTokens, today = { LocalDate.parse(week) }) }
        return createClient {
            install(ContentNegotiation) { json() }
            defaultRequest {
                bearerAuth("t")
                contentType(ContentType.Application.Json)
            }
        }
    }

    /** The offers fetched, the meats priced, and the first chicken and the first beef dinner picked for four. */
    private suspend fun HttpClient.ready(): HttpClient = apply {
        post("/api/sync/cooking")
        addWholeBank()
        post("/api/offers/refresh")
        for ((name, price) in listOf("Beef" to 10.0, "Chicken fillet" to 20.0)) {
            val ingredient = get("/api/ingredients").body<List<Ingredient>>().single { it.name == name }
            put("/api/ingredients/${ingredient.id}") {
                setBody(IngredientInput(ingredient.name, ingredient.food?.nevoCode, ingredient.gramsPerPiece, ingredient.gramsPerMl, ingredient.category, pricePerKg = price))
            }
        }
        val recipes = get("/api/recipes").body<List<RecipeSummary>>()
        for (title in listOf("Chicken 0", "Beef 0")) {
            assertEquals(HttpStatusCode.OK, put("/api/picks/$week/${recipes.single { it.title == title }.id}") { setBody(PickInput(4)) }.status)
        }
    }

    private suspend fun HttpClient.list(): WeekShopping = get("/api/shopping/$week").body()

    private fun WeekShopping.row(name: String): ShoppingRow = groups.flatMap { it.rows }.single { it.name == name }

    /** The store whose group the row named [name] is in; null for the group of rows without an offer. */
    private fun WeekShopping.storeOf(name: String): Store? = groups.single { group -> group.rows.any { it.name == name } }.store

    @Test
    fun aStoreSwitchedOffNoLongerGivesItsOffersToTheList() = testApplication {
        val http = start().ready()

        // Every store counts until the account chooses: Jumbo's chicken is on offer, so its row is in Jumbo's group.
        val withJumbo = http.list()
        assertEquals(Store.JUMBO to Store.JUMBO, withJumbo.row("Chicken fillet").offer?.store to withJumbo.storeOf("Chicken fillet"))

        assertEquals(listOf(Store.AH, Store.LIDL), http.put("/api/shops") { setBody(ShopsSetting(listOf(Store.LIDL, Store.AH))) }.body<ShopsSetting>().stores)
        val withoutJumbo = http.list()
        assertNull(withoutJumbo.row("Chicken fillet").offer, "no offer at a store in use")
        assertNull(withoutJumbo.storeOf("Chicken fillet"))
        assertEquals(0.0, withoutJumbo.saving)

        // Back to every store.
        assertNull(http.put("/api/shops") { setBody(ShopsSetting(null)) }.body<ShopsSetting>().stores)
        assertEquals(Store.JUMBO, http.list().storeOf("Chicken fillet"))
    }

    @Test
    fun theStoresMustBeKnownAndAtLeastOne() = testApplication {
        val http = start()
        assertEquals(HttpStatusCode.BadRequest, http.put("/api/shops") { setBody(ShopsSetting(emptyList())) }.status)
        assertEquals(HttpStatusCode.BadRequest, http.put("/api/shops") { setBody("""{"stores":["ALDI"]}""") }.status)
        assertNull(http.get("/api/shops").body<ShopsSetting>().stores, "nothing was saved")
        val twice = http.put("/api/shops") { setBody("""{"stores":["LIDL","AH","LIDL"]}""") }.body<ShopsSetting>()
        assertEquals(listOf(Store.AH, Store.LIDL), twice.stores)
    }

    @Test
    fun anExtraStopSavesFiveEurosMoreUntilTheAccountSaysOtherwise() = testApplication {
        val http = start()
        suspend fun save(body: String) = http.put("/api/shops") { setBody(body) }
        suspend fun setting() = http.get("/api/shops").body<ShopsSetting>()
        assertEquals(ShopsSetting(null, leastSaving = 5.0), setting())

        assertEquals(ShopsSetting(listOf(Store.AH), 2.5), save("""{"stores":["AH"],"leastSaving":2.5}""").body<ShopsSetting>())
        // The installed app sends the stores alone, as does one that says null: the amount stays.
        assertEquals(ShopsSetting(listOf(Store.LIDL), 2.5), save("""{"stores":["LIDL"]}""").body<ShopsSetting>())
        assertEquals(ShopsSetting(null, 2.5), save("""{"leastSaving":null}""").body<ShopsSetting>())
        // Every offer counts, and the most there is.
        assertEquals(0.0, save("""{"leastSaving":0}""").body<ShopsSetting>().leastSaving)
        assertEquals(100.0, save("""{"stores":["AH"],"leastSaving":100}""").body<ShopsSetting>().leastSaving)

        // Nonsense is refused, and the stores sent with it are not saved either.
        for (amount in listOf("-0.01", "100.01", "1e999", "NaN", "\"NaN\"", "\"much\"")) {
            assertEquals(HttpStatusCode.BadRequest, save("""{"stores":["LIDL"],"leastSaving":$amount}""").status, amount)
        }
        assertEquals(ShopsSetting(listOf(Store.AH), 100.0), setting())
    }

    @Test
    fun aRowCarriesItsOffersShareAndWhatItSaves() = testApplication {
        val http = start().ready()

        val list = http.list()
        val chicken = list.row("Chicken fillet")
        assertEquals(1200.0, chicken.grams)
        assertEquals(0.3, assertNotNull(chicken.offer?.paidShare), 1e-9)
        // 70% off the €24 that 1.2 kg costs.
        assertEquals(16.8, assertNotNull(chicken.saving), 1e-9)
        assertEquals(16.8, list.groups.single { it.store == Store.JUMBO }.saving, 1e-9)
        val beef = list.row("Beef")
        assertNull(beef.offer)
        assertNull(beef.saving)
    }
}
