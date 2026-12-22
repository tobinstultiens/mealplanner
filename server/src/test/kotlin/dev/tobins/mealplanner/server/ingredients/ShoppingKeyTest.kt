package dev.tobins.mealplanner.server.ingredients

import dev.tobins.mealplanner.api.ShoppingCheck
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.server.ServerConfig
import dev.tobins.mealplanner.server.TestTokens
import dev.tobins.mealplanner.server.module
import dev.tobins.mealplanner.server.openDatabase
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ShoppingKeyTest {
    /** The strings the app and `shoppingCheck` hold already; they must never change. */
    private val keys = mapOf(
        "i12" to ShoppingKey.Ingredient(12),
        "t:olive oil" to ShoppingKey.Text("olive oil"),
        "x:5" to ShoppingKey.Extra(5),
        "stock-up-dismissed:i9" to ShoppingKey.StockUpDismissed(9),
        "to-buy:i9" to ShoppingKey.ToBuy(9),
    )

    @Test
    fun eachKindIsTheStringItWasBefore() {
        for ((text, key) in keys) {
            assertEquals(text, key.toString())
            assertEquals(key, ShoppingKey.parse(text))
        }
    }

    @Test
    fun aTextKeyIsWhateverFollowsItsPrefix() {
        // A recipe line's text may look like another kind of key; it is still text.
        assertEquals(ShoppingKey.Text("ahead:i7"), ShoppingKey.parse("t:ahead:i7"))
        assertEquals(ShoppingKey.Text(""), ShoppingKey.parse("t:"))
    }

    @Test
    fun aKeyNoListHasIsRefused() {
        val unknown = listOf(
            "ix", "ichicken", "i", "i1.5", "", "x:", "x:coffee", "x5",
            "nonsense", "stock-up-dismissed:i", "stock-up-dismissed:ix", "stock-up-dismissed:9",
            "to-buy:i", "to-buy:ix", "to-buy:9", "to-buy:i09",
            // The advice of the list of the plan's days, which issue 479 removed, has no rows any more.
            "ahead:i7", "stock:i8", "dismissed:buy-ahead", "dismissed:stock-up",
            // Another spelling of a key names no row: a tick under it would never show.
            "i007", "i+5", "i 5", "x:05",
        )
        for (text in unknown) {
            assertNull(ShoppingKey.parseOrNull(text), text)
            val refused = assertFailsWith<IllegalArgumentException>(text) { ShoppingKey.parse(text) }
            assertEquals("Unknown shopping item $text", refused.message)
        }
    }

    @Test
    fun aTickUnderAKeyNoListHasIsRefusedAndNothingIsStored() = testApplication {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        val db = openDatabase(config.databaseUrl).second
        application { module(config, db, offerSources = emptyList(), priceSource = null, verifier = TestTokens) }
        val http = createClient {
            install(ContentNegotiation) { json() }
            defaultRequest {
                bearerAuth("alice")
                contentType(ContentType.Application.Json)
            }
        }
        val week = "2026-11-16"
        suspend fun tick(key: String) = http.put("/api/shopping/$week") { setBody(ShoppingCheck(key, true)) }

        assertEquals(HttpStatusCode.BadRequest, tick("nonsense").status)
        assertEquals(HttpStatusCode.BadRequest, tick("ahead:i7").status)
        // A dismissed suggestion to stock up is no row: it is dismissed on the list of the picks, not ticked (issue 475).
        assertEquals(HttpStatusCode.BadRequest, tick("stock-up-dismissed:i12").status)
        // Nor is a food to buy though it is probably at home: its row has the key of its ingredient (issue 782).
        assertEquals(HttpStatusCode.BadRequest, tick("to-buy:i12").status)
        // A key of a row this week's list does not have (any more) is kept, as before.
        assertEquals(HttpStatusCode.OK, tick("i12").status)
        assertEquals(week, tick("t:olive oil").body<WeekShopping>().weekStart)

        val userId = db.userQueries.selectBySubject("sub-alice").executeAsOne().id
        assertEquals(setOf("i12", "t:olive oil"), db.shoppingQueries.selectChecks(userId, week).executeAsList().map { it.itemKey }.toSet())
    }
}
