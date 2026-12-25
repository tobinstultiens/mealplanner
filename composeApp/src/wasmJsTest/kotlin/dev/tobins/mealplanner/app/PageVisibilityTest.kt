package dev.tobins.mealplanner.app

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.OfferExclusions
import dev.tobins.mealplanner.api.ShoppingAlways
import dev.tobins.mealplanner.api.ShoppingCheck
import dev.tobins.mealplanner.api.ShoppingProductInput
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.app.prices.ExclusionChange
import dev.tobins.mealplanner.app.shopping.ShoppingCache
import dev.tobins.mealplanner.app.shopping.ShoppingServer
import dev.tobins.mealplanner.app.shopping.ShoppingSession
import dev.tobins.mealplanner.app.ui.Load
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * Hides the page and shows it again as the browser does: `document.visibilityState` says so and a
 * `visibilitychange` event follows. A headless browser cannot hide its own tab, so the state is
 * stood in for on the page's document; the event and the listeners are the browser's own.
 */
@JsFun(
    """(hidden) => {
        Object.defineProperty(document, 'visibilityState', { configurable: true, get: () => hidden ? 'hidden' : 'visible' });
        document.dispatchEvent(new Event('visibilitychange'));
    }""",
)
private external fun switchPage(hidden: Boolean)

/** Gives the document its own `visibilityState` back. */
@JsFun("() => { delete document.visibilityState; }")
private external fun restoreVisibility()

/** The web reports hiding and showing the page the moment it happens, with no frame drawn in between (#200). */
@OptIn(ExperimentalCoroutinesApi::class)
class PageVisibilityTest {
    @AfterTest
    fun restore() = restoreVisibility()

    @Test
    fun hidingAndShowingThePageIsReportedAtOnce() {
        val front = AppFront(inFront = true)
        val stop = watchPageVisibility(front::report)

        switchPage(hidden = true)
        assertFalse(front.inFront.value)
        switchPage(hidden = false)
        assertTrue(front.inFront.value)
        assertEquals(1, front.returns, "one return, for the screen in front to fetch once")

        stop()
        switchPage(hidden = true)
        assertTrue(front.inFront.value, "no longer listening")
    }

    /** Counts what the shopping list asks; every list is the same empty one. */
    private class CountingServer : ShoppingServer {
        var lists = 0
        private fun noItems(week: String) = Load.Ready(WeekShopping(week, listOf()))
        override suspend fun list(weekStart: String): Load<WeekShopping> = noItems(weekStart).also { lists++ }
        override suspend fun check(weekStart: String, key: String, checked: Boolean, shown: ShoppingCheck.Shown?) = noItems(weekStart)
        override suspend fun tickAgain(weekStart: String, key: String, shown: ShoppingCheck.Shown?) = noItems(weekStart)
        override suspend fun addExtra(weekStart: String, name: String) = noItems(weekStart)
        override suspend fun removeExtra(weekStart: String, id: Long) = noItems(weekStart)
        override suspend fun addStockUp(weekStart: String, ingredientId: Long) = noItems(weekStart)
        override suspend fun setToBuy(weekStart: String, ingredientId: Long, toBuy: Boolean) = noItems(weekStart)
        override suspend fun setAlways(weekStart: String, ingredientId: Long, always: ShoppingAlways?) = noItems(weekStart)
        override suspend fun chooseProduct(weekStart: String, ingredientId: Long, product: ShoppingProductInput) = noItems(weekStart)
        override suspend fun clearProduct(weekStart: String, ingredientId: Long) = noItems(weekStart)
        override suspend fun foods(): Load<List<Ingredient>> = Load.Ready(emptyList())
        override suspend fun linkText(text: String, ingredientId: Long): Load<Ingredient> = Load.Failed("no foods")
        override suspend fun unlinkText(text: String): Load<Unit> = Load.Ready(Unit)
        override suspend fun setExcluded(change: ExclusionChange): Load<OfferExclusions> = Load.Ready(OfferExclusions(emptyList()))
        override suspend fun exclusions(): Load<OfferExclusions> = Load.Ready(OfferExclusions(emptyList()))
    }

    @Test
    fun aHiddenPageStopsTheShoppingChecksAndTheClockAndShowingItFetchesOnce() = runTest {
        val server = CountingServer()
        val session = ShoppingSession(backgroundScope, server, ShoppingCache(MemorySettingsStorage()), { "2026-11-18" })
        val front = AppFront(inFront = true)
        val stop = watchPageVisibility(front::report)
        var clockReads = 0
        backgroundScope.launch { session.follow(front, loggedIn = true) }
        backgroundScope.launch { front.whileInFront(30.seconds) { clockReads++ } }
        session.resume()
        advanceTimeBy(121_000)
        runCurrent()
        assertEquals(2, server.lists, "on showing and every 2 minutes")
        assertEquals(5, clockReads)

        switchPage(hidden = true)
        advanceTimeBy(10 * 60_000)
        runCurrent()
        assertEquals(2, server.lists, "no checks while hidden")
        assertEquals(5, clockReads, "no clock while hidden")

        switchPage(hidden = false)
        runCurrent()
        assertEquals(3, server.lists, "fetched once on return")
        assertEquals(6, clockReads, "the clock read at once on return")
        stop()
    }
}
