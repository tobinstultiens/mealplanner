package dev.tobins.mealplanner.app

import dev.tobins.mealplanner.api.ActivityLevel
import dev.tobins.mealplanner.api.CookingRepoSetting
import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.LoggedFood
import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.api.Sex
import dev.tobins.mealplanner.api.ShopsSetting
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.app.accounts.health
import dev.tobins.mealplanner.app.accounts.me
import dev.tobins.mealplanner.app.accounts.saveShops
import dev.tobins.mealplanner.app.accounts.shops
import dev.tobins.mealplanner.app.ingredients.foodDataset
import dev.tobins.mealplanner.app.recipes.cookingSyncStatus
import dev.tobins.mealplanner.app.recipes.createRecipe
import dev.tobins.mealplanner.app.recipes.deleteRecipe
import dev.tobins.mealplanner.app.recipes.rateRecipe
import dev.tobins.mealplanner.app.recipes.recipe
import dev.tobins.mealplanner.app.recipes.recipes
import dev.tobins.mealplanner.app.recipes.setCookingRepo
import dev.tobins.mealplanner.app.recipes.syncCookingSite
import dev.tobins.mealplanner.app.recipes.updateRecipe
import dev.tobins.mealplanner.app.shopping.addWeekShoppingExtra
import dev.tobins.mealplanner.app.shopping.putStockUpOnList
import dev.tobins.mealplanner.app.shopping.removeWeekShoppingExtra
import dev.tobins.mealplanner.app.shopping.setWeekShoppingChecked
import dev.tobins.mealplanner.app.shopping.weekShopping
import dev.tobins.mealplanner.app.tracking.deleteWeight
import dev.tobins.mealplanner.app.tracking.diaryDay
import dev.tobins.mealplanner.app.tracking.setWeight
import dev.tobins.mealplanner.app.tracking.weights
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Sends every kind of request body of [ApiClient] and reads every kind of response. These run in the
 * browser too (`wasmJsBrowserTest`), where no serializer can be found by reflection at run time: a
 * body or response whose type is not known when compiled (a bare enum without `@Serializable`, a
 * generic helper that loses the type) fails there and not on the JVM or Android.
 */
class ApiClientWasmTest {
    private val list = """{"weekStart":"2026-11-16","groups":[]}"""
    private val summary = """{"id":1,"title":"Soup","section":"Dinner","tags":[],"servings":2,"source":"MANUAL","kind":"MEAL","plannable":true}"""
    private val recipe = """{"summary":$summary,"ingredients":[],"instructions":"","problems":[]}"""
    private val ingredient = """{"id":1,"name":"Onion","food":null,"gramsPerPiece":null,"gramsPerMl":null,"category":null,"pricePerKg":null,"isStaple":false}"""
    private val food = """{"nevoCode":1,"nameNl":"Ui","nameEn":"Onion","synonym":null,"groupEn":"Veg","basis":"PER_100_G","per100":{"kcal":1.0,"proteinG":1.0,"fatG":1.0,"saturatedFatG":1.0,"carbsG":1.0,"sugarG":1.0,"fibreG":1.0,"sodiumMg":1.0}}"""
    private val cooking = """{"syncedAt":null,"commit":null,"error":null,"everyHours":null}"""
    private val weights = """{"entries":[{"date":"2026-11-16","kg":80.0}],"actualKgPerWeek":null,"suggestion":null}"""
    // A typed entry from before entries had a time, and a logged food whose food is gone.
    private val day = """{"date":"2026-11-16","targets":null,
        "untimed":[{"id":1,"date":"2026-11-16","description":"Apple","kcal":80.0,"proteinG":0.5}],
        "groups":[{"id":2,"time":"12:30","entries":[{"id":2,"date":"2026-11-16","time":"12:30","description":"2 bar Bar","kcal":360.0,"proteinG":27.0,"fibreG":4.5,"food":{"ingredientId":null,"name":"Bar","amount":2.0,"unit":"bar"}}]}],
        "eaten":{"kcal":440.0,"proteinG":27.5}}"""
    private val profile = """{"weightKg":80.0,"heightCm":180.0,"ageYears":30,"sex":"MALE","activity":"LIGHT"}"""

