package dev.tobins.mealplanner.server

import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.WeekPicks
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.released.Health
import dev.tobins.mealplanner.released.api.ActivityLevel
import dev.tobins.mealplanner.released.api.AuthConfig
import dev.tobins.mealplanner.released.api.CookingSyncStatus
import dev.tobins.mealplanner.released.api.Food
import dev.tobins.mealplanner.released.api.FoodDataset
import dev.tobins.mealplanner.released.api.Ingredient
import dev.tobins.mealplanner.released.api.IngredientInput
import dev.tobins.mealplanner.released.api.IngredientSection
import dev.tobins.mealplanner.released.api.LabelSource
import dev.tobins.mealplanner.released.api.MappingRequest
import dev.tobins.mealplanner.released.api.Me
import dev.tobins.mealplanner.released.api.MealSlot
import dev.tobins.mealplanner.released.api.NotificationFacts
import dev.tobins.mealplanner.released.api.OffersState
import dev.tobins.mealplanner.released.api.PricesState
import dev.tobins.mealplanner.released.api.Profile
import dev.tobins.mealplanner.released.api.ProfileState
import dev.tobins.mealplanner.released.api.RatingInput
import dev.tobins.mealplanner.released.api.RecipeDetail
import dev.tobins.mealplanner.released.api.RecipeInput
import dev.tobins.mealplanner.released.api.RecipeLineInput
import dev.tobins.mealplanner.released.api.RecipeSettings
import dev.tobins.mealplanner.released.api.RecipeKind
import dev.tobins.mealplanner.released.api.RecipeSummary
import dev.tobins.mealplanner.released.api.SectionChoice
import dev.tobins.mealplanner.released.api.Sex
import dev.tobins.mealplanner.released.api.Store as ReleasedStore
import dev.tobins.mealplanner.released.api.ShopsSetting
import dev.tobins.mealplanner.released.api.SyncResult
import dev.tobins.mealplanner.released.api.UnmappedText
import dev.tobins.mealplanner.released.api.WeekShopping as ReleasedWeekShopping
import dev.tobins.mealplanner.released.api.WeightLog
import dev.tobins.mealplanner.server.accounts.LOGIN_SCOPES
import dev.tobins.mealplanner.server.prices.offers.OfferSource
import io.ktor.client.HttpClient
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import io.ktor.http.contentType
import io.ktor.http.encodeURLParameter
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.elementDescriptors
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.io.path.createTempFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The JSON settings of the released `ApiClient`: unknown fields are skipped, unknown enum values fail. */
internal val releasedJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    isLenient = true
    allowSpecialFloatingPointValues = true
    allowStructuredMapKeys = true
    prettyPrint = false
    useArrayPolymorphism = false
}

/**
 * Every response of the API, read with the types of the app that is installed (frozen in `released/`,
 * see README "API compatibility"), and every enum those types have. What fails here fails in the
 * installed app: a field the frozen type needs that the server no longer sends, or a value of an
 * enum the frozen type does not know. Fields the frozen types lack are ignored, as the app does.
 *
 * Not covered: what the fixture leaves empty (a recipe with a picture, a weight trend suggestion, which
 * needs weeks of weights, a failed offer source). Whatever the installed app does not read cannot break it.
 */
class ReleasedAppTest {
    private class FixedOffers(override val store: Store, val offers: List<Offer>) : OfferSource {
        override suspend fun fetch() = offers
    }

    private val week = "2026-11-16"

    private val nevo = listOf(
        "\"NEVO-versie/NEVO-version\"|\"Voedingsmiddelgroep\"|\"Food group\"|\"NEVO-code\"|\"Voedingsmiddelnaam/Dutch food name\"|\"Engelse naam/Food name\"|\"Synoniem\"|\"Hoeveelheid/Quantity\"|\"ENERCC (kcal)\"|\"PROT (g)\"|\"FAT (g)\"|\"FASAT (g)\"|\"CHO (g)\"|\"SUGAR (g)\"|\"FIBT (g)\"|\"NA (mg)\"",
        "NEVO-Online 2025 9.0|Vlees|Meat and poultry|1634|Kipfilet rauw|Chicken fillet raw||per 100g|200|20|13|5|0|0|0|60",
        "NEVO-Online 2025 9.0|Groente|Vegetables|2346|Sla rauw|Lettuce raw||per 100g|15|1|0|0|2|1|2|5",
        "NEVO-Online 2025 9.0|Graanproducten|Cereal products|5|Rijst wit rauw|Rice white raw||per 100g|350|7|1|0|78|0|1|5",
        "NEVO-Online 2025 9.0|Zuivel|Dairy|305|Melk halfvol|Milk semi-skimmed||per 100ml|46|3|2|1|5|5|0|40",
    ).joinToString("\r\n")

