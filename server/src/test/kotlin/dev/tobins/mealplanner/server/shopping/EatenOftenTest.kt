package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.Combo
import dev.tobins.mealplanner.api.ComboInput
import dev.tobins.mealplanner.api.LogComboInput
import dev.tobins.mealplanner.api.LogFoodsInput
import dev.tobins.mealplanner.api.LogRecipeInput
import dev.tobins.mealplanner.api.LogTypedInput
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.ShoppingExtraInput
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.TypedEntry
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.recipes.PICK_WEEK
import dev.tobins.mealplanner.server.recipes.answer
import dev.tobins.mealplanner.server.recipes.newRecipe
import dev.tobins.mealplanner.server.recipes.pick
import dev.tobins.mealplanner.server.recipes.pickClient
import dev.tobins.mealplanner.server.recipes.pickKitchen
import dev.tobins.mealplanner.server.recipes.pickServer
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The suggestions to stock up on the list of the picks (issue 475): a food logged on at least 8 of the last 30 days with an
 * offer this week at the account's stores. On [pickServer]'s week, whose Monday is today, where chicken is 30% off at AH and
 * beef half price at Jumbo; lentils have no offer.
 */
class EatenOftenTest {
    private val today: LocalDate = LocalDate.parse(PICK_WEEK)
    private val nextWeek = "2026-11-23"

    @Test
    fun aFoodLoggedOnEightDaysWithAnOfferIsSuggestedAndOneOnSevenDaysOrWithoutAnOfferIsNot() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val kitchen = http.pickKitchen()
        // The first and last of the 30 days count: today and the 29 days before it.
        for (back in 22..29) http.logFood(back, kitchen.chicken.id)
        // Twice on a day is one day, the day before the 30 does not count, and a typed "Beef" is no food: 7 days.
        for (back in 0..6) http.logFood(back, kitchen.beef.id)
        http.logFood(3, kitchen.beef.id)
        http.logFood(30, kitchen.beef.id)
        http.post("/api/diary/typed") { setBody(LogTypedInput(day(10), "10:00", TypedEntry("Beef", 300.0))) }
        // Often, but on offer nowhere.
        for (back in 0..9) http.logFood(back, kitchen.lentils.id)

        val suggested = http.list().stockUp.single()
        assertEquals(listOf(kitchen.chicken.id, "Chicken", 8, 30), listOf(suggested.ingredientId, suggested.name, suggested.days, suggested.ofDays))
        assertEquals("30% korting" to Store.AH, suggested.offer.deal to suggested.offer.store)

