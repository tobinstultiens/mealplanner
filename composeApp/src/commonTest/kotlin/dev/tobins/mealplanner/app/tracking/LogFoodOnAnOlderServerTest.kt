package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.LabelNutrition
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.RankedRecipes
import dev.tobins.mealplanner.api.RecentFood
import dev.tobins.mealplanner.api.RecipeOrder
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.ServerSettings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.Load
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * Issue 764: the new app against a server from before `GET /api/diary/logged-foods`, through the real client. Such a server
 * reads `logged-foods` as a day and refuses it (400); Log food then lists its recent foods and starts their sheets as before,
 * and asks only for those for the rest of the session. Any other failure is said as it was.
 */
class LogFoodOnAnOlderServerTest {
    private val apple = Ingredient(2, "Apple", null, 150.0, null, null, null, false, label = LabelNutrition(FoodBasis.PER_100_G, Nutrition(52.0, 0.3, 0.0, 0.0, 0.0, 0.0, 2.4, 0.0)))
    private val skyr = Ingredient(1, "Skyr, plain", null, null, null, null, null, false, label = LabelNutrition(FoodBasis.PER_100_G, Nutrition(63.0, 11.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)))
    private val recent = listOf(RecentFood(2, "Apple", 2.0, "piece"), RecentFood(1, "Skyr, plain", 150.0, "g"))

    /** A server that answers the log-food screen's other calls, and `logged-foods` with [loggedFoods]; [asked] holds each path asked. */
    private fun server(asked: MutableList<String>, loggedFoods: HttpStatusCode, body: String) = ApiClient(
        ServerSettings("http://localhost"),
        engine = MockEngine { request ->
            val path = request.url.encodedPath
            asked += path
            val (status, answer) = when (path) {
                "/api/diary/logged-foods" -> loggedFoods to body
                "/api/diary/recent-foods" -> HttpStatusCode.OK to Json.encodeToString(recent)
                "/api/ingredients" -> HttpStatusCode.OK to Json.encodeToString(listOf(skyr, apple))
                "/api/recipes/ranked" -> HttpStatusCode.OK to Json.encodeToString(RankedRecipes("2026-11-16", RecipeOrder.SAVING, emptyList()))
                else -> HttpStatusCode.OK to "[]"
            }
            respond(answer, status, headersOf(HttpHeaders.ContentType, "application/json"))
        },
    )

    private fun TestScope.opened(api: ApiClient) = LogFoodState(api.logFoodServer(), this, { Strings.English }, {}, LogFoodState.start("2026-11-18", "16:20"))

    private fun LogFoodState.opens(name: String): List<Any> {
        openAmount((rows as Load.Ready).value.filterIsInstance<LogRow.OfFood>().first { it.name == name })
        return sheet!!.let { listOf(it.text, it.unit, it.lastTime) }.also { closeAmount() }
    }

    @Test
    fun withoutTheNewRouteTheRecentListAndTheSheetsAreAsBefore() = runTest {
        val asked = mutableListOf<String>()
        val api = server(asked, HttpStatusCode.BadRequest, """{"error":"date must be an ISO date such as 2026-11-16"}""")
        val screen = opened(api)
        screen.loadAll()

        assertEquals(listOf("Apple", "Skyr, plain"), (screen.rows as Load.Ready).value.map { it.name })
        assertEquals(listOf("2", "piece", true), screen.opens("Apple"))
        assertEquals(listOf("150", "g", true), screen.opens("Skyr, plain"))
        assertEquals(listOf("/api/diary/logged-foods", "/api/diary/recent-foods"), asked.filter { "foods" in it })

        // Opened again in the same session, it asks only for the recent foods.
        asked.clear()
        opened(api).apply { loadAll() }
        assertEquals(listOf("/api/diary/recent-foods"), asked.filter { "foods" in it })
    }

    @Test
    fun aServerWithNoSuchRouteAtAllIsOneFromBeforeToo() = runTest {
        val asked = mutableListOf<String>()
        val screen = opened(server(asked, HttpStatusCode.NotFound, ""))
        screen.loadAll()

        assertEquals(listOf("2", "piece", true), screen.opens("Apple"))
        assertEquals(listOf("/api/diary/logged-foods", "/api/diary/recent-foods"), asked.filter { "foods" in it })
    }

    @Test
    fun anyOtherFailureIsSaidAndTheNewRouteIsAskedAgainNextTime() = runTest {
        val asked = mutableListOf<String>()
        val api = server(asked, HttpStatusCode.InternalServerError, "{}")
        val screen = opened(api)
        screen.loadAll()

        assertIs<Load.Failed>(screen.rows, "the Recent list says it failed, as before")
        assertEquals(listOf("/api/diary/logged-foods"), asked.filter { "foods" in it })
        asked.clear()
        opened(api).apply { loadAll() }
        assertEquals(listOf("/api/diary/logged-foods"), asked.filter { "foods" in it })
    }
}