    private fun meal(title: String, extra: String = "") =
        "---\ntitle: $title\n---\n```ingredients\nservings: 4\n1200 | g | chicken fillet\n200 | g | lettuce\n200 | g | rice\n$extra```"

    private lateinit var db: dev.tobins.mealplanner.server.db.Database

    /** The server's today: the Monday of [week], so that the test does not depend on when it runs. */
    private val today: java.time.LocalDate = java.time.LocalDate.parse(week)

    /**
     * A server with a NEVO fixture, five recipes of the cooking site, offers and a plan's worth of everything else, and
     * the installed app logged in with [token]; [group] is `MEALPLANNER_OIDC_GROUP`, unset as by default.
     */
    private fun ApplicationTestBuilder.start(group: String? = null, token: String = "t"): HttpClient {
        val repo = createTempDirectory("cooking").toFile()
        for (i in 0..4) File(repo, "content/recipes/meal-$i.md").apply { parentFile.mkdirs() }.writeText(meal("Meal $i", if (i == 0) "1 | g | dragon fruit\n" else ""))
        val config = ServerConfig(
            port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = repo,
            nevoFile = createTempFile("nevo", ".csv").toFile().apply { writeText(nevo) },
            oidcGroup = group,
        )
        val jumbo = FixedOffers(
            Store.JUMBO,
            listOf(
                Offer(Store.JUMBO, "Jumbo Kipfilet 1 kg", "30% korting", price = 7.0, originalPrice = 10.0, packSize = "1 kg", validFrom = week, validUntil = "2026-11-22"),
                Offer(Store.JUMBO, "Jumbo Rijst 1 kg", "1+1 gratis", packSize = "1 kg", validFrom = week, validUntil = "2026-11-29"),
            ),
        )
        db = openDatabase(config.databaseUrl).second
        application { module(config, db, listOf(jumbo), priceSource = null, verifier = TestTokens, today = { today }) }
        return createClient {
            install(ContentNegotiation) { json(releasedJson) }
            defaultRequest {
                bearerAuth(token)
                contentType(ContentType.Application.Json)
            }
        }
    }

    private suspend inline fun <reified T> HttpResponse.read(): T {
        assertTrue(status.isSuccess(), "$status: ${bodyAsText()}")
        return releasedJson.decodeFromString<T>(bodyAsText())
    }

    private suspend inline fun <reified T> HttpClient.read(path: String): T = get(path).read()

