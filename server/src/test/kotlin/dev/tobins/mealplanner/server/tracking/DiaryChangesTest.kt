package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.api.DiaryCopied
import dev.tobins.mealplanner.api.DiaryCopyInput
import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.DiaryEntry
import dev.tobins.mealplanner.api.DiaryRemoveInput
import dev.tobins.mealplanner.api.DiaryRemoved
import dev.tobins.mealplanner.api.DiaryRestoreInput
import dev.tobins.mealplanner.api.EntryPlaceInput
import dev.tobins.mealplanner.api.LogFoodsInput
import dev.tobins.mealplanner.api.LogPickInput
import dev.tobins.mealplanner.api.LogUsualInput
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.UsualLogged
import dev.tobins.mealplanner.api.WeekPicks
import dev.tobins.mealplanner.server.recipes.PICK_WEEK
import dev.tobins.mealplanner.server.recipes.PickKitchen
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
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * An entry or a meal of the diary changed as a whole (issue 524): copied to a day and a time, an entry moved there,
 * removed with what it was and put back so, each undone by another of these; another account's is not there.
 */
class DiaryChangesTest {
    private val wednesday = "2026-11-18"
    private val thursday = "2026-11-19"

    private suspend fun HttpClient.day(date: String): DiaryDay = get("/api/diary/$date").body()

    /** Beef 200 g and lentils 100 g at 12:30 on Wednesday, as one meal; the day. */
    private suspend fun HttpClient.lunch(k: PickKitchen, name: String? = null): DiaryDay {
        val foods = listOf(MealFoodInput(k.beef.id, 200.0, "g"), MealFoodInput(k.lentils.id, 100.0, "g"))
        return if (name == null) {
            answer(post("/api/diary/foods") { setBody(LogFoodsInput(wednesday, "12:30", foods)) }, HttpStatusCode.Created).body()
        } else {
            answer(post("/api/diary/usual") { setBody(LogUsualInput(wednesday, "12:30", name, foods)) }, HttpStatusCode.Created).body<UsualLogged>().day
        }
    }

    private suspend fun HttpClient.copyGroup(id: Long, date: String, time: String) =
        post("/api/diary/groups/$id/copy") { setBody(DiaryCopyInput(date, time)) }

    private suspend fun HttpClient.remove(date: String, ids: List<Long>): DiaryRemoved =
        answer(post("/api/diary/remove") { setBody(DiaryRemoveInput(date, ids)) }, HttpStatusCode.OK).body()

    /** What an entry is, apart from its id: its day, time, food, amount, unit and numbers. */
    private fun DiaryEntry.what() = listOf(date, time, description, food?.ingredientId, food?.name, food?.amount, food?.unit, kcal, proteinG, carbsG, fatG, fibreG)

    @Test
    fun aMealCopiedToAnotherDayHasTheSameFoodsAmountsAndTimeAndUndoingItLeavesNoEntry() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val k = http.pickKitchen()
        val meal = http.lunch(k, name = "Beef bowl").groups.single()

        val copied = answer(http.copyGroup(meal.id, thursday, meal.time), HttpStatusCode.Created).body<DiaryCopied>()

        assertEquals(thursday, copied.day.date)
        val copy = copied.day.groups.single()
        assertEquals("Beef bowl", copy.name, "the copy carries the meal's name")
        assertEquals("12:30", copy.time)
        assertEquals(meal.entries.map { it.what().drop(1) }, copy.entries.map { it.what().drop(1) }, "the same foods, amounts, time and numbers")
        assertEquals(copy.entries.map { it.id }, copied.entryIds)
        assertEquals(copied.day, http.day(thursday))
        assertEquals(meal, http.day(wednesday).groups.single(), "the meal itself stays as it was")

