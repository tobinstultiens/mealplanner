package dev.tobins.mealplanner.app.shopping

import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.ShoppingCheck
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.app.MemorySettingsStorage
import dev.tobins.mealplanner.app.logOut
import dev.tobins.mealplanner.app.prices.ExclusionChange
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ShoppingCacheTest {
    /** As the app stored a list of the plan's days: its list does not read as one of the picks, its waiting tick does. */
    private val legacyEntry = """{"list":{"weekStart":"2026-11-09","items":[{"key":"a","name":"a","grams":100.0,"pieces":null,"category":"Vegetables","recipes":["Soup"],"onHand":false,"checked":false}],"staples":[]},"savedAt":"earlier","pending":{"a":true}}"""

    private val list = weekList("2026-11-16", row("a"), row("b", checked = true))

    @Test
    fun keepsTheLastListAndAppliesOfflineTicks() {
        val cache = ShoppingCache(MemorySettingsStorage())
        assertNull(cache.load("2026-11-16"))

        cache.save(list, "Fri 13 Nov 12:00")
        cache.choose("2026-11-16", "a", true)
        cache.choose("2026-11-16", "b", false)

        val (stored, savedAt) = cache.load("2026-11-16")!!
        assertEquals("Fri 13 Nov 12:00", savedAt)
        assertEquals(listOf(true, false), stored.rows.map { it.checked })
        assertEquals(mapOf("a" to true, "b" to false), cache.pending("2026-11-16"))

        cache.forget("2026-11-16", "a", true)
        cache.forget("2026-11-16", "b", false)
        assertEquals(emptyMap(), cache.pending("2026-11-16"))
        assertEquals(listOf(false, true), cache.load("2026-11-16")!!.first.rows.map { it.checked }, "back to the server's ticks")
        assertNull(cache.load("2026-11-23"), "weeks are kept apart")
    }

    @Test
    fun aFreshListFromTheServerReplacesTheCopy() {
        val cache = ShoppingCache(MemorySettingsStorage())
        cache.save(list, "earlier")
        cache.choose(list.weekStart, "a", true)
        cache.save(weekList(list.weekStart, row("c")), "later")
        assertEquals(listOf("c"), cache.load(list.weekStart)!!.first.rows.map { it.key })
        // The fresh list does not confirm a tick: it waits until the server answers that tick itself.
        assertEquals(mapOf("a" to true), cache.pending(list.weekStart))
    }

    @Test
    fun aTickMadeAfterTheRowWasShownKeepsWhatTheRowShowedUntilTheServerHasIt() {
        val cache = ShoppingCache(MemorySettingsStorage())
        val chicken = row("i1").copy(grams = 1400.0, saving = 2.5, offer = Offer(Store.JUMBO, "Kip", "35% korting", 4.0, 6.0, null, null, "2026-11-16", "2026-11-22"))
        cache.save(weekList(list.weekStart, chicken, row("x:1")), "earlier")
        cache.choose(list.weekStart, "i1", true, today = "2026-11-18")
        cache.choose(list.weekStart, "x:1", true, today = "2026-11-18")
        assertEquals(ShoppingCheck.Shown(grams = 1400.0, saving = 2.5, savingStore = Store.JUMBO, tickedOn = "2026-11-18"), cache.shown(list.weekStart, "i1"))
        assertNull(cache.shown(list.weekStart, "x:1"), "an own item has no amount and no offer")

        // The server has the tick: what the row showed is no longer needed. Un-ticking forgets it too.
        cache.confirm(list, "later", "i1", true)
        assertNull(cache.shown(list.weekStart, "i1"))
        cache.choose(list.weekStart, "i1", true, today = "2026-11-18")
        cache.choose(list.weekStart, "i1", false, today = "2026-11-18")
        assertNull(cache.shown(list.weekStart, "i1"))
    }

    @Test
    fun theAnswerToATickConfirmsOnlyTheChoiceItWasFor() {
        val cache = ShoppingCache(MemorySettingsStorage())
        cache.save(list, "earlier")
        cache.choose(list.weekStart, "a", true)
        cache.choose(list.weekStart, "b", false)
        cache.confirm(list.withTicks(mapOf("a" to true)), "later", "a", true)
        assertEquals(mapOf("b" to false), cache.pending(list.weekStart))
        assertEquals("later", cache.load(list.weekStart)!!.second)

        cache.choose(list.weekStart, "b", true)
        cache.confirm(list, "latest", "b", false)
        cache.forget(list.weekStart, "b", false)
        assertEquals(mapOf("b" to true), cache.pending(list.weekStart), "the user chose again since: the newer choice stays")
    }

    @Test
    fun aTickIsOnlyStoredOverAStoredList() {
        val cache = ShoppingCache(MemorySettingsStorage())
        cache.choose(list.weekStart, "a", true)
        assertEquals(emptyMap(), cache.pending(list.weekStart))
    }

    @Test
    fun clearingForgetsEveryWeekAndItsWaitingTicks() {
        val storage = MemorySettingsStorage()
        val cache = ShoppingCache(storage)
        cache.save(list, "earlier")
        cache.save(list.copy(weekStart = "2027-03-01"), "earlier")
        cache.choose(list.weekStart, "a", true)
        cache.clear(today = "2026-11-18")
        assertNull(cache.load(list.weekStart))
        assertNull(cache.load("2027-03-01"), "found by the list of weeks, though far from today")
        assertEquals(emptyMap(), cache.pending(list.weekStart))
    }

    @Test
    fun clearingAlsoFindsListsStoredBeforeTheListOfWeeksExisted() {
        val storage = MemorySettingsStorage()
        // As the app stored it until then: the entry only, with a tick that never reached the server.
        storage.set("shopping.2026-11-09", legacyEntry)
        val cache = ShoppingCache(storage)
        assertEquals(mapOf("a" to true), cache.pending("2026-11-09"), "an entry stored by an earlier app still gives its waiting ticks")
        cache.clear(today = "2026-11-18")
        assertNull(cache.load("2026-11-09"))
        assertEquals(emptyMap(), cache.pending("2026-11-09"))
    }

    @Test
    fun anEntryOfTheListOfThePlansDaysHasNoListToShowButItsWaitingTicksStillGoOut() {
        val storage = MemorySettingsStorage()
        storage.set("shopping.2026-11-09", legacyEntry)
        val cache = ShoppingCache(storage)
        assertNull(cache.load("2026-11-09"), "its list is not one of the picks")
        cache.save(list.copy(weekStart = "2026-11-09"), "now")
        assertEquals(mapOf("a" to true), cache.pending("2026-11-09"), "the fresh list leaves the tick waiting")
        assertEquals(listOf(true, true), cache.load("2026-11-09")!!.first.rows.map { it.checked }, "and shows it laid over")
    }

    @Test
    fun aCacheMadeBeforeTheListsWereClearedWritesNothingAfter() {
        val storage = MemorySettingsStorage()
        val previousAccount = ShoppingCache(storage)
        previousAccount.save(list, "earlier")
        storage.logOut()
        // Answers to requests that were under way when the login ended.
        previousAccount.save(list, "later")
        previousAccount.confirm(list, "later", "a", true)
        previousAccount.choose(list.weekStart, "a", true)
        previousAccount.tidy(today = "2026-11-18")
        assertNull(ShoppingCache(storage).load(list.weekStart))
        assertEquals(emptyList(), ShoppingCache(storage).weeksWithTicks())

        val nextAccount = ShoppingCache(storage)
        nextAccount.save(list, "now")
        assertEquals("now", nextAccount.load(list.weekStart)!!.second, "a cache made after the clear works as before")
    }

    @Test
    fun weeksWithTicksAreListedOldestFirst() {
        val cache = ShoppingCache(MemorySettingsStorage())
        listOf("2026-11-16", "2026-11-09", "2026-11-23").forEach { cache.save(list.copy(weekStart = it), "earlier") }
        cache.choose("2026-11-16", "a", true)
        cache.choose("2026-11-09", "b", false)
        assertEquals(listOf("2026-11-09", "2026-11-16"), cache.weeksWithTicks())
    }

    @Test
    fun tidyingDropsOldListsWithoutTicksAndKeepsTheRest() {
        val storage = MemorySettingsStorage()
        val cache = ShoppingCache(storage)
        val fiveWeeksOld = "2026-10-12"
        val fiveWeeksOldWithTicks = "2026-10-05"
        val fourWeeksOld = "2026-10-19"
        listOf(fiveWeeksOld, fiveWeeksOldWithTicks, fourWeeksOld, "2026-11-16", "2026-11-23").forEach { cache.save(list.copy(weekStart = it), "earlier") }
        cache.choose(fiveWeeksOldWithTicks, "a", true)
        storage.set("shopping.2026-11-02", "not a list")

        cache.tidy(today = "2026-11-18")
        assertNull(cache.load(fiveWeeksOld))
        assertNull(storage.get("shopping.$fiveWeeksOld"), "removed, not left empty")
        assertNull(storage.get("shopping.2026-11-02"), "one that no longer reads goes too")
        assertEquals(mapOf("a" to true), cache.pending(fiveWeeksOldWithTicks), "its tick has still to reach the server")
        listOf(fourWeeksOld, "2026-11-16", "2026-11-23").forEach { assertEquals(it, cache.load(it)?.first?.weekStart) }

        cache.forget(fiveWeeksOldWithTicks, "a", true)
        cache.tidy(today = "2026-11-18")
        assertNull(cache.load(fiveWeeksOldWithTicks), "once its tick was dealt with")
    }

    @Test
    fun tidyingTakesListsStoredBeforeTheListOfWeeksAlong() {
        val storage = MemorySettingsStorage()
        storage.set("shopping.2026-11-09", legacyEntry)
        val cache = ShoppingCache(storage)
        assertEquals(emptyList(), cache.weeksWithTicks())
        cache.tidy(today = "2026-11-18")
        assertEquals(listOf("2026-11-09"), cache.weeksWithTicks(), "so its tick is sent with the rest")
    }

    @Test
    fun loggingOutForgetsTheStoredListsAndTheirTicks() {
        val storage = MemorySettingsStorage()
        val cache = ShoppingCache(storage)
        cache.save(list, "earlier")
        cache.choose(list.weekStart, "a", true)
        storage.logOut()
        assertNull(cache.load(list.weekStart))
        assertEquals(emptyMap(), cache.pending(list.weekStart))
    }

    private fun change(excluded: Boolean, at: String = "2026-11-18T09:00:00Z") =
        ExclusionChange(Store.JUMBO, "Hela curry", 3, "Curry powder", excluded, at)

    @Test
    fun aWaitingExclusionSurvivesTheAppAndOneChangeOfAProductWaitsAtATime() {
        val storage = MemorySettingsStorage()
        // An app from before "Not this ingredient" stored none.
        assertEquals(emptyList(), ShoppingCache(storage).waitingExclusions())
        ShoppingCache(storage).chooseExclusion(change(excluded = true))
        val undone = change(excluded = false, at = "2026-11-18T09:00:05Z")
        ShoppingCache(storage).chooseExclusion(undone)

        // The app was closed and opened again: the latest choice for the product waits.
        assertEquals(listOf(undone), ShoppingCache(storage).waitingExclusions())
    }

    @Test
    fun theServersAnswerSettlesAChangeUnlessTheUserChoseAgainSince() {
        val cache = ShoppingCache(MemorySettingsStorage())
        val excluded = change(excluded = true)
        cache.chooseExclusion(excluded)
        // Undone while the exclusion was on its way.
        val undone = change(excluded = false, at = "2026-11-18T09:00:05Z")
        cache.chooseExclusion(undone)

        cache.confirmExclusion(excluded, listOf(excluded.asExclusion()))

        assertEquals(listOf(excluded.asExclusion()), cache.knownExclusions())
        assertEquals(listOf(undone), cache.waitingExclusions(), "the take-back still goes out")
        cache.confirmExclusion(undone, emptyList())
        assertEquals(emptyList(), cache.waitingExclusions())
        assertEquals(emptyList(), cache.knownExclusions())
    }

    @Test
    fun loggingOutForgetsTheExclusionsAndAnAnswerArrivingLaterStoresNone() {
        val storage = MemorySettingsStorage()
        val cache = ShoppingCache(storage)
        val excluded = change(excluded = true)
        cache.chooseExclusion(excluded)
        cache.saveKnownExclusions(listOf(excluded.asExclusion()))

        storage.logOut()
        // The previous account's request answered after logging out.
        cache.confirmExclusion(excluded, listOf(excluded.asExclusion()))
        cache.chooseExclusion(change(excluded = true, at = "2026-11-18T09:01:00Z"))

        val next = ShoppingCache(storage)
        assertEquals(emptyList(), next.knownExclusions())
        assertEquals(emptyList(), next.waitingExclusions())
    }
}