    @Test
    fun theInstalledAppReadsEveryResponse() = testApplication {
        val http = start()
        val account = http.read<Me>("/api/me")
        assertEquals("t", account.username)
        http.read<Health>("/health")
        // Without the group setting the scopes are those of before: the provider's client may not allow the groups one.
        assertEquals(LOGIN_SCOPES, http.read<AuthConfig>("/api/auth/config").scopes)

        // Setting up an account: the cooking site, offers, a profile, shops.
        assertTrue(http.post("/api/sync/cooking").read<SyncResult>().added > 0)
        // The site's recipes start in the bank (issue 205), which the installed app does not know; the account
        // adds them in a newer app, or had them before the bank. The installed app lists them from then on.
        http.addWholeBank()
        http.read<CookingSyncStatus>("/api/sync/cooking")
        http.post("/api/offers/refresh").read<OffersState>()
        val profile = Profile(90.0, 180.0, 30, Sex.MALE, ActivityLevel.LIGHT, kcalOverride = 2000, likes = listOf("chicken"))
        assertTrue(http.put("/api/profile") { setBody(profile) }.read<ProfileState>().targets != null)
        http.read<ProfileState>("/api/profile")
        http.put("/api/shops") { setBody(ShopsSetting(listOf(ReleasedStore.AH, ReleasedStore.JUMBO))) }.read<ShopsSetting>()
        http.read<ShopsSetting>("/api/shops")

        // Recipes: read, written by hand, rated and set.
        val recipes = http.read<List<RecipeSummary>>("/api/recipes")
        assertTrue(recipes.size >= 5)
        http.read<RecipeDetail>("/api/recipes/${recipes.first().id}")
        val mine = http.post("/api/recipes") { setBody(RecipeInput("My stew", 2, "400 | g | chicken fillet\n1 | onion | large", "Stew.", listOf("quick"), listOf(MealSlot.DINNER))) }
            .read<RecipeDetail>()
        http.put("/api/recipes/${mine.summary.id}") { setBody(RecipeInput("My stew", 2, "400 | g | chicken fillet", "Stew.")) }.read<RecipeDetail>()
        http.put("/api/recipes/${mine.summary.id}/rating") { setBody(RatingInput(4)) }.read<RecipeDetail>()
        http.put("/api/recipes/${mine.summary.id}/settings") { setBody(RecipeSettings(RecipeKind.MEAL, listOf(MealSlot.LUNCH))) }.read<RecipeDetail>()

        // Catalogue, mappings and foods.
        val ingredients = http.read<List<Ingredient>>("/api/ingredients")
        val chicken = ingredients.first { it.name.contains("hicken") }
        http.read<List<IngredientSection>>("/api/ingredients/sections")
        http.put("/api/ingredients/${chicken.id}/section") { setBody(SectionChoice("MEAT")) }.read<IngredientSection>()
        http.post("/api/ingredients") { setBody(IngredientInput("Coffee", pricePerKg = 12.0)) }.read<Ingredient>()
        val unmapped = http.read<List<UnmappedText>>("/api/mappings/unmapped")
        assertTrue(unmapped.any { it.text == "dragon fruit" }, "the fixture has an unmapped line")
        http.put("/api/mappings") { setBody(MappingRequest("dragon fruit", nevoCode = 305, name = "Dragon fruit", gramsPerPiece = 300.0)) }.read<Ingredient>()
        assertTrue(http.read<FoodDataset>("/api/foods/dataset").foodCount > 0)
        assertTrue(http.read<List<Food>>("/api/foods?q=chicken").isNotEmpty())

        // Offers and prices; the weekly lookup of regular prices fills the table for every account.
        db.priceQueries.upsertPrice("chicken fillet", "AH", "AH Kipfilet", "500 g", 6.0, 12.0, "2026-11-15T00:00:00Z", "Vlees", null, null)
        assertTrue(http.read<OffersState>("/api/offers?date=2026-11-17").offers.isNotEmpty())
        assertTrue(http.read<PricesState>("/api/prices").prices.isNotEmpty())

        http.readsOffersAfterAnExclusion()
        http.readsItsProfileAfterADayLoggedInTheDiary(chicken)
        http.logsAServingOfAPick(mine.summary.id)
        http.readsItsListAfterTheListOfThePicksChanged(mine.summary.id)

        // Weights and what is due.
        val date = "2026-11-17"
        http.put("/api/weights/$date") { setBody(90.5) }.read<WeightLog>()
        assertTrue(http.read<WeightLog>("/api/weights").entries.isNotEmpty())
        http.delete("/api/weights/$date").read<WeightLog>()
        http.read<NotificationFacts>("/api/notifications")
    }

    /**
     * An offer said in a newer app not to be its ingredient ("Not this ingredient", issue 316): the installed app reads the
     * offers as before, without the match; taken back, the match is there again.
     */
    private suspend fun HttpClient.readsOffersAfterAnExclusion() {
        val offers = "/api/offers?date=2026-11-17"
        val deal = read<OffersState>(offers).offers.first { it.ingredientId != null }
        val ingredientId = deal.ingredientId!!
        fun OffersState.ingredientOf() = this.offers.single { it.store == deal.store && it.title == deal.title }.ingredientId
        assertEquals(ingredientId, read<OffersState>(offers).ingredientOf())
        val excluded = put("/api/offers/exclusions") { setBody("""{"store":"${deal.store}","title":"${deal.title}","ingredientId":$ingredientId}""") }
        assertTrue(excluded.status.isSuccess(), excluded.bodyAsText())

        assertEquals(null, read<OffersState>(offers).ingredientOf())
        val takenBack = delete("/api/offers/exclusions?store=${deal.store}&title=${deal.title.encodeURLParameter()}&ingredientId=$ingredientId")
        assertTrue(takenBack.status.isSuccess(), takenBack.bodyAsText())
        assertEquals(ingredientId, read<OffersState>(offers).ingredientOf())
    }

    /**
     * The diary of a newer app (issue 465): 100 g of [chicken] logged at a time, and a juice typed with carbs but without
     * protein, on Thursday; and carbs and fat targets in the profile. The installed app reads the profile and its targets.
     */
    private suspend fun HttpClient.readsItsProfileAfterADayLoggedInTheDiary(chicken: Ingredient) {
        val date = "2026-11-19"
        val food = post("/api/diary/foods") { setBody("""{"date":"$date","time":"12:30","foods":[{"ingredientId":${chicken.id},"amount":100.0,"unit":"g"}]}""") }
        assertTrue(food.status.isSuccess(), food.bodyAsText())
        val typed = post("/api/diary/typed") { setBody("""{"date":"$date","entry":{"description":"Juice","kcal":90.0,"carbsG":20.0}}""") }
        assertTrue(typed.status.isSuccess(), typed.bodyAsText())

        val profile = """{"weightKg":90.0,"heightCm":180.0,"ageYears":30,"sex":"MALE","activity":"LIGHT","kcalOverride":2000,"likes":["chicken"],"carbsOverrideG":220,"fatOverrideG":65}"""
        assertEquals(2000, put("/api/profile") { setBody(profile) }.read<ProfileState>().targets?.kcal)
        assertEquals(2000, read<ProfileState>("/api/profile").targets?.kcal)
    }

