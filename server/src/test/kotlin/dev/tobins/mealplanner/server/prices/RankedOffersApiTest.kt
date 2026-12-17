package dev.tobins.mealplanner.server.prices

import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.RankedOffers
import dev.tobins.mealplanner.api.ShopsSetting
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.pricing.DealTerms
import dev.tobins.mealplanner.server.ServerConfig
import dev.tobins.mealplanner.server.TestTokens
import dev.tobins.mealplanner.server.module
import dev.tobins.mealplanner.server.openDatabase
import dev.tobins.mealplanner.server.prices.offers.FoodOffers
import dev.tobins.mealplanner.server.prices.offers.LidlParser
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
import kotlinx.serialization.json.Json
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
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
    fun anAhOfferReading2eGratisRanksWithOneAndOneFreeAndALabelHasNoSaving() = testApplication {
        // "2e gratis" in the spellings AH uses is the second one free, half off two, as "1+1 gratis" is; "Feestfavoriet" is only a label.
        val offers = listOf(
            offer(Store.AH, "AH Label", "Feestfavoriet", originalPrice = 9.00),
            offer(Store.AH, "AH Lurpak", "2e gratis", originalPrice = 4.00),
            offer(Store.AH, "AH Chocomel", "1+1 gratis", originalPrice = 2.00),
            offer(Store.AH, "AH Aardappelen", "2e GRATIS", originalPrice = 3.99),
            offer(Store.AH, "AH Roerbak", "2e Gratis", originalPrice = 1.00),
            offer(Store.AH, "AH Kip", "25% korting"),
        )
        val http = start(Source(Store.AH, offers))
        http.post("/api/offers/refresh")

        val ranked = http.ranked(monday.toString())

        assertEquals(
            listOf("AH Lurpak", "AH Aardappelen", "AH Chocomel", "AH Roerbak", "AH Kip"),
            ranked.offers.map { it.title }.take(5),
            "half off first, the more euros off a pack before the fewer, whether it reads 1+1 or 2e gratis",
        )
        assertEquals("AH Label", ranked.offers.last().title, "a label names no saving: it comes last")
        assertEquals(0.5, DealTerms.of(offers[1]).paidShare)
        assertEquals(DealTerms.of(offers[2]).paidShare, DealTerms.of(offers[3]).paidShare)
        assertNull(DealTerms.of(offers[0]).paidShare)
    }

    @Test
    fun aLidlOfferAtItsLidlPlusPriceRanksBySavingBesideOtherStores() = testApplication {
        // Lidl's tiles of the week (fixture): with Lidl Plus the croissant takes 38% off, the quiche 25%, the dates 19%, the raisins 13%; the salmon has no Lidl Plus price.
        val lidl = LidlParser.page(checkNotNull(javaClass.getResource("/offers/lidl-plus-page.html")).readText())
        val ah = listOf(offer(Store.AH, "AH Kipdijfilet", "45% korting"), offer(Store.AH, "AH Kaas", "30% korting"), offer(Store.AH, "AH Brood", "10% korting"))
        val http = start(Source(Store.AH, ah), Source(Store.LIDL, lidl))
        http.post("/api/offers/refresh")

        val titles = http.ranked(monday.toString()).offers.map { it.title }

        assertEquals(listOf("AH Kipdijfilet", "Roombotercroissant", "AH Kaas", "Chef Select Quiche", "Dadels Medjoul", "BELBAKE Rozijnen", "AH Brood"), titles.take(7))
        val croissant = http.ranked(monday.toString()).offers.first { it.title == "Roombotercroissant" }
        assertEquals("38% korting · met Lidl Plus", croissant.deal)
        assertTrue(titles.indexOf("NAUTICA Gerookte zalm") > titles.indexOf("AH Brood"), "a Lidl offer without a Lidl Plus price has no saving and comes last")
    }

    @Test
    fun ofEqualSavingsTheStoresTakeTurnsAndABiggerSavingStillComesFirst() = testApplication {
        // Jumbo has four "1+1 gratis" that sort first by name, AH two and Lidl one; Lidl has the one bigger saving, AH a smaller one.
        val http = start(
            Source(Store.AH, listOf(offer(Store.AH, "AH Appel", "1+1 gratis"), offer(Store.AH, "AH Brood", "1+1 gratis"), offer(Store.AH, "AH Kaas", "10% korting"))),
            Source(Store.JUMBO, listOf("Jumbo A", "Jumbo B", "Jumbo C", "Jumbo D").map { offer(Store.JUMBO, it, "1+1 gratis") }),
            Source(Store.LIDL, listOf(offer(Store.LIDL, "Lidl Zout", "1+1 gratis"), offer(Store.LIDL, "Lidl Rijst", "60% korting"))),
        )
        http.post("/api/offers/refresh")

        val titles = http.ranked(monday.toString()).offers.map { it.title }

        assertEquals(
            listOf("Lidl Rijst", "AH Appel", "Jumbo A", "Lidl Zout", "AH Brood", "Jumbo B", "Jumbo C", "Jumbo D", "AH Kaas"),
            titles,
            "60% off first; then AH, Jumbo and Lidl in turns at half off; the rest of Jumbo's after theirs; 10% last",
        )
        assertEquals(titles, http.ranked(monday.toString()).offers.map { it.title }, "the same every time")
    }

    @Test
    fun aRealWeeksSmallestSavingShownHasEveryStoreThatOffersIt() = testApplication {
        val week = Json.decodeFromString<List<Offer>>(
            checkNotNull(RankedOffersApiTest::class.java.getResource("/offers/week-2026-12-14.json")).readText(),
        )
        val http = start(*Store.entries.map { store -> Source(store, week.filter { it.store == store }) }.toTypedArray())
        http.post("/api/offers/refresh")

        val shown = http.ranked(monday.toString()).offers
        fun partOff(offer: Offer) = DealTerms.of(offer).paidShare?.let { Math.round((1 - it) * 10_000) }
        val smallest = shown.mapNotNull { partOff(it) }.min()
        val storesAtSmallest = week.filter { FoodOffers.isFood(it) && partOff(it) == smallest }.map { it.store }.toSet()

        assertTrue(storesAtSmallest.size > 1, "the week has more than one store at the smallest saving shown")
        assertEquals(storesAtSmallest, shown.filter { partOff(it) == smallest }.map { it.store }.toSet(), "each of them has a line")
    }

    @Test
    fun aWeekThatIsNoDateIsRefusedAndAStrangerIsNotLetIn() = testApplication {
        val http = start()
        assertEquals(HttpStatusCode.BadRequest, http.get("/api/offers/ranked?week=next").status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/offers/ranked").status)
        assertEquals(RankedOffers("2026-12-14", emptyList(), 0), http.ranked(), "no offers yet: an empty list")
    }

    @Test
    fun onlyOffersOnFoodAndDrinkAreListedAndCounted() = testApplication {
        fun withCategory(offer: Offer, category: String?) = offer.copy(category = category)
        val http = start(
            Source(
                Store.AH,
                listOf(
                    withCategory(offer(Store.AH, "AH Kipdijfilet", "25% korting"), "Vlees"),
                    withCategory(offer(Store.AH, "Alle dierensnacks", "50% korting"), "Huisdier"),
                ),
            ),
            Source(
                Store.JUMBO,
                listOf(
                    withCategory(offer(Store.JUMBO, "Alle Glorix toiletblokken", "2+3 gratis"), "Huishouden en dieren"),
                    withCategory(offer(Store.JUMBO, "Alle Nivea", "40% korting"), "Drogisterij en gezondheid"),
                    withCategory(offer(Store.JUMBO, "Alle Malt Whiskies", "30% korting"), "Overig"),
                    // A row stored before the category was read: listed until the next fetch gives it one.
                    offer(Store.JUMBO, "Jumbo Prei", "10% korting"),
                ),
            ),
        )
        http.post("/api/offers/refresh")

        val ranked = http.ranked(monday.toString())

        assertEquals(listOf("Alle Malt Whiskies", "AH Kipdijfilet", "Jumbo Prei"), ranked.offers.map { it.title })
        assertEquals(3, ranked.total, "the count is of the offers the list is cut from")
    }

    @Test
    fun aRealWeeksFirst30OffersHoldNoCleaningOrPersonalCareProduct() = testApplication {
        val week = Json.decodeFromString<List<Offer>>(
            checkNotNull(RankedOffersApiTest::class.java.getResource("/offers/week-2026-12-14.json")).readText(),
        )
        val http = start(*Store.entries.map { store -> Source(store, week.filter { it.store == store }) }.toTypedArray())
        http.post("/api/offers/refresh")

        val ranked = http.ranked(monday.toString())

        assertEquals(RankedOffers.MAX, ranked.offers.size)
        // A product offered twice in the week counts once, and one that starts next week not at all.
        val thisWeek = week.filter { it.validFrom <= "2026-12-20" && it.validUntil >= "2026-12-14" }
        assertEquals(thisWeek.map { it.store to it.title }.toSet().size - NON_FOOD_OF_THE_WEEK.size, ranked.total)
        assertEquals(emptyList(), ranked.offers.filter { it.store to it.title in NON_FOOD_OF_THE_WEEK })
    }

    /** What the rule keeps out and lets through in the week's offers, against the list made by hand below. */
    @Test
    fun theRuleLeavesOutNoFoodOfTheWeekAndLetsNoNonFoodThrough() {
        val week = Json.decodeFromString<List<Offer>>(
            checkNotNull(RankedOffersApiTest::class.java.getResource("/offers/week-2026-12-14.json")).readText(),
        )
        val kept = week.filter { FoodOffers.isFood(it) }.map { it.store to it.title }.toSet()
        val byHand = week.map { it.store to it.title }.toSet() - NON_FOOD_OF_THE_WEEK
        assertEquals(emptySet(), byHand - kept, "food left out")
        assertEquals(emptySet(), kept - byHand, "non-food let through")
    }

    private companion object {
        /** The offers of the fixture week (14 to 20 December 2026) that are no food or drink, read by hand from their titles. */
        val NON_FOOD_OF_THE_WEEK: Set<Pair<Store, String>> = setOf(
            Store.AH to "Alle dierensnacks",
            Store.AH to "Alle Perfect Fit en Sheba maaltijdzakjes",
            Store.AH to "Rosewood honden- of kattenspeeltjes",
            Store.LIDL to "CIEN Tissuedoos aloë-vera",
            Store.JUMBO to "Samen spellen spelen",
            Store.JUMBO to "Alle Hema panty's",
            Store.JUMBO to "Pampers duo verpakkingen",
        ) + listOf(
            "Alle Ariel pods, Lenor wasverzachter of geurparels, Antikal, Ambi Pur of Swiffer",
            "Alle Dreft 3-in-1 spray of Max Power",
            "Alle Dreft vaatwastabletten",
            "Alle Finish",
            "Alle Glade of Blue Wonder",
            "Alle Glorix toiletblokken",
            "Alle Robijn",
            "Alle Sun, Cif of Glorix zonder bleek",
            "Fleuril wasmiddel, Reus wasmiddel & Witte Reus toiletblokken",
            "Neutral",
            "Page sensitive of compleet schoon",
            "Robijn, Glorix of Sun",
            "Alle Andrélon",
            "Alle Aquafresh, Sensodyne of Parodontax",
            "Alle Axe",
            "Alle Gillette of Kneipp",
            "Alle Listerine of Smyle",
            "Alle Nivea",
            "Alle Sanex of Palmolive",
            "Alle Syoss of Schauma",
            "Page vochtig toiletpapier of Kleenex zakdoekjes of tissues",
        ).map { Store.JUMBO to it }
    }
}