    /** What the server answers for a route: a body of the type that route answers. */
    private fun answer(method: String, path: String): String = when {
        method == "DELETE" && path.matches(Regex("/api/recipes/\\d+")) -> ""
        path == "/api/me" -> """{"username":"a","displayName":null}"""
        path == "/health" -> """{"status":"ok","version":"1"}"""
        path == "/api/recipes" && method == "GET" -> "[$summary]"
        path.startsWith("/api/recipes") -> recipe
        path == "/api/sync/cooking" && method == "POST" -> """{"added":0,"updated":0,"unchanged":0,"removed":0,"problems":{}}"""
        path.startsWith("/api/sync/cooking") -> cooking
        path.startsWith("/api/diary/") -> day
        path.startsWith("/api/weights") -> weights
        path == "/api/ingredients" -> "[$ingredient]"
        path.contains("/shopping") -> list
        path == "/api/foods" -> "[$food]"
        path == "/api/foods/dataset" -> """{"foodCount":1,"reference":null}"""
        path == "/api/profile" -> """{"profile":$profile,"suggested":null,"targets":null,"maintenanceKcal":null}"""
        path == "/api/shops" -> """{"stores":["AH"]}"""
        else -> error("No answer for $method $path")
    }

    /** Runs [calls] against a client whose server answers by [answer]; returns "METHOD path body" per request. */
    private suspend fun sent(calls: suspend (ApiClient) -> Unit): List<String> {
        val requests = mutableListOf<String>()
        val api = ApiClient(
            ServerSettings("http://localhost"),
            engine = MockEngine { request ->
                val body = (request.body as? TextContent)?.text
                val path = request.url.encodedPath
                requests += listOfNotNull(request.method.value, path, body).joinToString(" ")
                respond(answer(request.method.value, path), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            },
        )
        calls(api)
        return requests
    }

    /** A day of the diary with a typed entry and a logged food whose food is gone, as the diary reads it. */
    @Test
    fun aDayIsReadWithItsLoggedFoods() = runTest {
        lateinit var read: DiaryDay
        sent { api -> read = api.diaryDay("2026-11-16") }
        assertEquals(LoggedFood(null, "Bar", 2.0, "bar"), read.groups.single().entries.single().food)
        assertEquals(null to null, read.untimed.single().let { it.food to it.fibreG }, "a typed entry")
        assertEquals(27.5, read.eaten.proteinG)
    }

    @Test
    fun everyKindOfRequestBodyIsWrittenAsBefore() = runTest {
        val requests = sent { api ->
            api.setCookingRepo(CookingRepoSetting("https://example.org/r.git"))
            api.setCookingRepo(CookingRepoSetting(null, noSite = true))
            api.setWeight("2026-11-16", 80.5)
            api.setWeekShoppingChecked("2026-11-16", "i1", true)
            api.addWeekShoppingExtra("2026-11-16", "Coffee")
            api.createRecipe(RecipeInput("Soup", 2, "1 onion"))
            api.updateRecipe(1, RecipeInput("Soup", 2, "1 onion", mealSlots = listOf(MealSlot.DINNER)))
            api.rateRecipe(1, 4)
            api.saveProfile(Profile(80.0, 180.0, 30, Sex.MALE, ActivityLevel.LIGHT))
            api.saveShops(ShopsSetting(listOf(Store.AH)))
        }
        assertEquals(
            listOf(
                """PUT /api/sync/cooking/repo {"url":"https://example.org/r.git"}""",
                """PUT /api/sync/cooking/repo {"url":null,"noSite":true}""",
                """PUT /api/weights/2026-11-16 80.5""",
                """PUT /api/shopping/2026-11-16 {"key":"i1","checked":true}""",
                """POST /api/shopping/2026-11-16/extras {"name":"Coffee"}""",
                """POST /api/recipes {"title":"Soup","servings":2,"ingredients":"1 onion","instructions":"","tags":[],"mealSlots":[]}""",
                """PUT /api/recipes/1 {"title":"Soup","servings":2,"ingredients":"1 onion","instructions":"","tags":[],"mealSlots":["DINNER"]}""",
                """PUT /api/recipes/1/rating {"rating":4}""",
                """PUT /api/profile {"weightKg":80.0,"heightCm":180.0,"ageYears":30,"sex":"MALE","activity":"LIGHT","goalKgPerWeek":0.5,"kcalOverride":null,"proteinOverrideG":null,"likes":[],"dislikes":[],"minPortions":0.75,"maxPortions":1.5,"priority":"BALANCED","fibreOverrideG":null,"carbsOverrideG":null,"fatOverrideG":null}""",
                """PUT /api/shops {"stores":["AH"]}""",
            ),
            requests,
        )
    }

    @Test
    fun everyKindOfResponseIsRead() = runTest {
        val requests = sent { api ->
            api.me(); api.health(); api.recipes(); api.recipe(1); api.syncCookingSite(); api.cookingSyncStatus()
            api.diaryDay("2026-11-16"); api.weights(); api.deleteWeight("2026-11-16"); api.ingredients()
            api.weekShopping("2026-11-16"); api.removeWeekShoppingExtra("2026-11-16", 1)
            api.putStockUpOnList("2026-11-16", 7)
            api.searchFoods("ui"); api.foodDataset()
            api.profile(); api.shops()
            api.deleteRecipe(1)
        }
        assertEquals(18, requests.size)
    }
}