        // An eighth day makes the beef one, and the most days come first.
        http.logFood(7, kitchen.beef.id)
        http.logFood(8, kitchen.beef.id)
        assertEquals(listOf("Beef" to 9, "Chicken" to 8), http.list().stockUp.map { it.name to it.days })
    }

    @Test
    fun aFoodLoggedThroughAComboIsCountedAndTheIngredientsOfALoggedRecipeAreNot() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val kitchen = http.pickKitchen()
        val lunch = answer(
            http.post("/api/combos") { setBody(ComboInput("Lunch", listOf(MealFoodInput(kitchen.chicken.id, 150.0, "g")))) },
            HttpStatusCode.Created,
        ).body<Combo>()
        val stew = http.newRecipe("Stew", 2, "400 | g | Beef")
        for (back in 0..7) {
            answer(http.post("/api/diary/combos") { setBody(LogComboInput(day(back), "12:00", lunch.id)) }, HttpStatusCode.Created)
            answer(http.post("/api/diary/recipes") { setBody(LogRecipeInput(day(back), "19:00", stew.id)) }, HttpStatusCode.Created)
        }

        assertEquals(listOf(kitchen.chicken.id to 8), http.list().stockUp.map { it.ingredientId to it.days })
    }

    @Test
    fun aSuggestionPutOnTheListIsARowWithItsOfferAndNoLongerSuggested() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val kitchen = http.pickKitchen()
        for (back in 0..7) http.logFood(back, kitchen.chicken.id)
        assertEquals(listOf("Chicken"), http.list().stockUp.map { it.name })

        val put = http.putOnList(kitchen.chicken.id)
        assertEquals(emptyList(), put.stockUp)
        // An own item of its name, under the store of its offer.
        val ah = put.groups.single()
        val row = ah.rows.single()
        assertEquals(listOf(Store.AH, "Chicken", "30% korting"), listOf(ah.store, row.name, row.offer?.deal))
        assertTrue(row.key.startsWith("x:"), row.key)

        // Sent again, it is on the list once.
        assertEquals(put, http.putOnList(kitchen.chicken.id))
        assertEquals(put, http.list())
        // Ticked off as bought, it is on this week's list still, and not suggested.
        assertEquals(emptyList(), http.tick(row.key).stockUp)
    }

    @Test
    fun aDismissedSuggestionStaysAwayThatWeekAndReturnsTheNext() = testApplication {
        val db = Database(pickServer())
        db.offerQueries.insertOffer("AH", "AH Chicken 1 kg", "25% korting", 7.5, 10.0, "1 kg", null, nextWeek, "2026-11-29", null, null)
        val http = pickClient("alice")
        val kitchen = http.pickKitchen()
        for (back in 0..7) http.logFood(back, kitchen.chicken.id)
        assertEquals(listOf("Chicken" to "30% korting"), http.list().stockUp.map { it.name to it.offer.deal })

        assertEquals(emptyList(), http.dismiss(kitchen.chicken.id).stockUp)
        assertEquals(emptyList(), http.list().stockUp)
        assertEquals(emptyList(), http.dismiss(kitchen.chicken.id).stockUp, "dismissed twice is as once")
        // Dismissed, it is not put on the list.
        answer(http.put("/api/shopping/$PICK_WEEK/stock-up/${kitchen.chicken.id}"), HttpStatusCode.Conflict)
        assertEquals(emptyList(), http.list().groups)

        // The next week it is back, with that week's offer.
        assertEquals(listOf("Chicken" to "25% korting"), http.list(nextWeek).stockUp.map { it.name to it.offer.deal })
    }

    @Test
    fun anOfferAtAStoreTheAccountDoesNotShopAtSuggestsNothing() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val kitchen = http.pickKitchen()
        for (back in 0..7) http.logFood(back, kitchen.beef.id)
        assertEquals(listOf("Beef" to Store.JUMBO), http.list().stockUp.map { it.name to it.offer.store })

        http.put("/api/shops") { setBody("""{"stores":["AH"]}""") }
        assertEquals(emptyList(), http.list().stockUp)
        // Nor can it be put on the list.
        answer(http.put("/api/shopping/$PICK_WEEK/stock-up/${kitchen.beef.id}"), HttpStatusCode.Conflict)
    }

    @Test
    fun whatIsOnTheListAlreadyIsNotSuggested() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val kitchen = http.pickKitchen()
        for (back in 0..7) {
            http.logFood(back, kitchen.chicken.id)
            http.logFood(back, kitchen.beef.id)
        }
        assertEquals(listOf("Beef", "Chicken"), http.list().stockUp.map { it.name })

        // The beef as what a pick needs; the chicken as an own item typed by hand, in another case.
        http.pick(http.newRecipe("Stew", 2, "400 | g | Beef").id, 2)
        answer(http.post("/api/shopping/$PICK_WEEK/extras") { setBody(ShoppingExtraInput("chicken")) }, HttpStatusCode.Created)
        assertEquals(emptyList(), http.list().stockUp)
        // Putting either on the list changes nothing.
        val list = http.list()
        assertEquals(list, http.putOnList(kitchen.beef.id))
        assertEquals(list, http.putOnList(kitchen.chicken.id))
    }

    @Test
    fun anIngredientNotTheAccountsIsNotFoundAndABadIdOrWeekIsRefused() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val kitchen = http.pickKitchen()
        answer(http.put("/api/shopping/$PICK_WEEK/stock-up/999999"), HttpStatusCode.NotFound)
        answer(http.delete("/api/shopping/$PICK_WEEK/stock-up/999999"), HttpStatusCode.NotFound)
        answer(http.put("/api/shopping/$PICK_WEEK/stock-up/chicken"), HttpStatusCode.BadRequest)
        answer(http.delete("/api/shopping/2026-11-17/stock-up/${kitchen.chicken.id}"), HttpStatusCode.BadRequest)
        // Not eaten often: nothing to put on the list.
        answer(http.put("/api/shopping/$PICK_WEEK/stock-up/${kitchen.chicken.id}"), HttpStatusCode.Conflict)
        assertEquals(WeekShopping(PICK_WEEK, emptyList()), http.list())
    }

    /** The date [back] days before today. */
    private fun day(back: Int): String = today.minusDays(back.toLong()).toString()

    /** Logs 100 g of ingredient [id] at noon [back] days before today. */
    private suspend fun HttpClient.logFood(back: Int, id: Long) {
        answer(post("/api/diary/foods") { setBody(LogFoodsInput(day(back), "12:00", listOf(MealFoodInput(id, 100.0, "g")))) }, HttpStatusCode.Created)
    }
}

/** Puts the suggestion to stock up on ingredient [id] on the list of the picks of [week]; the list as it is then. */
internal suspend fun HttpClient.putOnList(id: Long, week: String = PICK_WEEK): WeekShopping =
    answer(put("/api/shopping/$week/stock-up/$id"), HttpStatusCode.OK).body()

/** Dismisses the suggestion to stock up on ingredient [id] for [week]; the list as it is then. */
internal suspend fun HttpClient.dismiss(id: Long, week: String = PICK_WEEK): WeekShopping =
    answer(delete("/api/shopping/$week/stock-up/$id"), HttpStatusCode.OK).body()
