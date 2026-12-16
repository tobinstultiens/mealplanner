package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.DiaryEntry
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.LogPickInput
import dev.tobins.mealplanner.api.LogRecipeInput
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.api.RecipeLineInput
import dev.tobins.mealplanner.api.WeekPicks
import dev.tobins.mealplanner.server.recipes.PICK_WEEK
import dev.tobins.mealplanner.server.recipes.answer
import dev.tobins.mealplanner.server.recipes.newRecipe
import dev.tobins.mealplanner.server.recipes.pick
import dev.tobins.mealplanner.server.recipes.pickClient
import dev.tobins.mealplanner.server.recipes.pickKitchen
import dev.tobins.mealplanner.server.recipes.pickServer
import dev.tobins.mealplanner.server.recipes.rounded
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A serving of a recipe logged as eaten (issue 471), of a pick of the week or not: one entry in a group that carries the
 * recipe's title, counting the five numbers of a serving, and a pick with a serving fewer still to eat.
 */
class EatenServingsTest {
    private val date = "2026-11-18"

    private suspend fun HttpClient.picks(): WeekPicks = get("/api/picks/$PICK_WEEK").body()

    private fun numbers(entry: DiaryEntry) = listOf(entry.kcal, entry.proteinG, entry.carbsG, entry.fatG, entry.fibreG).map(::rounded)

    @Test
    fun aPickEatenIsAnEntryOfTheDiaryWithItsFiveNumbersAndIsNoLongerToEat() = testApplication {
        pickServer()
        val http = pickClient("alice")
        http.pickKitchen()
        // 200 g of beef and 100 g of lentils a serving: 420 kcal, 49 g protein, 17 g carbs, 8 g fat and 9 g fibre.
        val stew = http.newRecipe("Stew", 2, "400 | g | Beef\n200 | g | Lentils")
        val pick = http.pick(stew.id, 1).picks.single()

        val day = answer(http.post("/api/diary/picks") { setBody(LogPickInput(date, "19:30", pick.id)) }, HttpStatusCode.Created).body<DiaryDay>()

        val group = day.groups.single()
        assertEquals(Triple("Stew", "19:30", listOf("1 serving Stew")), Triple(group.name, group.time, group.entries.map { it.description }))
        val entry = group.entries.single()
        assertEquals(listOf(420.0, 49.0, 17.0, 8.0, 9.0), numbers(entry))
        assertEquals(listOf(420.0, 49.0, 17.0, 8.0, 9.0), day.eaten.let { listOf(it.kcal, it.proteinG, it.carbsG, it.fatG, it.fibreG) }.map(::rounded))
        assertEquals(day.copy(addedEntryIds = emptyList()), http.get("/api/diary/$date").body<DiaryDay>())
        assertEquals(listOf(1, 1, 0), http.picks().picks.single().let { listOf(it.servings, it.servingsEaten, it.servingsLeft) })

        // Its one serving is eaten: there is none left to log, until the entry is removed from the diary.
        answer(http.post("/api/diary/picks") { setBody(LogPickInput(date, "20:00", pick.id)) }, HttpStatusCode.Conflict)
        assertEquals(day.copy(addedEntryIds = emptyList()), http.get("/api/diary/$date").body<DiaryDay>())
        answer(http.delete("/api/diary/entries/${entry.id}"), HttpStatusCode.OK)
        assertEquals(listOf(1, 0, 1), http.picks().picks.single().let { listOf(it.servings, it.servingsEaten, it.servingsLeft) })
    }

    @Test
    fun aRecipeIsLoggedEatenWithoutAPickAndThePicksStayAsTheyWere() = testApplication {
        pickServer()
        val http = pickClient("alice")
        http.pickKitchen()
        val stew = http.newRecipe("Stew", 2, "400 | g | Beef\n200 | g | Lentils")
        val picks = http.pick(stew.id, 2)

        val day = answer(http.post("/api/diary/recipes") { setBody(LogRecipeInput(date, "13:00", stew.id)) }, HttpStatusCode.Created).body<DiaryDay>()

        assertEquals(listOf(420.0, 49.0, 17.0, 8.0, 9.0), numbers(day.groups.single().entries.single()))
        assertEquals("Stew", day.groups.single().name)
        assertEquals(picks, http.picks())
        // Without a time it is logged at the time it is logged.
        val later = answer(http.post("/api/diary/recipes") { setBody(LogRecipeInput(date, recipeId = stew.id)) }, HttpStatusCode.Created).body<DiaryDay>()
        assertEquals(2, later.groups.size)
        assertTrue(later.groups.all { Regex("\\d\\d:\\d\\d").matches(it.time) }, "${later.groups}")
    }

