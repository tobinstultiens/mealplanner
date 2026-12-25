package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.MappingRequest
import dev.tobins.mealplanner.api.PickInput
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.api.ShoppingCheck
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.api.ShoppingRowKey
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.server.Interleaving
import dev.tobins.mealplanner.server.ServerConfig
import dev.tobins.mealplanner.server.TestTokens
import dev.tobins.mealplanner.server.UserScope
import dev.tobins.mealplanner.server.accounts.AccountStore
import dev.tobins.mealplanner.server.accounts.Identity
import dev.tobins.mealplanner.server.accounts.Logins
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.ingredients.FoodStore
import dev.tobins.mealplanner.server.ingredients.NevoFoods
import dev.tobins.mealplanner.server.module
import dev.tobins.mealplanner.server.openDatabase
import dev.tobins.mealplanner.server.prices.PriceScope
import io.ktor.client.HttpClient
import io.ktor.client.call.body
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
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.time.LocalDate
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A tick of the list of the week's picks remembers what its row said, so the list can tell what was bought of a row no
 * pick needs any more (issue 90); and it follows its row when the row's text is linked to an ingredient (issue 116).
 */
class WeekTicksTest {
    private val week = "2026-11-16"

    private lateinit var db: Database

    private fun ApplicationTestBuilder.start(): HttpClient {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        db = openDatabase(config.databaseUrl).second
        application { module(config, db, emptyList(), priceSource = null, verifier = TestTokens, today = { LocalDate.parse(week) }) }
        return createClient {
            install(ContentNegotiation) { json() }
            defaultRequest {
                bearerAuth("t")
                contentType(ContentType.Application.Json)
            }
        }
    }

    private fun userId() = db.userQueries.selectBySubject("sub-t").executeAsOne().id

    /** Makes a recipe of [servings] and [lines] and picks it for the week with all its servings; gives its id. */
    private suspend fun HttpClient.pickNew(title: String, servings: Int, lines: String): Long {
        val recipe = post("/api/recipes") { setBody(RecipeInput(title, servings, lines, "Cook.")) }.body<RecipeDetail>().summary
        assertEquals(HttpStatusCode.OK, put("/api/picks/$week/${recipe.id}") { setBody(PickInput(servings)) }.status)
        return recipe.id
    }

    private suspend fun HttpClient.list(): WeekShopping = get("/api/shopping/$week").body()

    private suspend fun HttpClient.tick(key: String): HttpResponse = put("/api/shopping/$week") { setBody(ShoppingCheck(key, true)) }

    private val WeekShopping.rows: List<ShoppingRow> get() = groups.flatMap { it.rows }

    private fun WeekShopping.row(name: String): ShoppingRow = rows.single { it.name == name }

    @Test
    fun aRouteTheServerDoesNotHaveAnswers404WithoutSayingWhatWasNotFound() = testApplication {
        // How a server from before a route answers it: the app falls back on that, and only on that, as a 404 of the
        // routes themselves says what was not found.
        val http = start()
        val unknown = http.put("/api/shopping/$week/not-a-route") { setBody(ShoppingRowKey("i1")) }
        assertEquals(HttpStatusCode.NotFound, unknown.status)
        assertTrue("error" !in unknown.bodyAsText())
        val known = http.put("/api/shopping/$week/again") { setBody(ShoppingRowKey("i1")) }
        assertEquals(HttpStatusCode.NotFound, known.status)
        assertTrue("\"error\"" in known.bodyAsText())
    }

    @Test
    fun aCountedRowRemembersItsPiecesWhenItsPickIsRemoved() = testApplication {
        val http = start()
        val fruit = http.post("/api/ingredients") { setBody(IngredientInput("Pomegranate", gramsPerPiece = 300.0)) }.body<Ingredient>()
        val bowl = http.pickNew("Fruit", 1, "2 | pomegranate | ripe")
        val pomegranate = http.list().row("Pomegranate")
        assertEquals(Triple("i${fruit.id}", 2.0, 600.0), Triple(pomegranate.key, pomegranate.pieces, pomegranate.grams))
        val ticked = http.tick(pomegranate.key).body<WeekShopping>().row("Pomegranate")
        assertEquals(2.0 to 600.0, ticked.boughtPieces to ticked.boughtGrams)

        // The pick is taken off: the pomegranates are bought and no pick needs them.
        http.delete("/api/picks/$week/$bowl")
        val gone = http.list().rows.single()
        assertEquals(Triple(pomegranate.key, "Pomegranate", pomegranate.category), Triple(gone.key, gone.name, gone.category))
        assertEquals(2.0 to 600.0, gone.boughtPieces to gone.boughtGrams)
        assertEquals(true to true, gone.checked to gone.noLongerNeeded)
    }