    /** Recipe [recipeId] picked for the week in a newer app and a serving of it logged as eaten on Friday (issue 471). */
    private suspend fun HttpClient.logsAServingOfAPick(recipeId: Long) {
        val date = "2026-11-20"
        val pick = put("/api/picks/$week/$recipeId") { setBody("""{"servings":2}""") }.read<WeekPicks>().picks.single()
        val eaten = post("/api/diary/picks") { setBody("""{"date":"$date","time":"19:00","pickId":${pick.id}}""") }
        assertTrue(eaten.status.isSuccess(), eaten.bodyAsText())
    }

    /** Recipe [recipeId] picked for the week, whose list of the picks (issue 474) has a row ticked and an own item added. */
    private suspend fun HttpClient.readsItsListAfterTheListOfThePicksChanged(recipeId: Long) {
        put("/api/picks/$week/$recipeId") { setBody("""{"servings":2}""") }.read<WeekPicks>()
        val picks = get("/api/shopping/$week").read<WeekShopping>()
        val ticked = put("/api/shopping/$week") { setBody("""{"key":"${picks.groups.first().rows.first().key}","checked":true}""") }
        assertTrue(ticked.status.isSuccess(), ticked.bodyAsText())
        val added = post("/api/shopping/$week/extras") { setBody("""{"name":"Tea"}""") }
        assertTrue(added.status.isSuccess(), added.bodyAsText())
    }

    /**
     * A row of so little that it is probably at home (issue 782) is in its group with its amount and its saving, as the
     * installed app reads the rows there and knows nothing of what sets it apart: only water has no row any more.
     */
    @Test
    fun theInstalledAppStillFindsWhatIsProbablyAtHomeAmongItsRows() = testApplication {
        val http = start()
        suspend fun ingredient(name: String) = http.get("/api/ingredients").read<List<Ingredient>>().firstOrNull { it.name == name }
            ?: http.post("/api/ingredients") { setBody(IngredientInput(name)) }.read<Ingredient>()
        val sugar = ingredient("Sugar")
        ingredient("Water")
        http.put("/api/ingredients/${sugar.id}/section") { setBody(SectionChoice("BAKING")) }.read<IngredientSection>()
        val pudding = http.post("/api/recipes") { setBody(RecipeInput("Pudding", 1, "2 | g | sugar\n300 | g | leek\n100 | ml | water")) }.read<RecipeDetail>()
        http.put("/api/picks/$week/${pudding.summary.id}") { setBody("""{"servings":1}""") }.read<WeekPicks>()

        val now = Json.decodeFromString<WeekShopping>(http.get("/api/shopping/$week").bodyAsText())
        assertEquals(listOf("Sugar"), now.groups.flatMap { it.rows }.filter { it.atHome }.map { it.name })
        val installed = http.read<ReleasedWeekShopping>("/api/shopping/$week")
        assertEquals(setOf("Sugar" to 2.0, "Leek" to 300.0), installed.groups.flatMap { it.rows }.map { it.name to it.grams }.toSet())
    }

