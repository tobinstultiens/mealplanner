package dev.tobins.mealplanner.server.recipes

import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.MappedLine
import dev.tobins.mealplanner.api.MappingRequest
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.api.RecipeLineInput
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.api.UnmappedText
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.recipes.PlainLines
import dev.tobins.mealplanner.server.ServerConfig
import dev.tobins.mealplanner.server.TestTokens
import dev.tobins.mealplanner.server.module
import dev.tobins.mealplanner.server.openDatabase
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.time.LocalDate
import kotlin.io.path.createTempFile
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A line that starts with the word for a part of a food (issue 797), saved with bars or typed without, against the start
 * catalogue: the food it means, and what the recipe and the list say of it.
 */
class PartWordLinesTest {
    private fun nevoFood(code: Int, group: String, name: String) = "NEVO-Online 2025 9.0|$group|$group|$code|$name|$name||per 100g|100|1|1|0|1|0|1|5"

    /** The NEVO foods of the start catalogue these tests use, and a celery, which the catalogue lacks. */
    private val nevo = listOf(
        "\"NEVO-versie/NEVO-version\"|\"Voedingsmiddelgroep\"|\"Food group\"|\"NEVO-code\"|\"Voedingsmiddelnaam/Dutch food name\"|\"Engelse naam/Food name\"|\"Synoniem\"|\"Hoeveelheid/Quantity\"|\"ENERCC (kcal)\"|\"PROT (g)\"|\"FAT (g)\"|\"FASAT (g)\"|\"CHO (g)\"|\"SUGAR (g)\"|\"FIBT (g)\"|\"NA (mg)\"",
        nevoFood(830, "Vegetables", "Garlic raw"),
        nevoFood(2734, "Vegetables", "Tomato raw"),
        nevoFood(1427, "Meat and poultry", "Pork ribs raw"),
        nevoFood(9001, "Vegetables", "Celery raw"),
    ).joinToString("\r\n")

    private lateinit var driver: app.cash.sqldelight.db.SqlDriver

    private fun ApplicationTestBuilder.start(): HttpClient {
        val config = ServerConfig(
            port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null,
            nevoFile = createTempFile("nevo", ".csv").toFile().apply { writeText(nevo) },
        )
        val (opened, db) = openDatabase(config.databaseUrl)
        driver = opened
        application { module(config, db, offerSources = emptyList(), priceSource = null, verifier = TestTokens, today = { LocalDate.parse(PICK_WEEK) }) }
        return pickClient("alice")
    }

    private suspend fun HttpClient.food(name: String, gramsPerPiece: Double? = null) =
        answer(post("/api/ingredients") { setBody(IngredientInput(name, nevoCode = 9001, gramsPerPiece = gramsPerPiece)) }, HttpStatusCode.Created)

    /** What the editor's look-up answers for [inputs]. */
    private suspend fun HttpClient.lookUp(inputs: List<RecipeLineInput>): List<MappedLine> =
        answer(post("/api/recipes/lines") { setBody(inputs) }, HttpStatusCode.OK).body()

    private suspend fun HttpClient.foodsOf(text: String): List<String?> = lookUp(PlainLines.read(text)).map { it.ingredientName }

    private suspend fun HttpClient.save(lines: List<RecipeLineInput>): RecipeDetail =
        answer(post("/api/recipes") { setBody(RecipeInput("Saved", 1, instructions = "Cook.", lines = lines)) }, HttpStatusCode.Created).body()

    /** [text] pasted into the editor and saved as it saves: each row with the food the look-up answered. */
    private suspend fun HttpClient.paste(text: String): RecipeDetail {
        val inputs = PlainLines.read(text)
        return save(inputs.zip(lookUp(inputs)) { input, found -> input.copy(ingredientId = found.ingredientId) })
    }

    /** The rows of the list once [recipe] is picked, by name. */
    private suspend fun HttpClient.rowsOf(recipe: RecipeDetail): List<ShoppingRow> {
        pick(recipe.summary.id, 1)
        return get("/api/shopping/$PICK_WEEK").body<WeekShopping>().groups.flatMap { it.rows }.sortedBy { it.name }
    }

    private fun ShoppingRow.said() = "$name, ${measure?.amount ?: pieces} ${measure?.unit.orEmpty()}".trim()

    private val spellings = listOf(
        "clove", "cloves", "teen", "tenen", "teentje", "teentjes",
        "slice", "slices", "plak", "plakken", "plakje", "plakjes", "snee", "snede", "sneden", "sneeën", "sneetje", "sneetjes",
        "schijf", "schijven", "schijfje", "schijfjes", "sprig", "sprigs", "tak", "takken", "takje", "takjes",
        "sheet", "sheets", "vel", "vellen", "velletje", "velletjes", "bunch", "bunches", "bos", "bossen", "bosje", "bosjes",
        "stalk", "stalks", "stengel", "stengels", "handful", "handfuls", "handje", "handjes", "handvol", "handjevol", "handenvol",
        "pinch", "pinches", "snufje", "snufjes", "stick", "sticks", "stokje", "stokjes", "knob", "knobs", "klontje", "klontjes",
        "leaf", "leaves", "blaadje", "blaadjes", "blad", "bladeren", "rib", "ribs", "ribbe", "ribben",
        "floret", "florets", "roosje", "roosjes", "wedge", "wedges", "partje", "partjes", "parten",
    )