    @Test
    fun aTickFromBeforeTicksRememberedIsAPlainTickAndNeverListedApart() = testApplication {
        val http = start()
        val salad = http.pickNew("Chicken salad", 1, "200 | g | lettuce\n150 | g | chicken fillet")
        http.pickNew("Rice bowl", 1, "150 | g | chicken fillet\n80 | g | rice")
        val lettuce = http.list().row("Lettuce")
        val chicken = http.list().row("Chicken fillet")
        // Ticks as version 11 of the database left them: the key only.
        for (key in listOf(lettuce.key, chicken.key)) db.shoppingQueries.insertCheck(userId(), week, key, null, null, null, null, null)

        var list = http.list()
        for (name in listOf("Lettuce", "Chicken fillet")) {
            assertTrue(list.row(name).checked)
            assertEquals(null to null, list.row(name).boughtGrams to list.row(name).boughtPieces, name)
        }
        // Ticking one again (as an app re-sending it would) keeps it as it was.
        assertNull(http.tick(chicken.key).body<WeekShopping>().row("Chicken fillet").boughtGrams)

        http.delete("/api/picks/$week/$salad")
        list = http.list()
        assertTrue(list.rows.none { it.key == lettuce.key }, "nothing is known of what was bought")
        assertTrue(list.row("Chicken fillet").checked)
    }

    @Test
    fun aTickedTextRowStaysTickedWhenItsTextIsLinkedToAnIngredient() = testApplication {
        val http = start()
        // A dinner with lines no ingredient is linked to (keys t:<text>), and one of an ingredient of the catalogue.
        val paste = http.post("/api/ingredients") { setBody(IngredientInput("Sesame paste")) }.body<Ingredient>()
        http.pickNew("Mezze", 2, "30 | g | tahini\n20 | g | harissa\n10 | g | yuzu kosho\n15 | g | amchur\n10 | g | sesame paste")
        for (key in listOf("t:tahini", "t:harissa", "t:yuzu kosho", "t:amchur", "i${paste.id}")) http.tick(key)

        // Linked by an ingredient of its name, and by a link to one of another name: the tick follows the row,
        // with what it remembers, rather than stay behind as bought and no longer needed (issue 116).
        val harissa = http.post("/api/ingredients") { setBody(IngredientInput("Harissa")) }.body<Ingredient>()
        val citrus = http.post("/api/ingredients") { setBody(IngredientInput("Citrus chili paste")) }.body<Ingredient>()
        http.put("/api/mappings") { setBody(MappingRequest("yuzu kosho", ingredientId = citrus.id)) }
        var list = http.list()
        for ((id, grams) in listOf(harissa.id to 20.0, citrus.id to 10.0)) {
            val row = list.rows.single { it.key == "i$id" }
            assertEquals(true to grams, row.checked to row.boughtGrams, row.name)
        }
        assertTrue(list.row("Amchur").checked, "a text not linked keeps its tick")
        assertEquals(emptyList(), list.rows.filter { it.noLongerNeeded })

        // Linked to an ingredient whose row is ticked already: neither tick changes. The row needs more than its tick
        // says, and the text's tick is what was bought of it.
        http.put("/api/mappings") { setBody(MappingRequest("tahini", ingredientId = paste.id)) }
        list = http.list()
        val row = list.rows.single { it.key == "i${paste.id}" }
        assertEquals(Triple(true, 10.0, 40.0), Triple(row.checked, row.boughtGrams, row.grams))
        assertEquals(listOf("t:tahini" to 30.0), list.rows.filter { it.noLongerNeeded }.map { it.key to it.boughtGrams })
    }

    @Test
    fun aTickedTextRowLinkedAndUnlinkedAgainIsTickedAsItWas() = testApplication {
        val http = start()
        val paste = http.post("/api/ingredients") { setBody(IngredientInput("Sesame paste")) }.body<Ingredient>()
        val citrus = http.post("/api/ingredients") { setBody(IngredientInput("Citrus chili paste")) }.body<Ingredient>()
        http.pickNew("Mezze", 2, "30 | g | yuzu kosho\n20 | g | tahini\n10 | g | sesame paste")
        http.tick("t:yuzu kosho")
        http.put("/api/mappings") { setBody(MappingRequest("yuzu kosho", ingredientId = citrus.id)) }
        assertTrue(http.list().rows.single { it.key == "i${citrus.id}" }.checked, "linked, the tick follows the row")

        // Unlinked, it goes back to the text's row with what it remembers, rather than stay behind on the ingredient as
        // bought and no longer needed while the text's row starts un-ticked.
        assertEquals(HttpStatusCode.NoContent, http.delete("/api/mappings?text=yuzu%20kosho").status)
        var list = http.list()
        val row = list.rows.single { it.key == "t:yuzu kosho" }
        assertEquals(true to 30.0, row.checked to row.boughtGrams)
        assertEquals(emptyList(), list.rows.filter { it.noLongerNeeded })

        // A tick of an ingredient whose row other lines still make stays with it: what was bought is not known to be the text's.
        http.put("/api/mappings") { setBody(MappingRequest("tahini", ingredientId = paste.id)) }
        http.tick("i${paste.id}")
        http.delete("/api/mappings?text=tahini")
        list = http.list()
        assertEquals(true to 10.0, list.rows.single { it.key == "i${paste.id}" }.let { it.checked to it.grams })
        assertEquals(false, list.rows.single { it.key == "t:tahini" }.checked)
    }