    /**
     * Foods a newer app set to always at home and always to buy (issue 784). The installed app reads the list, on which both
     * are rows, and saves each food as its editor does, without what is set: that stays as it was.
     */
    @Test
    fun theInstalledAppReadsTheListAndSavesAFoodWithoutLosingThatItIsAlwaysAtHomeOrToBuy() = testApplication {
        val http = start()
        suspend fun ingredient(input: IngredientInput) = http.post("/api/ingredients") { setBody(input) }.read<Ingredient>()
        val noodles = ingredient(IngredientInput("Soba noodles"))
        val spice = ingredient(IngredientInput("Ras el hanout", negligible = true))
        val soup = http.post("/api/recipes") { setBody(RecipeInput("Soba soup", 1, "300 | g | soba noodles\n1 | g | ras el hanout")) }.read<RecipeDetail>()
        http.put("/api/picks/$week/${soup.summary.id}") { setBody("""{"servings":1}""") }.read<WeekPicks>()
        http.put("/api/shopping/$week/always/${noodles.id}") { setBody("""{"always":"AT_HOME"}""") }.read<ReleasedWeekShopping>()
        http.put("/api/shopping/$week/always/${spice.id}") { setBody("""{"always":"BUY"}""") }.read<ReleasedWeekShopping>()
        suspend fun set() = Json.decodeFromString<WeekShopping>(http.get("/api/shopping/$week").bodyAsText()).groups.flatMap { it.rows }.associate { it.name to it.always?.name }
        assertEquals(mapOf("Soba noodles" to "AT_HOME", "Ras el hanout" to "BUY"), set())

        val installed = http.read<ReleasedWeekShopping>("/api/shopping/$week")
        assertEquals(setOf("Soba noodles", "Ras el hanout"), installed.groups.flatMap { it.rows }.map { it.name }.toSet())
        for (food in listOf(noodles, spice)) {
            val body = releasedJson.encodeToString(IngredientInput(food.name, gramsPerPiece = 100.0, isStaple = false, negligible = food.negligible))
            http.put("/api/ingredients/${food.id}") { setBody(body) }.read<Ingredient>()
        }
        assertEquals(mapOf("Soba noodles" to "AT_HOME", "Ras el hanout" to "BUY"), set())
    }

    /**
     * A recipe whose lines a newer app saved with their ingredients (issue 340). The installed app reads it, each line with
     * its ingredient, and saves it as it does, as text. A line whose text it left as it was keeps its ingredient, also when
     * its amount changed; one whose text it changed is looked up by the new text, as any line of text is.
     */
    @Test
    fun theInstalledAppReadsAndSavesAsTextARecipeWithLinesOfTheirOwnIngredient() = testApplication {
        val http = start()
        val meat = http.post("/api/ingredients") { setBody(IngredientInput("Chicken", nevoCode = 1634)) }.read<Ingredient>()
        val lines = """[{"amount":400.0,"unit":"g","text":"mystery meat","ingredientId":${meat.id}},{"amount":200.0,"unit":"g","text":"rice"}]"""
        val made = http.post("/api/recipes") { setBody("""{"title":"Bowl","servings":2,"lines":$lines}""") }.read<RecipeDetail>()
        val id = made.summary.id
        val rice = made.ingredients[1].ingredientId
        assertEquals(Triple(meat.id, "Chicken", 400.0), made.ingredients[0].let { Triple(it.ingredientId, it.ingredientName, it.grams) })
        assertEquals(made, http.read<RecipeDetail>("/api/recipes/$id"))

        // Saved as its editor shows the lines, with more meat: the meat is the chicken still.
        val more = http.put("/api/recipes/$id") { setBody(RecipeInput("Bowl", 2, "500 | g | mystery meat\n200 | g | rice")) }.read<RecipeDetail>()
        assertEquals(listOf(meat.id, rice), more.ingredients.map { it.ingredientId })
        assertEquals(listOf(500.0, 200.0), more.ingredients.map { it.line.amount })
        // Its text changed: no ingredient of its own any more, and nothing the account linked that text to.
        val renamed = http.put("/api/recipes/$id") { setBody(RecipeInput("Bowl", 2, "500 | g | mystery meat, diced\n200 | g | rice")) }.read<RecipeDetail>()
        assertEquals(listOf(null, rice), renamed.ingredients.map { it.ingredientId })
    }

