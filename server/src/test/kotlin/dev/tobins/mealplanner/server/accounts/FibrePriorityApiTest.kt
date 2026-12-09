package dev.tobins.mealplanner.server.accounts

import dev.tobins.mealplanner.api.ActivityLevel
import dev.tobins.mealplanner.api.PlanPriority
import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.ProfileState
import dev.tobins.mealplanner.api.Sex
import dev.tobins.mealplanner.server.ServerConfig
import dev.tobins.mealplanner.server.TestTokens
import dev.tobins.mealplanner.server.module
import dev.tobins.mealplanner.server.openDatabase
import dev.tobins.mealplanner.server.releasedJson
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Fibre next to protein and the profile's priority (issue 223): stored, validated, and kept by an app that does not know them. */
class FibrePriorityApiTest {
    /** 2000 kcal, 150 g protein and 30 g fibre. */
    private val profile = Profile(
        80.0, 180.0, 30, Sex.MALE, ActivityLevel.LIGHT,
        kcalOverride = 2000, proteinOverrideG = 150, fibreOverrideG = 30,
    )

    private fun ApplicationTestBuilder.start(): HttpClient {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        application { module(config, openDatabase(config.databaseUrl).second, offerSources = emptyList(), priceSource = null, verifier = TestTokens) }
        return createClient {
            install(ContentNegotiation) { json() }
            defaultRequest {
                bearerAuth("alice")
                contentType(ContentType.Application.Json)
            }
        }
    }

    private suspend fun HttpClient.state(): ProfileState = get("/api/profile").body()

    @Test
    fun aPriorityAndAFibreTargetAreStoredAndTheTargetsFollow() = testApplication {
        val http = start()
        val plain = Profile(80.0, 180.0, 30, Sex.MALE, ActivityLevel.LIGHT)
        http.put("/api/profile") { setBody(plain) }
        // 1780 kcal resting * 1.375 = 2448 kcal to keep the weight, at 14 g per 1000 kcal.
        assertEquals(PlanPriority.BALANCED, http.state().profile!!.priority)
        assertEquals(34, http.state().suggested!!.fibreG)
        assertEquals(34, http.state().targets!!.fibreG)

        http.put("/api/profile") { setBody(plain.copy(priority = PlanPriority.PRICE, fibreOverrideG = 40)) }
        val reloaded = http.state()
        assertEquals(PlanPriority.PRICE, reloaded.profile!!.priority)
        assertEquals(40, reloaded.profile!!.fibreOverrideG)
        assertEquals(34, reloaded.suggested!!.fibreG, "the suggestion stays as it was")
        assertEquals(40, reloaded.targets!!.fibreG)
    }

    @Test
    fun theInstalledAppsProfileSaveKeepsThePriorityAndTheFibreTarget() = testApplication {
        val http = start()
        http.put("/api/profile") { setBody(profile.copy(priority = PlanPriority.FIBRE)) }

        // What an app that never knew the priority or the fibre target sends: written by hand, so it
        // stays true whichever released version is frozen.
        val body = """{"weightKg":85.0,"heightCm":180.0,"ageYears":30,"sex":"MALE","activity":"LIGHT","kcalOverride":2000,"proteinOverrideG":150}"""
        assertEquals(HttpStatusCode.OK, http.put("/api/profile") { setBody(body) }.status)

        assertEquals(profile.copy(weightKg = 85.0, priority = PlanPriority.FIBRE), http.state().profile, "the weight changed, the rest stayed")
        // What the installed app reads back is a profile it understands.
        releasedJson.decodeFromString<dev.tobins.mealplanner.released.api.ProfileState>(http.get("/api/profile").bodyAsText())
    }

    @Test
    fun anOlderAppsFirstProfileIsBalancedWithTheSuggestedFibre() = testApplication {
        val http = start()
        http.put("/api/profile") { setBody("""{"weightKg":80.0,"heightCm":180.0,"ageYears":30,"sex":"MALE","activity":"LIGHT"}""") }
        assertEquals(PlanPriority.BALANCED to null, http.state().profile!!.let { it.priority to it.fibreOverrideG })
    }

    @Test
    fun anAppThatKnowsTheFibreTargetTakesItAwayWithNull() = testApplication {
        val http = start()
        http.put("/api/profile") { setBody(profile) }
        // This app's JSON writes a null field out, so the server can tell it from one an older app leaves out.
        http.put("/api/profile") { setBody(profile.copy(fibreOverrideG = null)) }
        assertEquals(null, http.state().profile!!.fibreOverrideG)
        assertEquals(http.state().suggested!!.fibreG, http.state().targets!!.fibreG)
    }

    @Test
    fun aFibreTargetOutsideTenToAHundredIsRefused() = testApplication {
        val http = start()
        http.put("/api/profile") { setBody(profile) }
        for (grams in listOf(9, 101)) {
            val response = http.put("/api/profile") { setBody(profile.copy(fibreOverrideG = grams)) }
            assertEquals(HttpStatusCode.BadRequest, response.status, "$grams g")
            assertTrue("fibreOverrideG" in response.bodyAsText(), response.bodyAsText())
        }
        assertEquals(30, http.state().targets!!.fibreG, "a refused save changes nothing")
    }
}
