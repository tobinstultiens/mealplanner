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
import dev.tobins.mealplanner.api.LogTypedInput
import dev.tobins.mealplanner.api.LogUsualInput
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.TypedEntry
import dev.tobins.mealplanner.api.UsualLogged
import dev.tobins.mealplanner.api.WeekPicks
import dev.tobins.mealplanner.server.ConflictException
import dev.tobins.mealplanner.server.NotFoundException
import dev.tobins.mealplanner.server.UserScope
import dev.tobins.mealplanner.server.accounts.AccountStore
import dev.tobins.mealplanner.server.accounts.Identity
import dev.tobins.mealplanner.server.accounts.Logins
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.ingredients.FoodStore
import dev.tobins.mealplanner.server.ingredients.NevoFoods
import dev.tobins.mealplanner.server.openDatabase
import dev.tobins.mealplanner.server.prices.PriceScope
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
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import java.time.Duration
import java.time.Instant
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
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

    private suspend fun HttpClient.restore(key: String?) = post("/api/diary/restore") { setBody(DiaryRestoreInput(key!!)) }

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
        assertEquals(copied.entryIds, undone.entryIds)
        assertEquals(emptyList(), http.day(thursday).groups)
        val again = http.remove(thursday, copied.entryIds)
        assertEquals(emptyList(), again.entryIds)
        assertNull(again.undoKey, "nothing removed, nothing to bring back")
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
        assertEquals(meal.entries.map { it.id }, removed.entryIds)

        val back = answer(http.restore(removed.undoKey), HttpStatusCode.OK).body<DiaryDay>()
        assertEquals(before, back, "the day is as it was: the same ids, group, name, time and numbers")

        answer(http.restore(removed.undoKey), HttpStatusCode.NotFound)
        assertEquals(before, http.day(wednesday), "a key works once: a second Undo puts nothing back twice")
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
        val back = answer(http.restore(removed.undoKey), HttpStatusCode.OK).body<DiaryDay>()

        assertEquals(before.copy(addedEntryIds = emptyList()), back)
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
        assertEquals(before.copy(addedEntryIds = emptyList()), undone, "back in its meal, as it was")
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
        assertEquals(emptyList(), bob.remove(wednesday, listOf(beef.id)).entryIds, "not bob's to remove")

        // Alice removes her meal; her key brings nothing back for bob, and still brings it back for her.
        val removed = alice.remove(wednesday, meal.entries.map { it.id })
        answer(bob.restore(removed.undoKey), HttpStatusCode.NotFound)
        assertEquals(emptyList(), bob.day(wednesday).groups)
        answer(alice.restore(removed.undoKey), HttpStatusCode.OK)

        assertEquals(emptyList(), bob.day(wednesday).groups)
        assertEquals(emptyList(), bob.day(thursday).groups)
        assertEquals(before.copy(addedEntryIds = emptyList()), alice.day(wednesday))
        assertEquals(emptyList(), alice.day(thursday).groups)
    }

    @Test
    fun aRestoreThatNamesTheEntriesItselfIsRefusedAndWritesNothingAndFoodCanStillBeLogged() = testApplication {
        pickServer()
        val alice = pickClient("alice")
        val bob = pickClient("bob")
        val k = alice.pickKitchen()
        val bobsKitchen = bob.pickKitchen()
        val beef = alice.lunch(k).groups.single().entries[0]
        val removed = alice.remove(wednesday, listOf(beef.id))

        // The shape of before: the entries with ids the client chose, the largest one too, and a group id of its own.
        for (id in listOf(Long.MAX_VALUE, beef.id, beef.id + 1000)) {
            val body = """{"date":"$wednesday","entries":[{"id":$id,"date":"$wednesday","time":"12:30","groupId":$id,"description":"Beef","kcal":100.0}]}"""
            val answer = alice.post("/api/diary/restore") { contentType(ContentType.Application.Json); setBody(body) }
            assertEquals(HttpStatusCode.BadRequest, answer.status, "id $id")
        }
        answer(alice.restore("not-a-key-the-server-made"), HttpStatusCode.NotFound)
        val withKey = """{"key":"${removed.undoKey}","entries":[{"id":${Long.MAX_VALUE},"date":"$wednesday","description":"Beef"}]}"""
        val bobs = bob.post("/api/diary/restore") { contentType(ContentType.Application.Json); setBody(withKey) }
        assertTrue(bobs.status.value in 400..499, "alice's key with entries of bob's own choosing: ${bobs.status}")

        assertEquals(1, alice.day(wednesday).groups.single().entries.size, "nothing was written")
        // Both accounts log on: the ids' counter was not pushed.
        assertEquals(3, alice.lunch(k).groups.sumOf { it.entries.size }, "the lentils left, and beef and lentils logged again")
        val bobsDay = answer(bob.post("/api/diary/foods") { setBody(LogFoodsInput(wednesday, "13:00", listOf(MealFoodInput(bobsKitchen.beef.id, 100.0, "g")))) }, HttpStatusCode.Created)
            .body<DiaryDay>()
        assertEquals(1, bobsDay.groups.single().entries.size)
        assertTrue(bobsDay.groups.single().entries.single().id < Long.MAX_VALUE / 2)
        // And alice's own key still brings her beef back, once.
        answer(alice.restore(removed.undoKey), HttpStatusCode.OK)
        assertTrue(alice.day(wednesday).groups.flatMap { it.entries }.any { it.id == beef.id })
    }

    @Test
    fun aRemovalIsBroughtBackOnlyWithinTheWindow() {
        var now = Instant.parse("2026-11-18T12:00:00Z")
        val alice = scope(RemovedEntries(Duration.ofMinutes(5)) { now })
        val log = { time: String -> alice.tracking.foodLog.logTyped(LogTypedInput(wednesday, time, TypedEntry("Yoghurt", 150.0))).groups.single { it.time == time }.entries.single().id }
        val first = log("08:00")
        val second = log("09:00")

        val early = alice.tracking.changes.remove(DiaryRemoveInput(wednesday, listOf(first))).undoKey!!
        now += Duration.ofMinutes(4)
        val late = alice.tracking.changes.remove(DiaryRemoveInput(wednesday, listOf(second))).undoKey!!
        assertEquals(listOf(first), alice.tracking.changes.restore(DiaryRestoreInput(early)).groups.flatMap { g -> g.entries.map { it.id } }, "four minutes on")
        now += Duration.ofMinutes(5).plusSeconds(1)

        assertFailsWith<NotFoundException>("five minutes and a second on") { alice.tracking.changes.restore(DiaryRestoreInput(late)) }
        assertEquals(listOf(first), alice.tracking.diary.day(wednesday).groups.flatMap { g -> g.entries.map { it.id } })
    }

    @Test
    fun anEntryWithoutATimeMovedAndPutBackHasNoTimeAndNoGroupAgain() = testApplication {
        pickServer()
        val http = pickClient("alice")
        http.pickKitchen()
        // An entry without a time, as every entry from before the diary is: placed so, it has no group either.
        val logged = answer(http.post("/api/diary/typed") { setBody(LogTypedInput(wednesday, "08:00", TypedEntry("Old soup", 200.0))) }, HttpStatusCode.Created)
            .body<DiaryDay>().groups.single()
        val before = answer(http.put("/api/diary/entries/${logged.entries.single().id}/place") { setBody(EntryPlaceInput(wednesday, null)) }, HttpStatusCode.OK)
            .body<DiaryDay>()
        assertEquals(emptyList(), before.groups, "its group went with its time")
        val soup = before.untimed.single()
        assertNull(soup.time)

        val moved = answer(http.put("/api/diary/entries/${soup.id}/place") { setBody(EntryPlaceInput(thursday, "12:00")) }, HttpStatusCode.OK).body<DiaryDay>()
        assertEquals(listOf(soup.id), moved.groups.single().entries.map { it.id })

        val undone = answer(http.put("/api/diary/entries/${soup.id}/place") { setBody(EntryPlaceInput(wednesday, null)) }, HttpStatusCode.OK).body<DiaryDay>()
        assertEquals(before, undone, "without a time and in no group, as it was")
        assertEquals(emptyList(), http.day(thursday).groups, "the group it had there went with it")
    }

    @Test
    fun aRestoreThatCouldNotWriteKeepsItsKeyForAnotherTryAndTwoAtOnceWriteOnce() {
        val removed = RemovedEntries()
        val db = openDatabase("jdbc:sqlite::memory:").second
        val alice = scope(removed, db, "alice")
        val bob = scope(removed, db, "bob")
        val id = alice.tracking.foodLog.logTyped(LogTypedInput(wednesday, "08:00", TypedEntry("Yoghurt", 150.0))).groups.single().entries.single().id
        val row = alice.tracking.store.entry(id)!!
        val key = alice.tracking.changes.remove(DiaryRemoveInput(wednesday, listOf(id))).undoKey!!

        // The id taken in the meantime (it cannot be, through the routes: here bob's row is written under it by hand).
        bob.tracking.store.writing { bob.tracking.store.restoreEntry(row, null) }
        assertFailsWith<ConflictException> { alice.tracking.changes.restore(DiaryRestoreInput(key)) }
        assertEquals(emptyList(), alice.tracking.diary.day(wednesday).groups, "nothing was written")

        bob.tracking.store.writing { bob.tracking.store.deleteEntry(id) }
        val results = java.util.concurrent.ConcurrentLinkedQueue<Result<Any>>()
        val start = java.util.concurrent.CountDownLatch(1)
        val threads = List(4) {
            Thread {
                start.await()
                results += runCatching { alice.tracking.changes.restore(DiaryRestoreInput(key)) }
            }.apply { start() }
        }
        start.countDown()
        threads.forEach { it.join() }

        assertEquals(1, results.count { it.isSuccess }, "the key kept after the 409 brings it back, once")
        assertTrue(results.filter { it.isFailure }.all { it.exceptionOrNull() is NotFoundException })
        assertEquals(listOf(id), alice.tracking.diary.day(wednesday).groups.flatMap { g -> g.entries.map { it.id } })
    }

    /** The scope of the account [name] on [db] (a database of its own by default), keeping its removed entries in [removed]. */
    private fun scope(removed: RemovedEntries, db: Database = openDatabase("jdbc:sqlite::memory:").second, name: String = "alice"): UserScope {
        val foods = NevoFoods(FoodStore(db))
        val prices = PriceScope(db, emptyList(), null, foods)
        return UserScope(
            Logins(AccountStore(db)).resolve(Identity(name, name)).id, db, foods, prices.offers, prices.prices,
            createTempDirectory("pictures").toFile(), removedEntries = removed,
        )
    }
}