    /**
     * A recipe with a line in a named portion of a product (issue 351), made in a newer app: "2 bar" of a protein bar whose
     * portion "bar" is 45 g. The installed app reads the recipe, the line in it and the product, which it knows as an
     * ingredient without a food. Its row editor (v0.1.12) sends the row back through `lines` with the unit it read, the
     * portion's name; an app before it sends the text of the import format. Either way the line keeps its ingredient and
     * still counts by the portion, as it did.
     */
    @Test
    fun theInstalledAppReadsAndSavesARecipeWithALineInANamedPortion() = testApplication {
        val http = start()
        val product = """{"name":"Protein bar","label":{"basis":"PER_100_G","per100":{"kcal":400.0,"proteinG":30.0,"fatG":null,"saturatedFatG":null,""" +
            """"carbsG":null,"sugarG":null,"fibreG":null,"sodiumMg":null}},"portions":[{"name":"bar","grams":45.0}]}"""
        val bar = http.post("/api/ingredients") { setBody(product) }.read<Ingredient>()
        val lines = """[{"amount":2.0,"unit":"bar","text":"Protein bar","ingredientId":${bar.id}}]"""
        val made = http.post("/api/recipes") { setBody("""{"title":"Snack","servings":1,"mealSlots":["SNACK"],"lines":$lines}""") }.read<RecipeDetail>()
        val id = made.summary.id
        fun RecipeDetail.counted() = Triple(ingredients.single().ingredientId, ingredients.single().grams, summary.nutrition?.perServing?.kcal)
        assertEquals(Triple(bar.id, 90.0, 360.0), made.counted())
        assertEquals(made, http.read<RecipeDetail>("/api/recipes/$id"))
        assertEquals(bar.id, http.read<List<Ingredient>>("/api/ingredients").single { it.name == "Protein bar" }.id)
        assertTrue(http.read<List<RecipeSummary>>("/api/recipes").single { it.id == id }.nutrition!!.complete)

        // v0.1.12's editor: each row as it read it, the amount changed to 3; it sends no text.
        val rows = made.ingredients.map { with(it.line) { RecipeLineInput(3.0, unit, item, it.ingredientId, group) } }
        val body = releasedJson.encodeToString(RecipeInput("Snack", 1, mealSlots = listOf(MealSlot.SNACK), lines = rows))
        assertTrue(""""unit":"bar"""" in body && """"ingredients":""""" in body, body)
        val edited = http.put("/api/recipes/$id") { setBody(body) }.read<RecipeDetail>()
        assertEquals(Triple(bar.id, 135.0, 540.0), edited.counted())
        assertEquals("bar", edited.ingredients.single().line.unit)

        // An app before it: the text of the import format, as its editor writes a line.
        val text = http.put("/api/recipes/$id") { setBody(RecipeInput("Snack", 1, "2 | bar | Protein bar", mealSlots = listOf(MealSlot.SNACK))) }.read<RecipeDetail>()
        assertEquals(Triple(bar.id, 90.0, 360.0), text.counted())
        assertEquals(made.ingredients, text.ingredients)
    }

    /**
     * A line a newer app saved with a `|` or a line break in its text, unit or group (issue 342) is stored in the form the
     * installed app's editor reads back: a line break as a space, a `|` in a text as it is, which the import format reads as
     * part of the text after the second `|`. The installed app shows the lines as that text, one per line and without the
     * headings (it never showed them), and saves them as they were.
     */
    @Test
    fun theInstalledAppSavesAgainALineWhoseTextHadABarOrALineBreak() = testApplication {
        val http = start()
        val lines = """[{"amount":500.0,"unit":"g","text":"chicken | skin on"},{"amount":2.0,"unit":"tbsp\n","text":"soy\nsauce","group":"Sauce\r\nand dip"},""" +
            """{"text":"salt\nto taste | or not","group":"Sauce\r\nand dip"}]"""
        val made = http.post("/api/recipes") { setBody("""{"title":"Bowl","servings":2,"lines":$lines}""") }.read<RecipeDetail>()
        assertEquals(listOf("chicken | skin on", "soy sauce", "salt to taste | or not"), made.ingredients.map { it.line.item })
        assertEquals(listOf(null, "Sauce and dip", "Sauce and dip"), made.ingredients.map { it.line.group })

        // As the installed editor writes a line: `amount | unit | item`, the amount in English, an empty part for none.
        val text = made.ingredients.joinToString("\n") { mapped ->
            with(mapped.line) { "${amount?.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() }.orEmpty()} | ${unit.orEmpty()} | $item" }
        }
        val saved = http.put("/api/recipes/${made.summary.id}") { setBody(RecipeInput("Bowl", 2, text)) }.read<RecipeDetail>()
        assertEquals(made.ingredients.map { it.line.copy(group = null) }, saved.ingredients.map { it.line })
    }

    /**
     * With `MEALPLANNER_OIDC_GROUP` on (issue 314). The installed app asks the provider for exactly the scopes the
     * server names (v0.1.9's `Login.start` joins `AuthConfig.scopes`), so a login it starts from then on asks for the
     * groups as well; a member then uses it as before. A login refused reads as `{"error": ...}`, the sentence the
     * installed app shows for any request that fails.
     */
    @Test
    fun theInstalledAppIsToldTheGroupsScopeAndAMemberReadsAsBefore() = testApplication {
        val http = start(group = "mealplanner", token = "t~mealplanner")
        assertEquals(LOGIN_SCOPES + "groups", http.read<AuthConfig>("/api/auth/config").scopes)
        assertEquals("t", http.read<Me>("/api/me").username)
        assertTrue(http.post("/api/sync/cooking").read<SyncResult>().added > 0)
        http.read<CookingSyncStatus>("/api/sync/cooking")

        val others = createClient {}
        for (token in listOf("t~family", "t")) {
            val refused = others.get("/api/me") { bearerAuth(token) }
            assertEquals(HttpStatusCode.Forbidden, refused.status, token)
            val error = releasedJson.decodeFromString<Map<String, String>>(refused.bodyAsText())["error"]
            assertTrue(error != null && error.endsWith("ask the person who runs this server.", ignoreCase = true), "$token: $error")
        }
    }

