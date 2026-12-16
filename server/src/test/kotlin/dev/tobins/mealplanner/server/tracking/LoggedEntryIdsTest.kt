package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.api.Combo
import dev.tobins.mealplanner.api.ComboInput
import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.LogComboInput
import dev.tobins.mealplanner.api.LogFoodsInput
import dev.tobins.mealplanner.api.LogPickInput
import dev.tobins.mealplanner.api.LogRecipeInput
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.server.recipes.answer
import dev.tobins.mealplanner.server.recipes.newRecipe
import dev.tobins.mealplanner.server.recipes.pick
import dev.tobins.mealplanner.server.recipes.pickClient
import dev.tobins.mealplanner.server.recipes.pickKitchen
import dev.tobins.mealplanner.server.recipes.pickServer
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * What the routes that log answer beside the day (Log food's "Undo", issue 575): the ids of exactly the entries that call
 * inserted, also when the day has entries at the same time already, and never an id of another account.
 */
class LoggedEntryIdsTest {
    private val date = "2026-11-18"

    private fun DiaryDay.ids() = (untimed + groups.flatMap { it.entries }).map { it.id }.sorted()

    private suspend fun HttpClient.foods(time: String, vararg foods: MealFoodInput) =
        answer(post("/api/diary/foods") { setBody(LogFoodsInput(date, time, foods.toList())) }, HttpStatusCode.Created).body<DiaryDay>()

    @Test
    fun eachRouteAnswersExactlyTheIdsItAddedEvenWhenTheDayHasEntriesAtThatTimeAlready() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val k = http.pickKitchen()
        val stew = http.newRecipe("Stew", 2, "400 | g | Beef\n200 | g | Lentils")
        val pick = http.pick(stew.id, 2).picks.single()
        val combo = answer(http.post("/api/combos") { setBody(ComboInput("Mix", listOf(MealFoodInput(k.beef.id, 100.0, "g"), MealFoodInput(k.lentils.id, 50.0, "g")))) }, HttpStatusCode.Created).body<Combo>()

        val first = http.foods("12:00", MealFoodInput(k.beef.id, 100.0, "g"))
        assertEquals(first.ids(), first.addedEntryIds)

        // Each of the others at the same time as what is there: the answer names its own entries and none of the earlier ones.
        var before = first.ids()
        val answers = listOf(
            http.foods("12:00", MealFoodInput(k.beef.id, 10.0, "g"), MealFoodInput(k.lentils.id, 20.0, "g"), MealFoodInput(k.lettuce.id, 30.0, "g")),
            answer(http.post("/api/diary/combos") { setBody(LogComboInput(date, "12:00", combo.id)) }, HttpStatusCode.Created).body<DiaryDay>(),
            answer(http.post("/api/diary/recipes") { setBody(LogRecipeInput(date, "12:00", stew.id)) }, HttpStatusCode.Created).body<DiaryDay>(),
            answer(http.post("/api/diary/picks") { setBody(LogPickInput(date, "12:00", pick.id)) }, HttpStatusCode.Created).body<DiaryDay>(),
        )
        for ((answerOf, count) in answers.zip(listOf(3, 2, 1, 1))) {
            assertEquals(count, answerOf.addedEntryIds.size)
            assertEquals(answerOf.ids() - before.toSet(), answerOf.addedEntryIds.sorted(), "what the call added, not what was there")
            assertTrue(answerOf.addedEntryIds.none { it in before })
            before = answerOf.ids()
        }
        assertEquals(emptyList(), http.get("/api/diary/$date").body<DiaryDay>().addedEntryIds, "a day asked for names nothing as added")
    }

    @Test
    fun anotherAccountsLogAnswersNoneOfTheFirstAccountsIds() = testApplication {
        pickServer()
        val alice = pickClient("alice")
        val bob = pickClient("bob")
        val a = alice.pickKitchen()
        val b = bob.pickKitchen()

        val mine = alice.foods("12:00", MealFoodInput(a.beef.id, 100.0, "g"), MealFoodInput(a.lentils.id, 50.0, "g"))
        val theirs = bob.foods("12:00", MealFoodInput(b.beef.id, 100.0, "g"))

        assertEquals(2, mine.addedEntryIds.size)
        assertEquals(1, theirs.addedEntryIds.size)
        assertTrue(theirs.addedEntryIds.none { it in mine.addedEntryIds })
        assertEquals(theirs.ids(), theirs.addedEntryIds, "bob's day holds his entry alone")
    }
}
