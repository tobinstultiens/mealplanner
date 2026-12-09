package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.api.ActivityLevel
import dev.tobins.mealplanner.api.DiaryWeek
import dev.tobins.mealplanner.api.LogTypedInput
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

/** The week of the diary the Progress tab reads (issue 477): seven days, Monday to Sunday, each with its totals and its entries. */
class DiaryWeeksTest {
    private fun ApplicationTestBuilder.start() {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        val (_, db) = openDatabase(config.databaseUrl)
        application { module(config, db, offerSources = emptyList(), priceSource = null, generator = null, verifier = TestTokens, today = { LocalDate.parse("2026-11-18") }) }
    }

    private fun ApplicationTestBuilder.clientFor(token: String): HttpClient = createClient {
        install(ContentNegotiation) { json() }
        defaultRequest {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
        }
    }

    private suspend fun HttpClient.logTyped(date: String, kcal: Double) {
        val response = post("/api/diary/typed") { setBody(LogTypedInput(date, "12:00", TypedEntry("Lunch", kcal, proteinG = kcal / 10))) }
        assertEquals(HttpStatusCode.Created, response.status)
    }

    @Test
    fun aWeekHasSevenDaysFromMondayWithTheTotalsAndTheEntriesOfEach() = testApplication {
        start()
        val http = clientFor("alice")
        http.put("/api/profile") { setBody(Profile(80.0, 180.0, 30, Sex.MALE, ActivityLevel.LIGHT, kcalOverride = 1900)) }
        http.logTyped("2026-11-16", 1000.0)
        http.logTyped("2026-11-16", 880.0)
        http.logTyped("2026-11-18", 980.0)
        // Next week's Monday is not in this week.
        http.logTyped("2026-11-23", 500.0)

        // Any day of the week gives the same week, a Sunday as well as a Wednesday.
        val week = http.get("/api/diary/week/2026-11-18").body<DiaryWeek>()
        assertEquals(week, http.get("/api/diary/week/2026-11-22").body<DiaryWeek>())
        assertEquals("2026-11-16", week.from)
        assertEquals(1900, week.targets?.kcal)
        assertEquals((16..22).map { "2026-11-$it" }, week.days.map { it.date })
        assertEquals(listOf(2, 0, 1, 0, 0, 0, 0), week.days.map { it.entries })
        assertEquals(listOf(1880.0, 0.0, 980.0, 0.0, 0.0, 0.0, 0.0), week.days.map { it.eaten.kcal })
        assertEquals(188.0, week.days.first().eaten.proteinG, 0.001)
    }

    @Test
    fun aWeekReadsNoOtherAccountsDays() = testApplication {
        start()
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        alice.logTyped("2026-11-17", 1500.0)

        assertEquals(listOf(0, 1, 0, 0, 0, 0, 0), alice.get("/api/diary/week/2026-11-17").body<DiaryWeek>().days.map { it.entries })
        val others = bob.get("/api/diary/week/2026-11-17").body<DiaryWeek>()
        assertEquals(List(7) { 0 }, others.days.map { it.entries })
        assertEquals(List(7) { 0.0 }, others.days.map { it.eaten.kcal })
        assertEquals(null, others.targets)
    }

    @Test
    fun aDateThatCannotBeIsRefused() = testApplication {
        start()
        assertEquals(HttpStatusCode.BadRequest, clientFor("alice").get("/api/diary/week/soon").status)
    }
}