    /**
     * No enum the frozen types read may have a value the current one lacks: an installed app fails to
     * read a response with a value it does not know, whatever else the response holds. The check
     * covers every enum under `released/` by itself, so a new frozen enum is covered after a freeze.
     * A new value is allowed only for an enum no response can hold ([readByTheApp]), such as
     * `LabelSource.Origin`, whose value travels as text (issue 720). Every frozen enum the app reads must
     * still exist, and so must each it reads as text ([readAsText]); one it does not read may be gone (issue 733).
     */
    @Test
    fun noEnumHasAValueTheInstalledAppLacks() {
        val frozen = frozenEnums()
        assertTrue(frozen.any { it.simpleName == "Store" } && frozen.size >= 10, "found ${frozen.map { it.simpleName }}")
        val problems = enumProblems(frozen, frozenClasses())
        assertTrue(problems.isEmpty(), problems.joinToString("\n"))
    }

    /**
     * The rule of [noEnumHasAValueTheInstalledAppLacks] on enums made for it (issue 720): a new value fails for each enum the
     * app reads, a plain one in an optional field or in a list as much as a `@Serializable` one; it is allowed only for a
     * plain one that a class the app never reads holds. On the frozen types: `Store` (a plain enum in `Offer`'s fields),
     * `MealSlot` and `MealStatus` are read, `LabelSource.Origin` is not.
     */
    @Test
    fun aNewValueFailsForEveryEnumTheAppReadsAndNotForOneItNeverReads() {
        val now = mapOf(
            OldInField::class.java to NowInField::class.java, OldInList::class.java to NowInList::class.java,
            OldMarked::class.java to NowMarked::class.java, OldUnsent::class.java to NowUnsent::class.java,
        )
        val classes = listOf(OldBox::class.java, OldHolder::class.java) + now.keys
        val problems = enumProblems(now.keys.toList(), classes, currentOf = now::get)
        assertEquals(listOf("NowInField.B", "NowInList.B", "NowMarked.B"), problems.map { it.substringBefore(':').substringAfterLast('$') })

        val read = readByTheApp(frozenEnums(), frozenClasses()).map { it.name.removePrefix("dev.tobins.mealplanner.released.api.") }
        assertTrue(listOf("Store", "MealSlot", "MealStatus").all { it in read } && "LabelSource\$Origin" !in read, "$read")
    }

    enum class OldInField { A }
    enum class NowInField { A, B }
    enum class OldInList { A }
    enum class NowInList { A, B }

    @Serializable
    enum class OldMarked { A }
    enum class NowMarked { A, B }
    enum class OldUnsent { A }
    enum class NowUnsent { A, B }

    @Serializable
    data class OldBox(val one: OldInField? = null, val many: List<OldInList> = emptyList())

    /** Holds [OldUnsent] as `LabelSource` holds `Origin`: it is not `@Serializable`, so no response has it. */
    data class OldHolder(val unsent: OldUnsent)

    /**
     * The rule of [noEnumHasAValueTheInstalledAppLacks] on a frozen enum that is gone, with enums made for it (issue 733): it
     * is refused when the app reads it, in a field, in a list or `@Serializable` itself, and also when its name is now a class
     * that is no enum; it may be gone when only a class the app never reads holds it, or nothing does, as the three enums of
     * v0.1.21 that issue 733 removed. One named as read as text is refused when gone, and may still gain a value.
     */
    @Test
    fun aGoneEnumFailsWhenTheAppReadsItAndNotWhenItNeverDoes() {
        val now = mapOf<Class<*>, Class<*>?>(
            OldInField::class.java to null, OldInList::class.java to OldBox::class.java,
            OldMarked::class.java to null, OldUnsent::class.java to null, OldAlone::class.java to null,
            OldAsText::class.java to null, OldAsTextGrowing::class.java to NowAsTextGrowing::class.java,
        )
        val classes = listOf(OldBox::class.java, OldHolder::class.java) + now.keys
        val asText = listOf(OldAsText::class.java, OldAsTextGrowing::class.java)
        val problems = enumProblems(now.keys.toList(), classes, currentOf = now::get, asText = asText)
        val gone = listOf("OldInField", "OldInList", "OldMarked", "OldAsText").map { "$it is gone or no longer an enum" }
        assertEquals(gone, problems.map { it.substringAfterLast('$') })
    }

    /** Held by nothing at all, as each of the three enums issue 733 removed. */
    enum class OldAlone { A }