        // Undo: the ids the copy answered are removed, and Thursday is empty again; a second Undo answers cleanly.
        val undone = http.remove(thursday, copied.entryIds)
        assertEquals(emptyList(), undone.day.groups)
        assertEquals(copied.entryIds, undone.removed.map { it.id })
        assertEquals(emptyList(), http.day(thursday).groups)
        val again = http.remove(thursday, copied.entryIds)
        assertEquals(emptyList(), again.removed)
        assertEquals(meal, http.day(wednesday).groups.single())
    }

    @Test
    fun aMealLoggedAgainIsASecondMealOfTheDayAtTheTimeAsked() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val k = http.pickKitchen()
        val meal = http.lunch(k).groups.single()

        val copied = answer(http.copyGroup(meal.id, wednesday, "16:00"), HttpStatusCode.Created).body<DiaryCopied>()

        assertEquals(listOf("12:30", "16:00"), copied.day.groups.map { it.time })
        assertEquals(meal.entries.map { it.what().drop(2) }, copied.day.groups[1].entries.map { it.what().drop(2) })
        assertEquals(2 * meal.entries.sumOf { it.kcal!! }, copied.day.eaten.kcal, 0.001)
    }

    @Test
    fun aServingOfAPickIsCopiedAsAServingOfItsRecipeOfNoPick() = testApplication {
        pickServer()
        val http = pickClient("alice")
        http.pickKitchen()
        val stew = http.newRecipe("Stew", 2, "400 | g | Beef\n200 | g | Lentils")
        val pick = http.pick(stew.id, 1).picks.single()
        val day = answer(http.post("/api/diary/picks") { setBody(LogPickInput(wednesday, "19:30", pick.id)) }, HttpStatusCode.Created).body<DiaryDay>()
        val serving = day.groups.single()

        val copied = answer(http.post("/api/diary/entries/${serving.entries.single().id}/copy") { setBody(DiaryCopyInput(thursday, "19:30")) }, HttpStatusCode.Created)
            .body<DiaryCopied>()

        assertEquals("Stew", copied.day.groups.single().name, "alone in its group, the copy carries the recipe's title")
        val picks = http.get("/api/picks/$PICK_WEEK").body<WeekPicks>().picks.single()
        assertEquals(1 to 0, picks.servingsEaten to picks.servingsLeft, "the pick counts the serving it was logged with, not the copy")
    }

    @Test
    fun aMealRemovedComesBackAsItWasWithItsIdsAndAsecondUndoChangesNothing() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val k = http.pickKitchen()
        val before = http.lunch(k, name = "Beef bowl")
        val meal = before.groups.single()

        val removed = http.remove(wednesday, meal.entries.map { it.id })
        assertEquals(emptyList(), removed.day.groups)
        assertEquals(listOf("Beef bowl", "Beef bowl"), removed.removed.map { it.groupName })

        val back = answer(http.post("/api/diary/restore") { setBody(DiaryRestoreInput(wednesday, removed.removed)) }, HttpStatusCode.OK).body<DiaryCopied>()
        assertEquals(before, back.day, "the day is as it was: the same ids, group, name, time and numbers")
        assertEquals(meal.entries.map { it.id }, back.entryIds)

        val twice = answer(http.post("/api/diary/restore") { setBody(DiaryRestoreInput(wednesday, removed.removed)) }, HttpStatusCode.OK).body<DiaryCopied>()
        assertEquals(before, twice.day, "a second Undo puts nothing back twice")
    }

    @Test
    fun anEntryOfAMealRemovedComesBackInThatMeal() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val k = http.pickKitchen()
        val before = http.lunch(k)
        val lentils = before.groups.single().entries[1]

        val removed = http.remove(wednesday, listOf(lentils.id))
        assertEquals(1, removed.day.groups.single().entries.size)
        val back = answer(http.post("/api/diary/restore") { setBody(DiaryRestoreInput(wednesday, removed.removed)) }, HttpStatusCode.OK).body<DiaryCopied>()

        assertEquals(before, back.day)
    }

    @Test
    fun anEntryMovedToAnotherDayGoesAloneAndUndoPutsItBackInItsMeal() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val k = http.pickKitchen()
        val before = http.lunch(k)
        val meal = before.groups.single()
        val lentils = meal.entries[1]

        val moved = answer(http.put("/api/diary/entries/${lentils.id}/place") { setBody(EntryPlaceInput(thursday, "08:00")) }, HttpStatusCode.OK).body<DiaryDay>()
        assertEquals(thursday, moved.date)
        assertEquals(listOf(lentils.id), moved.groups.single().entries.map { it.id })
        assertEquals("08:00", moved.groups.single().time)
        assertEquals(listOf(meal.entries[0].id), http.day(wednesday).groups.single().entries.map { it.id })

        val undone = answer(http.put("/api/diary/entries/${lentils.id}/place") { setBody(EntryPlaceInput(wednesday, "12:30", meal.id)) }, HttpStatusCode.OK)
            .body<DiaryDay>()
        assertEquals(before, undone, "back in its meal, as it was")
        assertEquals(emptyList(), http.day(thursday).groups)
    }

    @Test
    fun anEntryAloneInItsGroupMovesWithItAndUndoBringsItBack() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val k = http.pickKitchen()
        val before = answer(http.post("/api/diary/usual") { setBody(LogUsualInput(wednesday, "10:00", "Snack", listOf(MealFoodInput(k.lettuce.id, 50.0, "g")))) }, HttpStatusCode.Created)
            .body<UsualLogged>().day
        val group = before.groups.single()
        val entry = group.entries.single()

        val moved = answer(http.put("/api/diary/entries/${entry.id}/place") { setBody(EntryPlaceInput(thursday, "11:00")) }, HttpStatusCode.OK).body<DiaryDay>()
        assertEquals(group.id to "Snack", moved.groups.single().let { it.id to it.name }, "alone, its group goes with it")

        val undone = answer(http.put("/api/diary/entries/${entry.id}/place") { setBody(EntryPlaceInput(wednesday, "10:00", group.id)) }, HttpStatusCode.OK)
            .body<DiaryDay>()
        assertEquals(before, undone)
    }

    @Test
    fun anEntryCopiedToADayAndTimeIsAFoodOfItsOwnThere() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val k = http.pickKitchen()
        val meal = http.lunch(k, name = "Beef bowl").groups.single()
        val beef = meal.entries[0]

        val copied = answer(http.post("/api/diary/entries/${beef.id}/copy") { setBody(DiaryCopyInput(thursday, "18:00")) }, HttpStatusCode.Created).body<DiaryCopied>()

        val copy = copied.day.groups.single()
        assertNull(copy.name, "one food of a meal is not the meal")
        assertEquals(listOf(thursday, "18:00") + beef.what().drop(2), copy.entries.single().what())
        assertEquals(meal, http.day(wednesday).groups.single())
    }

    @Test
    fun anotherAccountsMealOrEntryCanBeNeitherCopiedMovedRemovedNorBroughtBack() = testApplication {
        pickServer()
        val alice = pickClient("alice")
        val bob = pickClient("bob")
        val k = alice.pickKitchen()
        bob.pickKitchen()
        val before = alice.lunch(k)
        val meal = before.groups.single()
        val beef = meal.entries[0]

        answer(bob.copyGroup(meal.id, thursday, "12:30"), HttpStatusCode.NotFound)
        answer(bob.post("/api/diary/entries/${beef.id}/copy") { setBody(DiaryCopyInput(thursday, "12:30")) }, HttpStatusCode.NotFound)
        answer(bob.put("/api/diary/entries/${beef.id}/place") { setBody(EntryPlaceInput(thursday, "12:30")) }, HttpStatusCode.NotFound)
        assertEquals(emptyList(), bob.remove(wednesday, listOf(beef.id)).removed, "not bob's to remove")

        // Alice removes her meal and puts it back; bob cannot bring her entries back as his, nor the meal she has again.
        val removed = alice.remove(wednesday, meal.entries.map { it.id })
        alice.post("/api/diary/restore") { setBody(DiaryRestoreInput(wednesday, removed.removed)) }
        answer(bob.post("/api/diary/restore") { setBody(DiaryRestoreInput(wednesday, removed.removed)) }, HttpStatusCode.NotFound)

        assertEquals(emptyList(), bob.day(wednesday).groups)
        assertEquals(emptyList(), bob.day(thursday).groups)
        assertEquals(before, alice.day(wednesday))
        assertEquals(emptyList(), alice.day(thursday).groups)
    }

    @Test
    fun aRestoredEntryWhoseFoodIsAnotherAccountsKeepsNoFood() = testApplication {
        pickServer()
        val alice = pickClient("alice")
        val bob = pickClient("bob")
        val k = alice.pickKitchen()
        val bobs = bob.pickKitchen()
        val beef = alice.lunch(k).groups.single().entries[0]
        val removed = alice.remove(wednesday, listOf(beef.id)).removed.single()

        // A removal sent back with bob's food in it: the entry is alice's again, without a food that is not hers.
        val back = answer(alice.post("/api/diary/restore") { setBody(DiaryRestoreInput(wednesday, listOf(removed.copy(ingredientId = bobs.beef.id)))) }, HttpStatusCode.OK)
            .body<DiaryCopied>()
        val entry = back.day.groups.single().entries.first { it.id == beef.id }
        assertNull(entry.food?.ingredientId)
        assertTrue(entry.food?.name == beef.food?.name)
    }
}