    /** Issue 795: a food chosen for a row whose food has a row of its own, and that undone. */
    @Test
    fun aTickedTextRowJoinedWithAFoodsRowIsTickedAndUndoneBothRowsAreAsTheyWere() = testApplication {
        val http = start()
        val mayonnaise = http.post("/api/ingredients") { setBody(IngredientInput("Mayonnaise")) }.body<Ingredient>()
        // One recipe has the text with words after it that the row leaves out, another in capitals.
        http.pickNew("Burgers", 1, "30 | g | Light mayo, to serve\n300 | g | mayonnaise")
        http.pickNew("Sandwich", 1, "20 | g | LIGHT mayo (cold)")
        val text = http.list().row("Light mayo")
        assertEquals(Triple("t:light mayo", 50.0, listOf("Burgers", "Sandwich")), Triple(text.key, text.grams, text.recipes))
        http.tick(text.key)
        val before = http.list()

        // What the app sends: the text of the row's key.
        val link = MappingRequest(text.key.removePrefix("t:"), ingredientId = mayonnaise.id)
        assertEquals(HttpStatusCode.OK, http.put("/api/mappings") { setBody(link) }.status)
        val joined = http.list().rows.single()
        assertEquals(Triple("i${mayonnaise.id}", 350.0, true), Triple(joined.key, joined.grams, joined.checked), "every line of the row is the food")

        assertEquals(HttpStatusCode.NoContent, http.delete("/api/mappings?text=light%20mayo").status)
        assertEquals(before, http.list(), "the text's row is ticked with what it remembers, the food's is not")

        // A tick made on the food's own row says nothing of the text, and stays with the food.
        http.put("/api/shopping/$week") { setBody(ShoppingCheck(text.key, false)) }
        http.tick("i${mayonnaise.id}")
        val foodTicked = http.list()
        http.put("/api/mappings") { setBody(link) }
        http.delete("/api/mappings?text=light%20mayo")
        assertEquals(foodTicked, http.list())
    }

    @Test
    fun ticksOfRowsNotOnTheListAreKeptAndRememberNothing() = testApplication {
        val http = start()
        http.pickNew("Salad", 1, "200 | g | lettuce")
        // A key of a row this week's list doesn't have (an app's list from before a pick changed):
        // still ticked, as always, but not listed as bought, as nothing is known of it.
        assertEquals(HttpStatusCode.OK, http.tick("t:leek").status)
        assertEquals(HttpStatusCode.OK, http.tick("i999999").status)
        assertEquals(emptyList(), http.list().rows.filter { it.noLongerNeeded })
        val stored = db.shoppingQueries.selectChecks(userId(), week).executeAsList()
        assertEquals(setOf("t:leek", "i999999"), stored.map { it.itemKey }.toSet())
        assertTrue(stored.all { it.name == null && it.grams == null && it.pieces == null })

        // Ticks of the advice of the list of the plan's days, which issue 479 removed, are kept and never a row.
        for (key in listOf("ahead:i1", "stock:i1", "dismissed:buy-ahead")) db.shoppingQueries.insertCheck(userId(), week, key, "Rice", 500.0, null, 1.0, null)
        val list = http.list()
        assertEquals(listOf("Lettuce"), list.rows.map { it.name })
    }

    /**
     * A tick remembers its row as the list has it in the transaction that stores the tick: an ingredient made by another
     * request just before, which links the row's text, leaves no row behind that says it was bought and no pick needs it.
     */
    @Test
    fun aRowTickedWhileAnIngredientLinksItsTextIsNotLeftBoughtAndNoLongerNeeded() {
        val meddling = Interleaving(openDatabase("jdbc:sqlite::memory:").first)
        val db = Database(meddling)
        val foods = NevoFoods(FoodStore(db))
        val priceScope = PriceScope(db, emptyList(), null, foods)
        val alice = UserScope(
            Logins(AccountStore(db)).resolve(Identity("alice", "alice")).id, db, foods, priceScope.offers, priceScope.prices,
            createTempDirectory("pictures").toFile(), today = { LocalDate.parse(week) },
        )
        val salad = alice.recipes.edits.create(RecipeInput("Basil salad", 1, "20 | g | basil", "Mix.")).summary.id
        alice.recipes.picks.pick(week, salad, PickInput(1))
        val key = alice.shopping.week.get(week).groups.flatMap { it.rows }.single().key
        assertEquals("t:basil", key, "no ingredient is linked to the basil yet")

        // Another request makes the ingredient Basil, which links the row's text, right before the tick is stored.
        var ran = false
        meddling.once(at = { it == Interleaving.BEGIN }) {
            alice.ingredients.create(IngredientInput("Basil"))
            ran = true
        }
        alice.shopping.weekChanges.setChecked(week, ShoppingCheck(key, true))
        assertTrue(ran, "the basil was linked while the row was ticked")

        val after = alice.shopping.week.get(week).groups.flatMap { it.rows }
        val basil = alice.ingredients.list().single { it.name == "Basil" }.id
        assertEquals(listOf("i$basil" to false), after.map { it.key to it.noLongerNeeded }, "the picks need the ingredient Basil now, and nothing is left behind")
    }
}
