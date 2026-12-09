package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.api.ActivityLevel
import dev.tobins.mealplanner.api.NotificationFacts
import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.Sex
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.WeighInDue
import dev.tobins.mealplanner.server.ServerConfig
import dev.tobins.mealplanner.server.TestTokens
import dev.tobins.mealplanner.server.UserScope
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.ingredients.FoodStore
import dev.tobins.mealplanner.server.ingredients.NevoFoods
import dev.tobins.mealplanner.server.module
import dev.tobins.mealplanner.server.openDatabase
import dev.tobins.mealplanner.server.prices.PriceScope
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
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * What `GET /api/notifications` says is due (issue 225), on the server's day, which a test sets through [UserScope]'s
 * today: the weigh-in. The facts of the features issue 479 removed stay empty, as the installed app still reads them.
 */
class NotificationsTest {
    private class Offers(override val store: Store, val offers: List<Offer>) : OfferSource {
        override suspend fun fetch() = offers
    }

    /** Monday 16 November 2026, the server's day of the routes. */
    private val week = "2026-11-16"

    /** Chicken at Jumbo on Monday and Tuesday only. */
    private val chickenOffer = Offer(Store.JUMBO, "Jumbo Kipfilet 1 kg", "25% korting", packSize = "1 kg", validFrom = week, validUntil = "2026-11-17")

    private lateinit var db: Database

    private fun ApplicationTestBuilder.start(vararg offers: Offer) {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        db = openDatabase(config.databaseUrl).second
        val sources = offers.groupBy { it.store }.map { (store, theirs) -> Offers(store, theirs) }
        application { module(config, db, sources, priceSource = null, verifier = TestTokens, today = { LocalDate.parse(week) }) }
    }

    private fun ApplicationTestBuilder.clientFor(token: String): HttpClient = createClient {
        install(ContentNegotiation) { json() }
        defaultRequest {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
        }
    }

    private fun accountId(token: String) = db.userQueries.selectBySubject("sub-$token").executeAsOne().id

    /** What is due for the account of [token] when the server's today is [day]. */
    private fun facts(day: String, token: String = "t", phoneDay: String? = null): NotificationFacts {
        val foods = NevoFoods(FoodStore(db))
        val priceScope = PriceScope(db, emptyList(), null, foods)
        val offers = priceScope.offers
        val prices = priceScope.prices
        return UserScope(accountId(token), db, foods, offers, prices, createTempDirectory("pictures").toFile(), today = { LocalDate.parse(day) })
            .notifications.facts(phoneDay?.let(LocalDate::parse))
    }

    /** A profile, which the weigh-in needs, and the offers stored. */
    private suspend fun HttpClient.ready(): HttpClient = apply {
        put("/api/profile") { setBody(Profile(90.0, 180.0, 30, Sex.MALE, ActivityLevel.LIGHT, kcalOverride = 2000)) }
        post("/api/offers/refresh")
    }

    // --- Weigh-in

    @Test
    fun aWeighInIsDueOnceTheNewestIsAWeekOld() = testApplication {
        start()
        val http = clientFor("t").ready()
        assertNull(facts("2026-11-17").weighIn, "never weighed")
        http.put("/api/weights/2026-11-03") { setBody(91.0) }
        http.put("/api/weights/2026-11-10") { setBody(90.0) }

        assertNull(facts("2026-11-16").weighIn, "six days")
        assertEquals(WeighInDue("2026-11-10", 7), facts("2026-11-17").weighIn)
        assertEquals(WeighInDue("2026-11-10", 9), facts("2026-11-19").weighIn)
        http.put("/api/weights/2026-11-18") { setBody(89.5) }
        assertNull(facts("2026-11-19").weighIn, "entered")

        // Without a profile there is nothing the weight is for.
        val bob = clientFor("bob")
        bob.put("/api/weights/2026-11-01") { setBody(80.0) }
        assertNull(facts("2026-11-19", "bob").weighIn)
    }

    @Test
    fun theDailyWeighInIsDueOnTheAppsDayWithoutAWeighingWhateverTheNewestIs() = testApplication {
        start()
        val http = clientFor("t").ready()
        assertEquals("2026-11-17", facts("2026-11-17", phoneDay = "2026-11-17").weighInDay, "never weighed")
        http.put("/api/weights/2026-11-16") { setBody(90.0) }

        assertEquals("2026-11-17", facts("2026-11-17", phoneDay = "2026-11-17").weighInDay, "yesterday's weighing is no weighing of today")
        assertNull(facts("2026-11-17", phoneDay = "2026-11-16").weighInDay, "a weighing that day")
        assertNull(facts("2026-11-17").weighInDay, "an app that does not say its day (v0.1.16) is not asked")
        http.put("/api/weights/2026-11-17") { setBody(89.5) }
        assertNull(facts("2026-11-17", phoneDay = "2026-11-17").weighInDay, "entered")

        // A phone whose day differs from the server's: the phone's day counts, not the server's.
        assertEquals("2026-11-18", facts("2026-11-17", phoneDay = "2026-11-18").weighInDay, "the phone is a day ahead")
        assertNull(facts("2026-11-18", phoneDay = "2026-11-17").weighInDay, "the phone is a day behind and has weighed")

        val bob = clientFor("bob")
        bob.put("/api/weights/2026-11-01") { setBody(80.0) }
        assertNull(facts("2026-11-19", "bob", phoneDay = "2026-11-19").weighInDay, "no profile")
    }

    @Test
    fun theRouteTakesTheAppsDayAndAnswersAsBeforeWithoutIt() = testApplication {
        start()
        val http = clientFor("t").ready()
        assertNull(http.get("/api/notifications").body<NotificationFacts>().weighInDay)
        assertEquals("2026-11-17", http.get("/api/notifications?today=2026-11-17").body<NotificationFacts>().weighInDay)
        http.put("/api/weights/2026-11-17") { setBody(89.5) }
        assertNull(http.get("/api/notifications?today=2026-11-17").body<NotificationFacts>().weighInDay)
        assertEquals(HttpStatusCode.BadRequest, http.get("/api/notifications?today=tomorrow").status)
    }

    @Test
    fun anAccountWithNothingDueHasEmptyFacts() = testApplication {
        start(chickenOffer)
        clientFor("t").ready()
        assertEquals(NotificationFacts("2026-11-17"), facts("2026-11-17"))
    }

    @Test
    fun theRouteAnswersTheWeighInAndLeavesTheFactsOfRemovedFeaturesEmpty() = testApplication {
        start(chickenOffer)
        val http = clientFor("t").ready()
        http.put("/api/weights/2026-11-02") { setBody(90.0) }
        // An offer at one of the account's stores ends tomorrow and nothing is planned: neither is due any more.
        assertEquals(NotificationFacts(week, weighIn = WeighInDue("2026-11-02", 14)), http.get("/api/notifications").body<NotificationFacts>())
    }
}