    @Test
    fun aServingCountsWhatItsLinesKnowAndARecipeWithoutAmountsNothing() = testApplication {
        pickServer()
        val http = pickClient("alice")
        http.pickKitchen()
        http.post("/api/ingredients") { setBody(IngredientInput("Spice paste")) }
        // 200 g of beef a serving, and a paste without nutrition that the serving cannot count.
        val curry = http.newRecipe("Curry", 2, "400 | g | Beef\n100 | g | Spice paste")
        val toast = answer(
            http.post("/api/recipes") { setBody(RecipeInput("Toast", 1, lines = listOf(RecipeLineInput(text = "bread")))) },
            HttpStatusCode.Created,
        ).body<RecipeDetail>().summary

        val serving = http.pick(curry.id, 1).picks.single().recipe
        assertEquals(false to 300.0, serving.nutritionComplete to rounded(serving.kcal))
        val day = answer(http.post("/api/diary/recipes") { setBody(LogRecipeInput(date, "19:00", curry.id)) }, HttpStatusCode.Created).body<DiaryDay>()
        assertEquals(listOf(300.0, 40.0, 0.0, 8.0, 2.0), numbers(day.groups.single().entries.single()))

        // Nothing in the toast has an amount: its numbers are not known, and add nothing to the day.
        val withToast = answer(http.post("/api/diary/recipes") { setBody(LogRecipeInput(date, "08:00", toast.id)) }, HttpStatusCode.Created).body<DiaryDay>()
        assertEquals(listOf<Double?>(null, null, null, null, null), numbers(withToast.groups.first().entries.single()))
        assertEquals(day.eaten, withToast.eaten)
    }

    @Test
    fun whatCannotBeLoggedLogsNothing() = testApplication {
        val driver = pickServer()
        val http = pickClient("alice")
        http.pickKitchen()
        val stew = http.newRecipe("Stew", 2, "400 | g | Beef")
        val pick = http.pick(stew.id, 2).picks.single()
        val bread = http.newRecipe("Bread", 1, "500 | g | Lentils")
        driver.execute(null, "UPDATE recipe SET servings = NULL WHERE id = ${bread.id}", 0)

        answer(http.post("/api/diary/picks") { setBody(LogPickInput(date, "19:00", 999999)) }, HttpStatusCode.NotFound)
        answer(http.post("/api/diary/recipes") { setBody(LogRecipeInput(date, "19:00", 999999)) }, HttpStatusCode.NotFound)
        answer(http.post("/api/diary/recipes") { setBody(LogRecipeInput(date, "19:00", bread.id)) }, HttpStatusCode.Conflict)
        answer(http.post("/api/diary/picks") { setBody(LogPickInput("18 November", "19:00", pick.id)) }, HttpStatusCode.BadRequest)
        answer(http.post("/api/diary/picks") { setBody(LogPickInput(date, "7 pm", pick.id)) }, HttpStatusCode.BadRequest)

        assertEquals(emptyList(), http.get("/api/diary/$date").body<DiaryDay>().groups)
        assertEquals(0, http.picks().picks.single().servingsEaten)
    }

    @Test
    fun whatWasEatenOfAPickStaysInTheDiaryWhenThePickGoes() = testApplication {
        pickServer()
        val http = pickClient("alice")
        http.pickKitchen()
        val stew = http.newRecipe("Stew", 2, "400 | g | Beef")
        val pick = http.pick(stew.id, 2).picks.single()
        val day = answer(http.post("/api/diary/picks") { setBody(LogPickInput(date, "19:00", pick.id)) }, HttpStatusCode.Created).body<DiaryDay>()

        answer(http.delete("/api/picks/$PICK_WEEK/${stew.id}"), HttpStatusCode.OK)
        assertEquals(day.copy(addedEntryIds = emptyList()), http.get("/api/diary/$date").body<DiaryDay>())
        answer(http.delete("/api/recipes/${stew.id}"), HttpStatusCode.NoContent)
        assertEquals(day.copy(addedEntryIds = emptyList()), http.get("/api/diary/$date").body<DiaryDay>())

        // Picked again, the new pick has every serving still to eat: the entry was the old pick's.
        val again = http.newRecipe("Stew", 2, "400 | g | Beef")
        assertEquals(listOf(0, 2), http.pick(again.id, 2).picks.single().let { listOf(it.servingsEaten, it.servingsLeft) })
    }
}
