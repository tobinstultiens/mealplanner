package dev.tobins.mealplanner.server.prices

import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.RankedOffers
import dev.tobins.mealplanner.api.ShopsSetting
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.server.ServerConfig
import dev.tobins.mealplanner.server.TestTokens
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
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** `GET /api/offers/ranked` (issue 573): the week's offers at the account's stores, the biggest saving first, cut to the limit. */
class RankedOffersApiTest {
    /** The week asked for: Monday 14 December 2026 to Sunday 20 December. */
    private val monday = LocalDate.parse("2026-12-14")

    private class Source(override val store: Store, val offers: List<Offer>) : OfferSource {
        override suspend fun fetch() = offers
    }

    private fun offer(store: Store, title: String, deal: String?, price: Double? = null, originalPrice: Double? = null, from: Long = 0, until: Long = 6) =
        Offer(store, title, deal, price, originalPrice, validFrom = monday.plusDays(from).toString(), validUntil = monday.plusDays(until).toString())

    private fun ApplicationTestBuilder.start(vararg sources: OfferSource): HttpClient {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        application { module(config, openDatabase(config.databaseUrl).second, sources.toList(), priceSource = null, verifier = TestTokens, today = { monday.plusDays(2) }) }
        return createClient {
            install(ContentNegotiation) { json() }
            defaultRequest {
                bearerAuth("anna")
                contentType(ContentType.Application.Json)
            }
        }
    }

    private suspend fun HttpClient.ranked(week: String? = null) =
        get("/api/offers/ranked" + (week?.let { "?week=$it" } ?: "")).body<RankedOffers>()

    @Test
    fun theBiggestSavingComesFirstAndTheListIsCutToTheLimit() = testApplication {
        // 35 offers from 1% to 35% off, stored by title, the smallest saving first; two that take half off, one by more
        // euros a pack; one whose deal cannot be read, first by title.
        val percents = (1..35).map { offer(Store.AH, "AH Product %02d".format(it), "$it% korting") }
        val halves = listOf(
            offer(Store.AH, "AH Cheap pair", "1+1 gratis", originalPrice = 1.00),
            offer(Store.AH, "AH Dear pair", "1+1 gratis", originalPrice = 8.00),
        )
        val unread = offer(Store.AH, "AH Aaa mystery", "Bonus")
        val http = start(Source(Store.AH, percents + halves + unread))
        http.post("/api/offers/refresh")

        val ranked = http.ranked(monday.toString())

        assertEquals("2026-12-14", ranked.weekStart)
        assertEquals(38, ranked.total, "every offer of the week is counted")
        assertEquals(RankedOffers.MAX, ranked.offers.size)
        val titles = ranked.offers.map { it.title }
        assertEquals(listOf("AH Dear pair", "AH Cheap pair"), titles.take(2), "half off first, the more euros off a pack before the fewer")
        assertEquals(listOf("35%", "34%", "33%"), ranked.offers.drop(2).take(3).map { it.deal!!.substringBefore(' ') })
        assertEquals("8% korting", ranked.offers.last().deal, "the smallest savings and the unread deal are cut")
        assertTrue("AH Aaa mystery" !in titles)
    }

    @Test
    fun onlyTheAccountsStoresAndTheWeekCountAndAProductIsListedOnce() = testApplication {
        val ah = Source(
            Store.AH,
            listOf(
                offer(Store.AH, "AH Kipdijfilet", "25% korting"),
                // Last week's and next week's offers are not this week's.
                offer(Store.AH, "AH Last week", "50% korting", from = -7, until = -1),
                offer(Store.AH, "AH Next week", "50% korting", from = 7, until = 13),
            ),
        )
        // Jumbo's week runs Wednesday to Tuesday: the leek ends on Tuesday and is offered again from Wednesday, deeper.
        val jumbo = Source(
            Store.JUMBO,
            listOf(
                offer(Store.JUMBO, "Jumbo Prei", "10% korting", from = -6, until = 1),
                offer(Store.JUMBO, "Jumbo Prei", "30% korting", from = 2, until = 8),
            ),
        )
        val lidl = Source(Store.LIDL, listOf(offer(Store.LIDL, "Rode linzen", "40% korting")))
        val http = start(ah, jumbo, lidl)
        http.post("/api/offers/refresh")

        // Never chosen: every store.
        val all = http.ranked(monday.toString())
        assertEquals(listOf("Rode linzen" to "40% korting", "Jumbo Prei" to "30% korting", "AH Kipdijfilet" to "25% korting"), all.offers.map { it.title to it.deal })
        assertEquals(3, all.total)

        http.put("/api/shops") { setBody(ShopsSetting(listOf(Store.AH, Store.JUMBO))) }
        assertEquals(listOf("Jumbo Prei", "AH Kipdijfilet"), http.ranked(monday.toString()).offers.map { it.title }, "no Lidl")
        // Any day names its week, and no day is the server's today (Wednesday 16 December).
        assertEquals(listOf("Jumbo Prei", "AH Kipdijfilet"), http.ranked("2026-12-20").offers.map { it.title })
        assertEquals("2026-12-14", http.ranked().weekStart)
        assertEquals(listOf("AH Next week", "Jumbo Prei"), http.ranked("2026-12-21").offers.map { it.title }, "the leek runs into next week")
    }

    @Test
    fun aWeekThatIsNoDateIsRefusedAndAStrangerIsNotLetIn() = testApplication {
        val http = start()
        assertEquals(HttpStatusCode.BadRequest, http.get("/api/offers/ranked?week=next").status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/offers/ranked").status)
        assertEquals(RankedOffers("2026-12-14", emptyList(), 0), http.ranked(), "no offers yet: an empty list")
    }
}