    @Test
    fun aPartInAnySpellingIsOfTheFoodBehindIt() = testApplication {
        val http = start()
        http.food("Celery", gramsPerPiece = 500.0)

        for (lines in listOf(spellings.map { "2 | $it | celery" }, spellings.map { "2 $it celery" }, spellings.map { "2 $it of celery" })) {
            val found = http.foodsOf(lines.joinToString("\n"))

            assertEquals(emptyList(), lines.zip(found).filter { it.second != "Celery" })
        }
    }

    @Test
    fun theRecipeAndTheListSayTheFoodAndItsPart() = testApplication {
        val http = start()

        val recipe = answer(
            http.post("/api/recipes") { setBody(RecipeInput("Aioli", 1, "2 | tenen | garlic\n3 | teen | knoflook", "Cook.")) },
            HttpStatusCode.Created,
        ).body<RecipeDetail>()

        assertEquals(listOf<Pair<String?, Double?>>("Garlic" to 8.0, "Garlic" to 12.0), recipe.ingredients.map { it.ingredientName to it.grams })
        assertEquals(listOf("Garlic, 5.0 clove"), http.rowsOf(recipe).map { it.said() })
    }

    @Test
    fun aRecipeSavedBeforeIsReadSoToo() = testApplication {
        val http = start()
        val recipe = http.save(listOf(RecipeLineInput(1.0, "g", "salt")))
        // The columns as every version has stored "2 | tenen | garlic": the word as written for the unit, counted.
        driver.execute(null, "UPDATE recipeIngredient SET amount = 2, unit = 'tenen', dimension = 'COUNT', baseAmount = NULL, item = 'garlic'", 0)

        assertEquals(listOf("Garlic, 2.0 clove"), http.rowsOf(recipe).map { it.said() })
    }

    @Test
    fun aPastedPartSavedAsTheEditorSavesItIsOfItsFood() = testApplication {
        val http = start()
        http.food("Celery", gramsPerPiece = 500.0)

        val recipe = http.paste("2 tenen garlic\n2 ribs celery")

        assertEquals(listOf<String?>("Garlic", "Celery"), recipe.ingredients.map { it.ingredientName })
        assertEquals(listOf("Celery, 2.0 rib", "Garlic, 2.0 clove"), http.rowsOf(recipe).map { it.said() })
    }

    /** As the main branch had them: what a container is and weighs is issue 814. */
    @Test
    fun aPastedContainerOrNameStaysAsItWas() = testApplication {
        val http = start()

        val recipe = http.paste("2 cans tomatoes\n2 jars garlic\n2 pak choi")

        assertEquals(listOf<String?>(null, null, null), recipe.ingredients.map { it.ingredientName })
        assertEquals(listOf("Cans tomatoes, 2.0", "Jars garlic, 2.0", "Pak choi, 2.0"), http.rowsOf(recipe).map { it.said() })
        assertEquals(listOf<String?>(null, null), http.foodsOf("2 | cans | tomatoes\n2 | pak | choi"))
    }

    @Test
    fun whereTheTextBehindIsNoFoodOfTheAccountTheLineStaysAsItWas() = testApplication {
        val http = start()

        val found = http.foodsOf("4 | ribs | meaty\n4 | ribs | large\n4 | ribs |\n4 ribs\n4 spare ribs\n1 | rib | of beef\n2 ribs celery\n2 | tenen | shallots")

        // "Ribs" is a name of the pork in the start catalogue, so ribs of nothing the account has are that, as before.
        assertEquals(listOf("Pork spareribs", "Pork spareribs", "Pork spareribs", "Pork spareribs", "Pork spareribs", null, null, null), found)
        val recipe = http.paste("2 | tenen | shallots\n2 leaves picked")
        assertEquals(listOf("Leaves picked, 2.0", "Tenen, 2.0 clove"), http.rowsOf(recipe).map { it.said() })
    }

    @Test
    fun aFoodWhoseNameStartsWithSuchAWordStaysThatFood() = testApplication {
        val http = start()
        for (name in listOf("Pak choi", "Rib roast", "Roast", "Blaadjes sla", "Sla")) http.food(name)

        assertEquals(
            listOf("Pak choi", "Rib roast", "Rib roast", "Blaadjes sla", "Bay leaf"),
            http.foodsOf("2 pak choi\n1 rib roast\n1 | rib roast |\n1 blaadjes sla\n2 bay leaves"),
        )
        // Both words name "Rib roast", so it is no rib of "Roast".
        assertEquals(listOf<String?>(null), http.foodsOf("1 | rib | roast"))
    }

    @Test
    fun theAccountsOwnLinkForTheLineGoesFirst() = testApplication {
        val http = start()
        val tomato = http.get("/api/ingredients").body<List<dev.tobins.mealplanner.api.Ingredient>>().first { it.name == "Tomato" }
        answer(http.put("/api/mappings") { setBody(MappingRequest("tenen, garlic", ingredientId = tomato.id)) }, HttpStatusCode.OK)

        assertEquals(listOf<String?>("Tomato", "Garlic"), http.foodsOf("2 | tenen | garlic\n2 | teen | garlic"))
    }

    @Test
    fun aFoodFoundBehindAPartIsListedForItsWeightByThatText() = testApplication {
        val http = start()
        http.food("Celery")
        http.save(listOf(RecipeLineInput(2.0, "tenen", "celery")))

        assertEquals(listOf("celery"), http.get("/api/mappings/unmapped").body<List<UnmappedText>>().map { it.text })
    }
}
