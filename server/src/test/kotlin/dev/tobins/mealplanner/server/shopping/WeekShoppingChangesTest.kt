package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.ShoppingCheck
import dev.tobins.mealplanner.api.ShoppingExtraInput
import dev.tobins.mealplanner.api.ShoppingList
import dev.tobins.mealplanner.api.ShoppingRowKey
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.server.recipes.PICK_WEEK
import dev.tobins.mealplanner.server.recipes.answer
import dev.tobins.mealplanner.server.recipes.newRecipe
import dev.tobins.mealplanner.server.recipes.pick
import dev.tobins.mealplanner.server.recipes.pickClient
import dev.tobins.mealplanner.server.recipes.pickKitchen
import dev.tobins.mealplanner.server.recipes.pickServer
import dev.tobins.mealplanner.server.recipes.rounded
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Ticks and own items on the list of the week's picks (issue 474): stored as on the list of the plan's days, which reads
 * the same ones, with what a row says and saves as it is ticked, a tick sent late within bounds and a row ticked again.
 */
class WeekShoppingChangesTest {
    @Test
    fun aTickRemembersTheRowAndWhatItsOfferSavesAndTheListOfThePlansDaysHasItToo() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val kitchen = http.pickKitchen()
        val stew = http.newRecipe("Stew", 2, "400 | g | Beef\n200 | g | Lentils")
        http.pick(stew.id, 2)
        val beef = "i${kitchen.beef.id}"

        val ticked = http.tick(beef).groups.flatMap { it.rows }.single { it.key == beef }
        assertEquals(listOf(true, 400.0, 2.0), listOf(ticked.checked, ticked.boughtGrams, rounded(ticked.boughtSaving)))
        val coffee = answer(http.post("/api/shopping/$PICK_WEEK/extras") { setBody(ShoppingExtraInput("Coffee")) }, HttpStatusCode.Created)
            .body<WeekShopping>().groups.flatMap { it.rows }.single { it.name == "Coffee" }

        // The week has no plan: the list of its days has the tick as bought and no longer needed, and the own item.
        val days = http.get("/api/plans/$PICK_WEEK/shopping").body<ShoppingList>()
        assertEquals(listOf(beef), days.noLongerNeeded.map { it.key })
        assertEquals(listOf(coffee.key), days.items.map { it.key })

        // Deleted on the list of the picks, the own item is gone from both.
        answer(http.delete("/api/shopping/$PICK_WEEK/extras/${coffee.id()}"), HttpStatusCode.OK)
        assertEquals(emptyList(), http.get("/api/plans/$PICK_WEEK/shopping").body<ShoppingList>().items)
        answer(http.delete("/api/shopping/$PICK_WEEK/extras/${coffee.id()}"), HttpStatusCode.NotFound)
    }

    @Test
    fun aTickSentLateKeepsWhatThePhoneShowedWithinTheRowsBounds() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val kitchen = http.pickKitchen()
        val stew = http.newRecipe("Stew", 2, "400 | g | Beef\n200 | g | Lentils")
        http.pick(stew.id, 2)
        val beef = "i${kitchen.beef.id}"
        val lentils = "i${kitchen.lentils.id}"
        suspend fun late(key: String, shown: ShoppingCheck.Shown) =
            answer(http.put("/api/shopping/$PICK_WEEK") { setBody(ShoppingCheck(key, true, shown = shown)) }, HttpStatusCode.OK)
                .body<WeekShopping>().groups.flatMap { it.rows }.single { it.key == key }

        // Ticked yesterday, when the stew needed 300 g and saved €1.50: within the row's bounds, so kept.
        val kept = late(beef, ShoppingCheck.Shown(grams = 300.0, saving = 1.5, tickedOn = "2026-11-15"))
        assertEquals(300.0 to 1.5, kept.boughtGrams to kept.boughtSaving)
        // A weight beyond twice the row's, and a saving beyond what the row costs (€0.80), are the server's own.
        val bounded = late(lentils, ShoppingCheck.Shown(grams = 5000.0, saving = 9.0, tickedOn = "2026-11-15"))
        assertEquals(200.0 to 0.0, bounded.boughtGrams to bounded.boughtSaving)
    }

    @Test
    fun aRowThatNeedsMoreIsTickedAgainForWhatItNeedsNow() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val kitchen = http.pickKitchen()
        val stew = http.newRecipe("Stew", 2, "400 | g | Beef\n200 | g | Lentils")
        http.pick(stew.id, 2)
        val beef = "i${kitchen.beef.id}"
        val lentils = "i${kitchen.lentils.id}"
        http.tick(beef)
        http.pick(stew.id, 4)
        suspend fun again(key: String) = http.put("/api/shopping/$PICK_WEEK/again") { setBody(ShoppingRowKey(key)) }

        val more = http.list().groups.flatMap { it.rows }.single { it.key == beef }
        assertEquals(800.0 to 400.0, more.grams to more.boughtGrams)
        val again = answer(again(beef), HttpStatusCode.OK).body<WeekShopping>().groups.flatMap { it.rows }.single { it.key == beef }
        assertEquals(listOf(true, 800.0, 4.0), listOf(again.checked, again.boughtGrams, rounded(again.boughtSaving)))

        // A row not ticked has no tick to renew, an own item none of this kind, and one no pick needs any more is a 409.
        answer(again(lentils), HttpStatusCode.NotFound)
        answer(again("x:1"), HttpStatusCode.BadRequest)
        answer(http.delete("/api/picks/$PICK_WEEK/${stew.id}"), HttpStatusCode.OK)
        answer(again(beef), HttpStatusCode.Conflict)
        assertEquals(800.0, http.list().groups.flatMap { it.rows }.single { it.key == beef }.boughtGrams, "the refused one kept what was bought")
    }

    @Test
    fun whatTheListOfThePicksHasNotIsRefused() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val kitchen = http.pickKitchen()
        val stew = http.newRecipe("Stew", 2, "400 | g | Beef")
        http.pick(stew.id, 2)
        val before = http.list()

        // No advice to tick, no week that is not a Monday, no own item that is not there.
        for (key in listOf("ahead:i${kitchen.beef.id}", "stock:i${kitchen.beef.id}", "dismissed:buy-ahead", "nonsense")) {
            answer(http.put("/api/shopping/$PICK_WEEK") { setBody(ShoppingCheck(key, true)) }, HttpStatusCode.BadRequest)
        }
        answer(http.put("/api/shopping/2026-11-17") { setBody(ShoppingCheck("i${kitchen.beef.id}", true)) }, HttpStatusCode.BadRequest)
        answer(http.put("/api/shopping/$PICK_WEEK") { setBody(ShoppingCheck("x:999", true)) }, HttpStatusCode.NotFound)
        answer(http.post("/api/shopping/2026-11-17/extras") { setBody(ShoppingExtraInput("Coffee")) }, HttpStatusCode.BadRequest)
        answer(http.post("/api/shopping/$PICK_WEEK/extras") { setBody(ShoppingExtraInput(" ")) }, HttpStatusCode.BadRequest)
        assertEquals(before, http.list())
    }
}

/** The id of an own item's row, from its key `x:<id>`. */
private fun dev.tobins.mealplanner.api.ShoppingRow.id(): Long = key.removePrefix("x:").toLong()