    /** Held by nothing the app decodes, but read as text, as `LabelSource.Origin` ([readAsText]). */
    enum class OldAsText { A }
    enum class OldAsTextGrowing { A }
    enum class NowAsTextGrowing { A, B }

    /**
     * The enums whose values the installed app reads as text, which [readByTheApp] cannot see: an enum whose values travel
     * in a string field, a route's path or its query belongs here. Each is refused when it is gone (issue 733), as a read enum
     * is, but may gain a value (issue 720): the app keeps text it cannot parse as it is, as v0.1.20 kept the source
     * `jumbo:<sku>`. `LabelSource.Origin` is read in `LabelNutrition.source` (`LabelSource.parse`).
     */
    private val readAsText: List<Class<*>> = listOf(LabelSource.Origin::class.java)

    /**
     * What [noEnumHasAValueTheInstalledAppLacks] refuses among [frozen], of each enum the app reads from [classes]
     * ([readByTheApp]): one whose current one ([currentOf]) is gone or no enum, and a value the current one has that the
     * frozen one lacks. An enum the app does not read may be gone (issue 733): nothing the app decodes holds it. One of
     * [asText] counts as read for being gone only.
     */
    private fun enumProblems(
        frozen: List<Class<*>>,
        classes: List<Class<*>>,
        currentOf: (Class<*>) -> Class<*>? = ::sharedClassOf,
        asText: List<Class<*>> = readAsText,
    ): List<String> {
        val read = readByTheApp(frozen, classes)
        return frozen.filter { it in read || it in asText }.flatMap { old ->
            val current = currentOf(old)?.takeIf { it.isEnum }
                ?: return@flatMap listOf("${old.name.replace(".released", "")} is gone or no longer an enum")
            if (old !in read) return@flatMap emptyList()
            (current.enumConstants.map { (it as Enum<*>).name } - old.enumConstants.map { (it as Enum<*>).name }.toSet()).map { value ->
                "${current.name}.$value: installed apps cannot read this value of ${old.simpleName} and fail on the whole response; " +
                    "it must wait until a release that has it is installed and scripts/freeze-api.sh has frozen that release"
            }
        }
    }

    /** The class of the shared code that the frozen class [old] was copied from, or null when it is gone. */
    private fun sharedClassOf(old: Class<*>): Class<*>? = try {
        Class.forName(old.name.replace(".released", ""))
    } catch (gone: ClassNotFoundException) {
        null
    }

    /**
     * The enums among [frozen] that the installed app can read: each that is `@Serializable` itself, and each that a
     * `@Serializable` class among [classes] holds, in a field, a list, a map or a class it holds in turn, as the serializers
     * the app decodes with see them. Being unmarked alone proves nothing: a plain enum (`Store`) is read as a field of a
     * `@Serializable` class without being marked itself. A serializer this cannot see through, or an enum it finds that is
     * not one of [frozen], fails the check, so that an enum the app reads is never left out by mistake.
     */
    private fun readByTheApp(frozen: List<Class<*>>, classes: List<Class<*>>): Set<Class<*>> {
        val seen = HashSet<SerialDescriptor>()
        val held = mutableSetOf<String>()
        fun walk(descriptor: SerialDescriptor) {
            if (!seen.add(descriptor)) return
            check(descriptor.kind != SerialKind.CONTEXTUAL) { "cannot tell what ${descriptor.serialName} holds" }
            if (descriptor.kind == SerialKind.ENUM) held += descriptor.serialName.removeSuffix("?")
            descriptor.elementDescriptors.forEach(::walk)
        }
        classes.filter { !it.isEnum && it.isAnnotationPresent(Serializable::class.java) }.forEach { walk(serializer(it).descriptor) }
        val byName = frozen.associateBy { it.canonicalName }
        held.forEach { check(it in byName) { "the app reads the enum $it, which is not one of the frozen enums" } }
        return frozen.filter { it.isAnnotationPresent(Serializable::class.java) }.toSet() + held.map(byName::getValue)
    }

    /** The enum classes of the `released` package and below, found in the test classes. */
    private fun frozenEnums(): List<Class<*>> = frozenClasses().filter { it.isEnum }

    /** The classes of the `released` package and below, found in the test classes. */
    private fun frozenClasses(): List<Class<*>> {
        val root = File(checkNotNull(javaClass.classLoader.getResource("dev/tobins/mealplanner/released")).toURI())
        return root.walkTopDown().filter { it.extension == "class" }.map {
            Class.forName("dev.tobins.mealplanner.released." + it.relativeTo(root).path.removeSuffix(".class").replace(File.separatorChar, '.'))
        }.toList()
    }
}
