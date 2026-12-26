package dev.tobins.mealplanner.app.shopping

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.OfferExclusion
import dev.tobins.mealplanner.api.OfferExclusions
import dev.tobins.mealplanner.api.ShoppingAlways
import dev.tobins.mealplanner.api.ShoppingCheck
import dev.tobins.mealplanner.api.ShoppingGroup
import dev.tobins.mealplanner.api.ShoppingProduct
import dev.tobins.mealplanner.api.ShoppingProductInput
import dev.tobins.mealplanner.api.ShoppingRest
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.api.StockUpSuggestion
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.app.AppFront
import dev.tobins.mealplanner.app.MemorySettingsStorage
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.logOut
import dev.tobins.mealplanner.app.prices.ExclusionChange
import dev.tobins.mealplanner.app.prices.PricesMsg
import dev.tobins.mealplanner.app.prices.key
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.Load
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** The shopping list's state as the app keeps it, across leaving the screen, closing the app and changing week. */
@OptIn(ExperimentalCoroutinesApi::class)
class ShoppingSessionTest {
    private val monday = "2026-11-16"

    /**
     * A server that answers after [latency] ms and remembers what it was sent, in order. [answer]
     * replaces the answer to a tick and [listAnswer] the one to fetching a list; a tick of a key
     * in [hanging] is never answered, and while [unreachable] every request fails at once, as
     * without a network. [asked] has every request as it went out.
     */
    private class FakeServer(var latency: Long = 2000) : ShoppingServer {
        val lists = mutableMapOf<String, WeekShopping>()
        val ticks = mutableListOf<Triple<String, String, Boolean>>()
        val asked = mutableListOf<String>()
        var answer: ((String, Boolean) -> Load<WeekShopping>)? = null
        var listAnswer: Load<WeekShopping>? = null
        val hanging = mutableSetOf<String>()

        /** The changes ("add", "stock-up") the server makes but answers after the list's own time limit. */
        val answeredTooLate = mutableSetOf<String>()

        /** The changes ("add") that get no answer in time and that the server never makes. */
        val neverMade = mutableSetOf<String>()
        var unreachable = false

        fun listFor(week: String): WeekShopping = lists.getOrPut(week) { weekList(week, row("a"), row("b"), row("c")) }

        /** Another device on the same login ticks [key]. */
        fun tickElsewhere(week: String, key: String, checked: Boolean) {
            lists[week] = listFor(week).withTicks(mapOf(key to checked))
        }

        override suspend fun list(weekStart: String): Load<WeekShopping> {
            asked += "list $weekStart"
            if (unreachable) return Load.Failed("Unable to resolve host")
            delay(latency)
            return listAnswer ?: Load.Ready(withProducts(listFor(weekStart)))
        }

        /** What the phone showed of each row, as sent with its tick: null when nothing was sent. */
        val sentShown = mutableListOf<Pair<String, ShoppingCheck.Shown?>>()

        /** True for a server from before ticks said what they showed: it refuses a request with the field (400) and stores nothing. */
        var refusesShown = false

        override suspend fun check(weekStart: String, key: String, checked: Boolean, shown: ShoppingCheck.Shown?): Load<WeekShopping> {
            asked += "check $weekStart $key"
            if (unreachable) return Load.Failed("Unable to resolve host")
            if (key in hanging) awaitCancellation()
            delay(latency)
            if (refusesShown && shown != null) return Load.Failed("Encountered an unknown key 'shown'", 400)
            sentShown += key to shown
            ticks += Triple(weekStart, key, checked)
            answer?.let { return it(key, checked) }
            // A tick that is there already stays as it is, also when more is needed since.
            if (!checked || listFor(weekStart).rows.none { it.key == key && it.checked }) tickElsewhere(weekStart, key, checked)
            return Load.Ready(listFor(weekStart))
        }

        /** Answers a tick of the rest of a row in place of making it, as a refusal. */
        var againAnswer: Load<WeekShopping>? = null

        override suspend fun tickAgain(weekStart: String, key: String, shown: ShoppingCheck.Shown?): Load<WeekShopping> {
            asked += "again $weekStart $key"
            if (unreachable) return Load.Failed("Unable to resolve host")
            delay(latency)
            againAnswer?.let { return it }
            sentShown += key to shown
            tickElsewhere(weekStart, key, true)
            return Load.Ready(listFor(weekStart))
        }

        /** The names of own items added, as they came in; [addAnswer] replaces the answer, as a refusal. */
        val added = mutableListOf<String>()
        var addAnswer: Load<WeekShopping>? = null

        override suspend fun addExtra(weekStart: String, name: String): Load<WeekShopping> {
            asked += "add $weekStart $name"
            if (unreachable) return Load.Failed("Unable to resolve host")
            if ("add" in neverMade) awaitCancellation()
            delay(latency)
            addAnswer?.let { return it }
            added += name
            lists[weekStart] = listFor(weekStart).withExtra(ShoppingRow("x:${added.size}", name, "Other"))
            if ("add" in answeredTooLate) awaitCancellation()
            return Load.Ready(listFor(weekStart))
        }

        override suspend fun removeExtra(weekStart: String, id: Long): Load<WeekShopping> {
            asked += "remove $weekStart $id"
            delay(latency)
            lists[weekStart] = listFor(weekStart).let { list -> list.copy(groups = list.groups.map { it.copy(rows = it.rows.filter { row -> row.key != "x:$id" }) }) }
            return Load.Ready(listFor(weekStart))
        }

        /** The suggestions put on the list, by ingredient; [stockUpAnswer] replaces the answer, as a refusal. */
        val stockedUp = mutableListOf<Long>()
        var stockUpAnswer: Load<WeekShopping>? = null

        override suspend fun addStockUp(weekStart: String, ingredientId: Long): Load<WeekShopping> {
            asked += "stock up $weekStart $ingredientId"
            if (unreachable) return Load.Failed("Unable to resolve host")
            delay(latency)
            stockUpAnswer?.let { return it }
            stockedUp += ingredientId
            val suggestion = listFor(weekStart).stockUp.first { it.ingredientId == ingredientId }
            lists[weekStart] = listFor(weekStart).withExtra(ShoppingRow("x:${100 + ingredientId}", suggestion.name, "Other", offer = suggestion.offer))
                .let { it.copy(stockUp = it.stockUp - suggestion) }
            if ("stock-up" in answeredTooLate) awaitCancellation()
            return Load.Ready(listFor(weekStart))
        }

        /** Answers a food put on the list as to buy, or that undone, in place of the change, as a refusal. */
        var toBuyAnswer: Load<WeekShopping>? = null

        override suspend fun setToBuy(weekStart: String, ingredientId: Long, toBuy: Boolean): Load<WeekShopping> {
            asked += "${if (toBuy) "to buy" else "at home"} $weekStart $ingredientId"
            if (unreachable) return Load.Failed("Unable to resolve host")
            if ("to-buy" in neverMade) awaitCancellation()
            delay(latency)
            toBuyAnswer?.let { return it }
            lists[weekStart] = listFor(weekStart).mapRows { if (it.key == "i$ingredientId") it.copy(atHome = !toBuy, addedToBuy = toBuy) else it }
            return Load.Ready(listFor(weekStart))
        }

        /** Answers what is set for a food for every week in place of the change, as a refusal. */
        var alwaysAnswer: Load<WeekShopping>? = null

        /** Sets it as the server does: the rule has the sugar at home, and always at home takes back an "Add". */
        override suspend fun setAlways(weekStart: String, ingredientId: Long, always: ShoppingAlways?): Load<WeekShopping> {
            asked += "always $weekStart $ingredientId $always"
            if (unreachable) return Load.Failed("Unable to resolve host")
            delay(latency)
            alwaysAnswer?.let { return it }
            lists[weekStart] = listFor(weekStart).mapRows {
                val atHome = if (always == null) it.name == "Sugar" && !it.addedToBuy else always == ShoppingAlways.AT_HOME
                if (it.key == "i$ingredientId") it.copy(always = always, atHome = atHome && !it.checked, addedToBuy = always == null && it.addedToBuy) else it
            }
            return Load.Ready(listFor(weekStart))
        }

        /** The products taken for foods, as the server keeps them; [productAnswer] replaces the answer, as a refusal. */
        val products = mutableMapOf<Long, ShoppingProduct>()
        var productAnswer: Load<WeekShopping>? = null

        /** The list with each row of a food going by the product taken for it, under its store and without an offer, as the server answers. */
        private fun withProducts(list: WeekShopping): WeekShopping {
            if (products.isEmpty()) return list
            val rows = list.groups.flatMap { it.rows }.map { row ->
                val product = row.key.removePrefix("i").toLongOrNull()?.let { products[it] }
                if (product == null) row.copy(product = null) else row.copy(product = product, offer = null, saving = null)
            }
            val groups = rows.groupBy { it.product?.store ?: it.offer?.store }.map { (store, inGroup) -> ShoppingGroup(store, inGroup) }
            return list.copy(groups = groups)
        }

        override suspend fun chooseProduct(weekStart: String, ingredientId: Long, product: ShoppingProductInput): Load<WeekShopping> {
            asked += "product $weekStart $ingredientId ${product.store}:${product.id}"
            if (unreachable) return Load.Failed("Unable to resolve host")
            delay(latency)
            productAnswer?.let { return it }
            products[ingredientId] = ShoppingProduct(product.store, product.id, "Product ${product.id}", "6 stuks", 2.49, packs = 2, price = 4.98)
            return Load.Ready(withProducts(listFor(weekStart)))
        }

        override suspend fun clearProduct(weekStart: String, ingredientId: Long): Load<WeekShopping> {
            asked += "clear product $weekStart $ingredientId"
            if (unreachable) return Load.Failed("Unable to resolve host")
            delay(latency)
            productAnswer?.let { return it }
            products.remove(ingredientId)
            return Load.Ready(withProducts(listFor(weekStart)))
        }

        /** The account's foods; the links of texts, and what replaces the answer to linking or unlinking one, as a refusal. */
        var foods: Load<List<Ingredient>> = Load.Ready(listOf(mayonnaise))
        var linkAnswer: Load.Failed? = null

        /** The rows a link joined, with the food's row as it was (null: it had none), as only the server's own lines tell them apart. */
        private val joined = mutableMapOf<String, Pair<ShoppingRow, ShoppingRow?>>()

        override suspend fun foods(): Load<List<Ingredient>> = foods

        override suspend fun linkText(text: String, ingredientId: Long): Load<Ingredient> {
            asked += "link $text $ingredientId"
            if (unreachable) return Load.Failed("Unable to resolve host")
            if ("link" in neverMade) awaitCancellation()
            delay(latency)
            linkAnswer?.let { return it }
            lists.keys.toList().forEach { week ->
                val rows = listFor(week).rows
                val row = rows.singleOrNull { it.key == "t:$text" } ?: return@forEach
                val own = rows.singleOrNull { it.key == "i$ingredientId" }
                joined[text] = row to own
                val both = (own ?: ShoppingRow("i$ingredientId", mayonnaise.name, "Sauces"))
                    .copy(grams = (own?.grams ?: 0.0) + (row.grams ?: 0.0), checked = row.checked || own?.checked == true)
                lists[week] = weekList(week, *(rows - row - setOfNotNull(own) + both).toTypedArray())
            }
            return Load.Ready(mayonnaise)
        }

        override suspend fun unlinkText(text: String): Load<Unit> {
            asked += "unlink $text"
            if (unreachable) return Load.Failed("Unable to resolve host")
            delay(latency)
            linkAnswer?.let { return it }
            val (row, own) = joined.remove(text) ?: return Load.Ready(Unit)
            lists.keys.toList().forEach { week ->
                lists[week] = weekList(week, *(listFor(week).rows.filter { it.key != "i${mayonnaise.id}" } + listOfNotNull(own, row)).toTypedArray())
            }
            return Load.Ready(Unit)
        }

        /** The account's "Not this ingredient" list, the newest first; [exclusionAnswer] replaces the answer to a change, as a refusal. */
        val excluded = mutableListOf<OfferExclusion>()
        var exclusionAnswer: Load<OfferExclusions>? = null

        override suspend fun setExcluded(change: ExclusionChange): Load<OfferExclusions> {
            asked += "${if (change.excluded) "exclude" else "take back"} ${change.title}"
            if (unreachable) return Load.Failed("Unable to resolve host")
            delay(latency)
            exclusionAnswer?.let { return it }
            excluded.removeAll { it.key == change.key }
            if (change.excluded) excluded.add(0, change.asExclusion())
            return Load.Ready(OfferExclusions(excluded.toList()))
        }

        override suspend fun exclusions(): Load<OfferExclusions> {
            asked += "exclusions"
            if (unreachable) return Load.Failed("Unable to resolve host")
            delay(latency)
            return Load.Ready(OfferExclusions(excluded.toList()))
        }
    }

    private val storage = MemorySettingsStorage()
    private val server = FakeServer()

    private fun TestScope.session(today: () -> String = { "2026-11-18" }) =
        ShoppingSession(backgroundScope, server, ShoppingCache(storage), today)

    /** Lets [ms] pass and runs what is due then. */
    private fun TestScope.wait(ms: Long) {
        advanceTimeBy(ms)
        runCurrent()
    }

    /** Lets a minute pass, time for every request; advanceUntilIdle does not wait for the background scope the sessions run in. */
    private fun TestScope.settle() {
        advanceTimeBy(60_000)
        runCurrent()
    }

    private fun ShoppingSession.shown(): WeekShopping = (state as Load.Ready).value

    private fun ShoppingSession.checked() = shown().rows.map { it.checked }

    private fun pending(week: String = monday) = ShoppingCache(storage).pending(week)

    /** The list of [monday] with only [rows]. */
    private fun listWith(vararg rows: ShoppingRow) = weekList(monday, *rows)

    /** A row with a Jumbo deal that saves 2.50 on the 1000 g it asks for. */
    private val chicken = row("i1").copy(grams = 1000.0, saving = 2.5, offer = Offer(Store.JUMBO, "Kipdijfilet", "2 voor 9,00", 4.5, validFrom = "2026-11-16", validUntil = "2026-11-22"))

    @Test
    fun removingABoughtRowTakesItOffTheListAtOnce() = runTest {
        val gone = ShoppingRow("i7", "Broccoli", "Other", checked = true, noLongerNeeded = true, boughtGrams = 500.0)
        server.lists[monday] = server.listFor(monday).withExtra(gone)
        val session = session()
        session.resume()
        settle()
        assertEquals(listOf("i7"), session.shown().rows.filter { it.noLongerNeeded }.map { it.key })

        session.tick("i7", false)
        runCurrent()
        assertEquals(emptyList(), session.shown().rows.filter { it.noLongerNeeded })
    }

    @Test
    fun ticksQueuedWhenTheScreenIsLeftStillReachTheServerInOrder() = runTest {
        val session = session()
        // What the screen runs in its own scope, which leaving it cancels.
        val screen = CoroutineScope(coroutineContext + Job())
        screen.launch { session.resume() }
        settle()

        screen.launch {
            session.tick("a", true)
            session.tick("b", true)
            session.tick("c", true)
        }
        runCurrent()
        assertEquals(listOf(true, true, true), session.checked(), "shown at once")
        assertEquals(emptyList(), server.ticks, "the first request is still unanswered")
        screen.cancel()

        settle()
        assertEquals(listOf("a", "b", "c").map { Triple(monday, it, true) }, server.ticks)
        assertEquals(listOf(true, true, true), session.checked())
        assertEquals(emptyMap(), pending())
    }

    @Test
    fun aTickOfAnAppThatWasClosedIsSentByTheNextSessionOnOpen() = runTest {
        val first = session()
        first.resume()
        settle()
        first.tick("b", true)
        advanceTimeBy(1000)
        first.close()
        settle()
        assertEquals(emptyList(), server.ticks, "the app was killed before the request was answered")

        val next = session()
        next.resume()
        assertEquals(listOf(false, true, false), next.checked(), "the stored copy with the tick, before the server answered")
        settle()
        assertEquals(listOf(Triple(monday, "b", true)), server.ticks)
        assertEquals(listOf(false, true, false), next.checked())
        assertEquals(emptyMap(), pending())
    }

    @Test
    fun aStoredTickTheServerRefusesIsDroppedAndTheListStillLoads() = runTest {
        ShoppingCache(storage).apply {
            save(server.listFor(monday), "earlier")
            choose(monday, "a", true)
        }
        server.answer = { _, _ -> Load.Failed("No such item", 404) }
        val session = session()
        session.resume()
        settle()
        assertEquals(listOf(false, false, false), session.checked())
        assertNull(session.offlineSince)
        assertEquals(emptyMap(), pending())
        assertEquals(listOf(ShoppingMsg.TICK_FAILED to "No such item"), session.notices.map { it.msg to it.detail }, "said the next time the list shows")
        session.shown(session.notices.single())
        assertEquals(emptyList(), session.notices.toList())
    }

    @Test
    fun aRequestThatNeverAnswersIsGivenUpAfterTheTimeLimitAndHoldsUpNothing() = runTest {
        val session = session()
        session.resume()
        settle()
        server.hanging += "a"
        session.tick("a", true)
        session.tick("b", true)
        advanceTimeBy(ShoppingSession.TIME_LIMIT.inWholeMilliseconds - 1)
        assertNull(session.offlineSince, "still waiting")

        advanceTimeBy(2)
        runCurrent()
        assertNotNull(session.offlineSince, "no answer counts as no connection")
        assertEquals(mapOf("a" to true, "b" to true), pending(), "both kept for later; b was not held up behind a")
        assertEquals(listOf(true, true, false), session.checked())

        server.hanging.clear()
        session.retry()
        settle()
        assertEquals(listOf(Triple(monday, "a", true), Triple(monday, "b", true)), server.ticks)
        assertNull(session.offlineSince)
        assertEquals(emptyMap(), pending())
        assertEquals(listOf(true, true, false), session.checked())
    }

    @Test
    fun withoutAConnectionATickStaysTickedAndGoesOutOnRetry() = runTest {
        val session = session()
        session.resume()
        settle()
        server.answer = { _, _ -> Load.Failed("Unable to resolve host") }
        session.tick("a", true)
        settle()
        assertEquals(listOf(true, false, false), session.checked(), "the row stays as chosen")
        assertNotNull(session.offlineSince, "the line that says the list is offline and ticks are sent later")
        assertEquals(mapOf("a" to true), pending())
        assertEquals(emptyList(), session.notices.toList())

        server.answer = null
        session.retry()
        settle()
        assertEquals(Triple(monday, "a", true), server.ticks.last())
        assertEquals(emptyMap(), pending())
        assertNull(session.offlineSince)
    }

    @Test
    fun anOfflineTickSendsWhatTheRowShowedWhenItWasTicked() = runTest {
        server.lists[monday] = listWith(chicken)
        var day = monday
        val session = session(today = { day })
        session.resume()
        settle()
        server.unreachable = true
        session.tick("i1", true)
        settle()
        assertEquals(emptyList(), server.sentShown, "nothing went out")

        // Sent the day after the offer ended: it says what was showing on Monday.
        day = "2026-11-18"
        server.unreachable = false
        session.retry()
        settle()
        val shown = ShoppingCheck.Shown(grams = 1000.0, saving = 2.5, savingStore = Store.JUMBO, tickedOn = monday)
        assertEquals(listOf<Pair<String, ShoppingCheck.Shown?>>("i1" to shown), server.sentShown)
        assertEquals(emptyMap(), pending())
        assertNull(ShoppingCache(storage).shown(monday, "i1"), "forgotten once the server has the tick")
    }

    /** Issue 816: the list may have come to need more since it was fetched, and what was bought is what the phone said. */
    @Test
    fun aTickSentAtOnceSaysWhatTheRowShowed() = runTest {
        server.lists[monday] = listWith(chicken)
        val session = session(today = { monday })
        session.resume()
        settle()
        session.tick("i1", true)
        settle()
        assertEquals(1000.0, server.sentShown.single().second?.grams)
    }

    /** Tomatoes ticked off at 1.2 kg, of which the picks need 2 kg now (issue 816). */
    private val tomato = row("i1").copy(grams = 2000.0, checked = true, boughtGrams = 1200.0, stillToBuy = ShoppingRest(grams = 800.0))

    private fun ShoppingSession.tomato() = shown().rows.single { it.key == "i1" }

    private val shoppingAsked get() = server.asked.filter { !it.startsWith("list") }

    @Test
    fun aTickOfARowThatNeedsMoreSaysTheRestIsBoughtAndAnotherTakesTheTickOff() = runTest {
        server.lists[monday] = listWith(tomato)
        val session = session(today = { monday })
        session.resume()
        settle()
        assertFalse(session.tomato().isDone)

        session.tick("i1", true)
        runCurrent()
        assertTrue(session.tomato().isDone, "at once")
        settle()
        assertEquals(listOf("again $monday i1"), shoppingAsked)
        assertEquals(2000.0, server.sentShown.single().second?.grams, "all of what the row needed, not the rest alone")
        assertTrue(session.tomato().isDone)

        session.tick("i1", false)
        settle()
        assertEquals(false to null, session.tomato().let { it.checked to it.stillToBuy })
        // Un-ticked, it is a row like any other.
        session.tick("i1", true)
        settle()
        assertEquals(listOf("again $monday i1", "check $monday i1", "check $monday i1"), shoppingAsked)
    }

    @Test
    fun theRestTickedOfflineIsKeptOverAClosedAppAndSentAsTheRest() = runTest {
        server.lists[monday] = listWith(tomato)
        val session = session(today = { monday })
        session.resume()
        settle()
        server.unreachable = true
        session.tick("i1", true)
        settle()
        assertTrue(session.tomato().isDone)
        session.close()

        // The app is opened again, still without a connection, and has one later.
        val reopened = session(today = { monday })
        reopened.resume()
        settle()
        assertTrue(reopened.tomato().isDone)
        server.unreachable = false
        server.asked.clear()
        reopened.retry()
        settle()
        assertEquals(listOf("again $monday i1"), shoppingAsked)
        assertEquals(2000.0, server.sentShown.single().second?.grams)
        assertEquals(emptyMap(), pending())
        assertTrue(reopened.tomato().isDone)
    }

    @Test
    fun aRestThatGrewAgainWhileItsTickWaitedIsToBuyOnceMore() = runTest {
        server.lists[monday] = listWith(tomato)
        val session = session(today = { monday })
        session.resume()
        settle()
        server.unreachable = true
        session.tick("i1", true)
        settle()
        server.unreachable = false
        // Another phone made it 3 kg: the server keeps the 2 kg this one showed.
        val more = listWith(tomato.copy(grams = 3000.0, boughtGrams = 2000.0, stillToBuy = ShoppingRest(grams = 1000.0)))
        server.againAnswer = Load.Ready(more)
        server.lists[monday] = more
        session.retry()
        settle()
        assertEquals(ShoppingRest(grams = 1000.0), session.tomato().stillToBuy)
        assertEquals(emptyMap(), pending())
    }

    @Test
    fun theRestOfARowUntickedElsewhereMeanwhileIsAPlainTick() = runTest {
        server.lists[monday] = listWith(tomato)
        val session = session(today = { monday })
        session.resume()
        settle()
        server.lists[monday] = listWith(tomato.copy(checked = false, stillToBuy = null))
        server.againAnswer = Load.Failed("No tick of i1", 404)
        session.tick("i1", true)
        settle()
        assertEquals(listOf("again $monday i1", "check $monday i1"), shoppingAsked)
        assertTrue(session.tomato().isDone)
        assertTrue(session.notices.isEmpty())
    }

    @Test
    fun aTickWithoutAnAnswerKeepsWhatItShowedUntilItIsSent() = runTest {
        server.lists[monday] = listWith(chicken)
        val session = session(today = { monday })
        session.resume()
        settle()
        server.hanging += "i1"
        session.tick("i1", true)
        settle()
        // The app is closed and opened later: what the row showed is stored with the tick.
        assertEquals(2.5, ShoppingCache(storage).shown(monday, "i1")?.saving)
        assertEquals(mapOf("i1" to true), pending())
    }

    @Test
    fun anUnTickAndAnOwnItemSendNothingOfWhatTheyShowed() = runTest {
        server.lists[monday] = listWith(chicken.copy(checked = true), chicken.copy(key = "x:1", name = "Coffee"))
        val session = session(today = { monday })
        session.resume()
        settle()
        server.unreachable = true
        session.tick("i1", false)
        session.tick("x:1", true)
        settle()
        assertNull(ShoppingCache(storage).shown(monday, "i1"))
        assertNull(ShoppingCache(storage).shown(monday, "x:1"))
    }

    @Test
    fun aServerFromBeforeItGetsTheLateTickWithoutWhatItShowed() = runTest {
        server.lists[monday] = listWith(chicken)
        server.refusesShown = true
        var day = monday
        val session = session(today = { day })
        session.resume()
        settle()
        server.unreachable = true
        session.tick("i1", true)
        settle()
        day = "2026-11-18"
        server.unreachable = false
        session.retry()
        settle()
        assertEquals(listOf<Pair<String, ShoppingCheck.Shown?>>("i1" to null), server.sentShown, "taken the second time, as it was before")
        assertEquals(emptyMap(), pending())
        assertEquals(0, session.stuckTicks)
        assertTrue(session.notices.isEmpty())
    }

    @Test
    fun aStoredTickFromBeforeItGoesOutAsBefore() = runTest {
        server.lists[monday] = listWith(chicken)
        // An entry of an earlier version of the app: no shown.
        val list = kotlinx.serialization.json.Json.encodeToString(listWith(chicken))
        storage.set("shopping.$monday", """{"list":$list,"savedAt":"2026-11-16T10:00:00Z","pending":{"i1":true}}""")
        storage.set("shopping.weeks", monday)
        val session = session()
        session.resume()
        settle()
        assertEquals(listOf<Pair<String, ShoppingCheck.Shown?>>("i1" to null), server.sentShown)
    }

    @Test
    fun aServerErrorKeepsTheTickForLaterToo() = runTest {
        val session = session()
        session.resume()
        settle()
        server.answer = { _, _ -> Load.Failed("Bad gateway", 502) }
        session.tick("a", true)
        settle()
        assertEquals(listOf(true, false, false), session.checked())
        assertEquals(mapOf("a" to true), pending())
        assertNotNull(session.offlineSince)
    }

    @Test
    fun aRefusedTickGoesBackAndIsReported() = runTest {
        val session = session()
        session.resume()
        settle()
        server.answer = { _, _ -> Load.Failed("No such item", 404) }
        session.tick("a", true)
        assertEquals(listOf(true, false, false), session.checked())
        settle()
        assertEquals(listOf(false, false, false), session.checked(), "back as the server has it")
        assertEquals(listOf(ShoppingMsg.TICK_FAILED to "No such item"), session.notices.map { it.msg to it.detail })
        assertEquals(emptyMap(), pending())
        assertNull(session.offlineSince)
    }

    @Test
    fun afterClosingNothingIsSentOrStoredSoLoggingOutLeavesNothingBehind() = runTest {
        val session = session()
        session.resume()
        settle()
        session.tick("a", true)
        session.tick("b", true)
        runCurrent()
        session.close()
        storage.logOut()
        settle()
        assertEquals(emptyList(), server.ticks)
        assertNull(ShoppingCache(storage).load(monday))

        val nextAccount = session()
        nextAccount.resume()
        assertEquals(Load.Loading, nextAccount.state, "nothing of the previous account is shown")
        settle()
        assertEquals(listOf(false, false, false), nextAccount.checked())
        assertEquals(emptyList(), server.ticks)
    }

    private fun lists() = server.asked.count { it.startsWith("list") }

    @Test
    fun anotherDevicesTickShowsWithinOneRefreshAndATapJustBeforeTheAnswerIsNotFlippedBack() = runTest {
        val session = session()
        session.inFront(true)
        session.resume()
        wait(3000)
        assertEquals(listOf(false, false, false), session.checked())
        assertEquals(1, lists(), "coming to the front and opening the screen fetch the list once")

        server.tickElsewhere(monday, "c", true)
        wait(ShoppingSession.REFRESH.inWholeMilliseconds - 3000 + server.latency)
        assertEquals(listOf(false, false, true), session.checked(), "one interval later, without any action")

        // The next refresh goes out one interval after the first; "a" is tapped while its answer is on the way.
        wait(ShoppingSession.REFRESH.inWholeMilliseconds - 1000)
        assertEquals(3, lists())
        session.tick("a", true)
        repeat(100) {
            wait(100)
            assertEquals(listOf(true, false, true), session.checked(), "at ${testScheduler.currentTime} ms")
        }
        assertEquals(Triple(monday, "a", true), server.ticks.last())
        assertEquals(emptyMap(), pending())
    }

    @Test
    fun outsideShoppingModeTheListIsFetchedEveryTwoMinutes() = runTest {
        val session = session()
        session.inFront(true)
        session.resume()
        wait(ShoppingSession.REFRESH.inWholeMilliseconds - 1)
        assertEquals(1, lists())
        wait(1)
        assertEquals(2, lists())
    }

    @Test
    fun offlineTheListReconnectsByItselfAndSendsTheStoredTicks() = runTest {
        val session = session()
        session.inFront(true)
        session.resume()
        wait(3000)
        server.unreachable = true
        session.tick("a", true)
        runCurrent()
        assertNotNull(session.offlineSince)
        assertEquals(mapOf("a" to true), pending())

        server.unreachable = false
        // The check at 30 s sends the tick, then fetches the list: two answers later the list is online.
        wait(ShoppingSession.RECONNECT.inWholeMilliseconds - 3000 + 2 * server.latency)
        assertNull(session.offlineSince, "the offline line goes without a tap on Retry")
        assertEquals(listOf(Triple(monday, "a", true)), server.ticks)
        assertEquals(emptyMap(), pending())
        assertEquals(listOf(true, false, false), session.checked())
    }

    @Test
    fun offlineOnlyTheReconnectAttemptGoesOutOncePerInterval() = runTest {
        val session = session()
        session.inFront(true)
        session.resume()
        wait(3000)
        server.unreachable = true
        session.tick("a", true)
        session.tick("b", true)
        runCurrent()
        server.asked.clear()

        wait(10 * ShoppingSession.RECONNECT.inWholeMilliseconds)
        assertEquals(List(10) { "check $monday a" }, server.asked, "the first stored tick, which finds no connection, and nothing else")
        assertNotNull(session.offlineSince)
        assertEquals(listOf(true, true, false), session.checked())
    }

    @Test
    fun nothingIsFetchedByItselfWhileTheScreenIsNotShownOrTheAppIsBehind() = runTest {
        val session = session()
        session.inFront(true)
        wait(10 * 60_000)
        assertEquals(listOf("list $monday"), server.asked, "the current week once, so it is on the phone for the shop")
        assertNotNull(ShoppingCache(storage).load(monday))

        session.resume()
        wait(3000)
        session.inFront(false)
        val behind = server.asked.size
        wait(10 * 60_000)
        assertEquals(behind, server.asked.size, "behind another app")

        session.inFront(true)
        wait(3000)
        assertEquals(behind + 1, server.asked.size, "fetched again on coming back")
        session.leave()
        val left = server.asked.size
        wait(10 * 60_000)
        assertEquals(left, server.asked.size, "on another screen")

        // The plan changed on the Plan tab: the current week is fetched for the shop, unless the screen shows.
        session.prefetch()
        wait(3000)
        assertEquals(left + 1, server.asked.size)
        session.resume()
        session.prefetch()
        wait(3000)
        assertEquals(left + 2, server.asked.size, "the screen's own fetch only")
    }

    @Test
    fun followingTheFrontStopsTheChecksBehindAndFetchesOnceOnReturn() = runTest {
        val session = session()
        val front = AppFront(inFront = true)
        backgroundScope.launch { session.follow(front, loggedIn = true) }
        session.resume()
        wait(3000)
        val shown = server.asked.size

        front.report(false)
        wait(10 * 60_000)
        assertEquals(shown, server.asked.size, "nothing while behind")

        front.report(true)
        wait(3000)
        assertEquals(shown + 1, server.asked.size, "fetched once on coming back")
    }

    @Test
    fun loggedOutTheFrontAsksNothing() = runTest {
        val session = session()
        backgroundScope.launch { session.follow(AppFront(inFront = true), loggedIn = false) }
        wait(10 * 60_000)
        assertEquals(emptyList(), server.asked)
    }

    @Test
    fun theChecksStopWhenTheSessionCloses() = runTest(timeout = 10.seconds) {
        // In the test's own scope, which ends only when every coroutine in it has: a check left running fails the test.
        val session = ShoppingSession(this, server, ShoppingCache(storage), { "2026-11-18" }, )
        session.inFront(true)
        session.resume()
        wait(10 * 60_000)
        val asked = server.asked.size
        assertTrue(asked >= 4, "fetched every 2 minutes")
        session.close()
        wait(10 * 60_000)
        assertEquals(asked, server.asked.size)
    }

    @Test
    fun storedTicksOfLastWeekAreSentOnStartWhileThisWeekIsShown() = runTest {
        val lastWeek = "2026-11-09"
        ShoppingCache(storage).apply {
            save(server.listFor(monday), "earlier")
            choose(monday, "b", true)
            save(server.listFor(lastWeek), "earlier")
            choose(lastWeek, "a", true)
        }
        val session = session()
        session.inFront(true)
        session.resume()
        settle()
        assertEquals(listOf(Triple(lastWeek, "a", true), Triple(monday, "b", true)), server.ticks, "oldest week first")
        assertEquals(emptyMap(), pending(lastWeek))
        assertEquals(monday, session.weekStart)
        assertEquals(listOf(false, true, false), session.checked())
    }

    @Test
    fun withoutAnAnswerToAStoredTickTheOfflineLineDoesNotWaitForTheListAsWell() = runTest {
        ShoppingCache(storage).apply {
            save(server.listFor(monday), "earlier")
            choose(monday, "b", true)
        }
        server.hanging += "b"
        val session = session()
        session.resume()
        assertEquals(listOf(false, true, false), session.checked(), "the stored copy at once")
        wait(ShoppingSession.TIME_LIMIT.inWholeMilliseconds)
        assertNotNull(session.offlineSince, "after one time limit, not two")
        assertEquals(listOf("check $monday b"), server.asked)
    }

    @Test
    fun aStoredTickTheServerKeepsFailingOnStaysStoredAndTheListStillLoads() = runTest {
        ShoppingCache(storage).apply {
            save(server.listFor(monday), "earlier")
            choose(monday, "b", true)
        }
        // So the list from the server can be told from the stored copy.
        server.tickElsewhere(monday, "c", true)
        server.answer = { _, _ -> Load.Failed("Internal server error", 500) }
        val session = session()
        session.inFront(true)
        session.resume()
        wait(2 * server.latency)
        assertEquals(listOf("check $monday b", "list $monday"), server.asked)
        assertEquals(listOf(false, true, true), session.checked(), "the server's list, with the stored tick laid over it")
        assertNull(session.offlineSince)
        assertEquals(mapOf("b" to true), pending(), "kept for later")
        assertEquals(emptyList(), session.notices.toList())

        server.asked.clear()
        wait(10 * ShoppingSession.RECONNECT.inWholeMilliseconds)
        assertEquals(List(2) { listOf("check $monday b", "list $monday") }.flatten(), server.asked, "with each refresh, not every 30 s")
        assertEquals(mapOf("b" to true), pending())
        assertEquals(listOf(false, true, true), session.checked())
    }

    @Test
    fun aStoredTickWithNoAnswerAtAllStillHoldsTheListBackAfterAServerError() = runTest {
        val lastWeek = "2026-11-09"
        ShoppingCache(storage).apply {
            save(server.listFor(lastWeek), "earlier")
            choose(lastWeek, "a", true)
            save(server.listFor(monday), "earlier")
            choose(monday, "b", true)
        }
        server.answer = { _, _ -> Load.Failed("Internal server error", 500) }
        server.hanging += "b"
        val session = session()
        session.resume()
        wait(server.latency + ShoppingSession.TIME_LIMIT.inWholeMilliseconds - 1)
        assertNull(session.offlineSince, "still waiting for the second tick")
        wait(1)
        assertNotNull(session.offlineSince, "after one time limit, not two")
        assertEquals(listOf("check $lastWeek a", "check $monday b"), server.asked, "the list is not waited for as well")
        assertEquals(listOf(false, true, false), session.checked())
        assertEquals(mapOf("a" to true), pending(lastWeek))
        assertEquals(mapOf("b" to true), pending())
    }

    @Test
    fun aListTheServerRefusesIsNotAskedForAgainByItself() = runTest {
        server.listAnswer = Load.Failed("No such week", 404)
        val session = session()
        session.inFront(true)
        session.resume()
        wait(server.latency)
        assertEquals(Load.Failed("No such week", 404), session.state)
        wait(10 * ShoppingSession.RECONNECT.inWholeMilliseconds)
        assertEquals(1, lists(), "not by the checks, even in shopping mode")

        session.retry()
        wait(server.latency)
        assertEquals(2, lists(), "Retry asks again")
        session.leave()
        session.resume()
        wait(server.latency)
        assertEquals(3, lists(), "and so does showing the screen again")
        wait(10 * ShoppingSession.RECONNECT.inWholeMilliseconds)
        assertEquals(3, lists())

        // A server error is not a refusal: that list is tried again by itself.
        server.listAnswer = Load.Failed("Bad gateway", 502)
        session.retry()
        wait(server.latency)
        assertEquals(Load.Failed("Bad gateway", 502), session.state)
        wait(ShoppingSession.RECONNECT.inWholeMilliseconds)
        assertEquals(5, lists())
    }

    @Test
    fun aServerErrorKeepsTheListShownWithTheOfflineLineAndIsTriedAgain() = runTest {
        val session = session()
        session.inFront(true)
        session.resume()
        wait(3000)
        server.listAnswer = Load.Failed("Bad gateway", 502)
        session.retry()
        wait(3000)
        assertEquals(listOf(false, false, false), session.checked(), "the list stays")
        assertNotNull(session.offlineSince)

        server.listAnswer = null
        wait(ShoppingSession.RECONNECT.inWholeMilliseconds)
        assertNull(session.offlineSince)
    }

    @Test
    fun aRequestAnsweredAfterARefusedRenewalLoggedOutStoresNothingForTheNextAccount() = runTest {
        val session = session()
        session.resume()
        settle()
        session.tick("a", true)
        session.retry()
        wait(1000)
        // The identity provider refused to renew the login: the app logs out before the session is closed.
        storage.logOut()
        settle()
        assertEquals(Triple(monday, "a", true), server.ticks.single(), "the request was under way")
        assertNull(ShoppingCache(storage).load(monday), "neither its answer nor the list fetched after it was stored")
        assertEquals(emptyMap(), pending())

        val nextAccount = session()
        nextAccount.inFront(true)
        nextAccount.resume()
        assertEquals(Load.Loading, nextAccount.state, "nothing of the previous account is shown")
        settle()
        assertEquals(1, server.ticks.size, "no tick of the previous account is sent again")
    }

    @Test
    fun addingAnOwnItemSendsTheTrimmedNameAndShowsTheListWithUnsentTicksLaidOver() = runTest {
        val session = session()
        session.resume()
        settle()
        // A tick the server has not heard of yet, as after a lost connection.
        ShoppingCache(storage).choose(monday, "b", true)

        var added = 0
        session.add("  Coffee ") { added++ }
        assertTrue(session.adding)
        settle()

        assertEquals(listOf("Coffee"), server.added)
        assertEquals(1, added)
        assertFalse(session.adding)
        assertEquals(listOf("a", "b", "c", "Coffee"), session.shown().rows.map { it.name })
        assertEquals(listOf(false, true, false, false), session.checked(), "the waiting tick is still laid over the answer")
    }

    @Test
    fun aSecondTapWhileAnItemIsOnItsWayAddsNothing() = runTest {
        val session = session()
        session.resume()
        settle()

        session.add("Coffee") {}
        session.add("Coffee") {}
        settle()

        assertEquals(listOf("Coffee"), server.added)
    }

    @Test
    fun aRefusedItemShowsTheServersMessageAndDoesNotCallBack() = runTest {
        val session = session()
        session.resume()
        settle()
        server.addAnswer = Load.Failed("Too many open items", 409)

        var added = false
        session.add("Coffee") { added = true }
        settle()

        assertFalse(added, "the field keeps its text")
        assertFalse(session.adding, "and can be used again")
        assertEquals(listOf(ShoppingMsg.EXTRA_ADD_FAILED to "Too many open items"), session.notices.map { it.msg to it.detail })
        assertEquals(listOf("a", "b", "c"), session.shown().rows.map { it.name })
    }

    @Test
    fun offlineNothingIsAddedOrRemovedAndTheNoticeSaysWhy() = runTest {
        val session = session()
        session.resume()
        settle()
        server.unreachable = true
        session.tick("a", true)
        settle()
        assertNotNull(session.offlineSince)
        assertFalse(session.canChangeExtras)
        server.asked.clear()

        var added = false
        session.add("Coffee") { added = true }
        session.remove(1)
        settle()

        assertFalse(added)
        assertTrue(server.asked.none { it.startsWith("add") || it.startsWith("remove") })
        assertEquals(listOf(ShoppingMsg.EXTRA_NEEDS_CONNECTION, ShoppingMsg.EXTRA_NEEDS_CONNECTION), session.notices.map { it.msg })
    }

    @Test
    fun removingAnOwnItemShowsTheListWithoutItAndDropsItsWaitingTick() = runTest {
        val session = session()
        session.resume()
        settle()
        session.add("Coffee") {}
        settle()
        ShoppingCache(storage).choose(monday, "x:1", true)

        session.remove(1)
        settle()

        assertEquals(listOf("a", "b", "c"), session.shown().rows.map { it.name })
        assertEquals(emptyMap(), pending())
        assertEquals(1L, ShoppingRow("x:1", "Coffee", "Other").extraId)
        assertNull(ShoppingRow("a", "a", "Other").extraId)
    }

    @Test
    fun aFailureWithATechnicalTextSaysItPlainlyAndKeepsTheTextForDetails() = runTest {
        val session = session()
        session.resume()
        settle()
        server.addAnswer = Load.Failed("unexpected end of stream on http://192.168.1.2:8080/...", technical = true, lostConnection = true)

        session.add("Coffee") {}
        settle()

        val notice = session.notices.single()
        assertEquals("Could not add the item: the server could not be reached", Strings.English(notice.msg, notice.detail))
        assertEquals("unexpected end of stream on http://192.168.1.2:8080/...", notice.technical)
    }

    @Test
    fun aTechnicalFailureThatIsNoLostConnectionIsNotCalledOne() = runTest {
        val session = session()
        session.resume()
        settle()
        server.addAnswer = Load.Failed("Cannot read property of undefined", technical = true)

        session.add("Coffee") {}
        settle()

        val notice = session.notices.single()
        assertEquals("Could not add the item: something went wrong", Strings.English(notice.msg, notice.detail))
        assertEquals("Cannot read property of undefined", notice.technical)
    }

    @Test
    fun anAnswerTheAppCannotReadIsNoMissingAnswerSoTheListLoadsAndTheTickIsCounted() = runTest {
        ShoppingCache(storage).apply {
            save(server.listFor(monday), "earlier")
            choose(monday, "b", true)
        }
        server.tickElsewhere(monday, "c", true)
        server.answer = { _, _ -> Load.Failed("Unexpected JSON token at offset 0", technical = true, unreadable = true) }
        val session = session()
        session.inFront(true)
        session.resume()
        wait(2 * server.latency)

        assertEquals(listOf("check $monday b", "list $monday"), server.asked, "the list is not held back")
        assertNull(session.offlineSince)
        assertEquals(mapOf("b" to true), pending(), "kept for later")
        assertEquals(1, session.stuckTicks, "the quiet hint that it has not reached the server")

        // Once the server takes it, the hint goes.
        server.answer = null
        wait(10 * ShoppingSession.RECONNECT.inWholeMilliseconds)
        assertEquals(emptyMap(), pending())
        assertEquals(0, session.stuckTicks)
    }

    @Test
    fun aStoredTickThatKeepsGettingAServerErrorIsCountedAndNoAnswerIsNot() = runTest {
        ShoppingCache(storage).apply {
            save(server.listFor(monday), "earlier")
            choose(monday, "b", true)
        }
        server.answer = { _, _ -> Load.Failed("Internal server error", 500) }
        val session = session()
        session.resume()
        wait(2 * server.latency)
        assertEquals(1, session.stuckTicks)

        // Nothing answering is the offline line's business, not this hint's.
        server.answer = { _, _ -> Load.Failed("Unable to resolve host") }
        session.retry()
        settle()
        assertEquals(0, session.stuckTicks)
        assertNotNull(session.offlineSince)
    }

    /** This week's list with the curry powder's row and a row to tick. */
    private fun curryList() = listWith(row("i3"), row("a"))

    /** The offers the session says are not their ingredient, as the screens that show offers go by them. */
    private fun ShoppingSession.excludedTitles() = exclusions.inEffect.map { it.title }

    private fun ShoppingSession.excludeCurry(excluded: Boolean = true) = exclusions.choose(Store.JUMBO, "Hela curry", 3, "Curry powder", excluded)

    @Test
    fun notThisIngredientTakesTheDealOffAtOnceAndGoesOutInTurnBeforeTheListIsFetched() = runTest {
        server.lists[monday] = curryList()
        val session = session()
        session.resume()
        settle()
        assertEquals(emptyList(), session.excludedTitles())
        server.asked.clear()

        session.excludeCurry()

        assertEquals(listOf("Hela curry"), session.excludedTitles(), "in effect at once, before the server answers")
        settle()
        assertEquals(listOf("exclude Hela curry", "list $monday"), server.asked)
        assertEquals(listOf("Hela curry"), session.exclusions.known.map { it.title })
        assertEquals(emptyList(), session.exclusions.waiting)
    }

    @Test
    fun anExclusionMadeOfflineSurvivesClosingTheAppAndGoesOutBeforeTheTicksWhenTheConnectionIsBack() = runTest {
        server.lists[monday] = curryList()
        val first = session()
        first.resume()
        settle()
        server.unreachable = true
        first.excludeCurry()
        first.tick("a", true)
        settle()
        assertNotNull(first.offlineSince)
        assertEquals(listOf("Hela curry"), first.excludedTitles())
        assertEquals(1, ShoppingCache(storage).waitingExclusions().size)
        first.close()

        // The app was closed; opened again without a connection, the deal stays off.
        val second = session()
        second.resume()
        settle()
        assertEquals(listOf("Hela curry"), second.excludedTitles())

        server.unreachable = false
        server.asked.clear()
        second.retry()
        settle()
        assertEquals(listOf("exclude Hela curry", "check $monday a", "list $monday"), server.asked)
        assertEquals(emptyList(), ShoppingCache(storage).waitingExclusions())
        assertEquals(listOf("Hela curry"), server.excluded.map { it.title })
        assertEquals(listOf("Hela curry"), second.excludedTitles())
    }

    @Test
    fun undoneBeforeItWasSentTheDealIsBackAtOnceAndOnlyTheTakeBackGoesOut() = runTest {
        server.lists[monday] = curryList()
        val session = session()
        session.resume()
        settle()
        server.unreachable = true
        session.excludeCurry()
        session.excludeCurry(excluded = false)

        assertEquals(emptyList(), session.excludedTitles())
        assertEquals(listOf(false), ShoppingCache(storage).waitingExclusions().map { it.excluded })
        settle()

        server.unreachable = false
        server.asked.clear()
        session.retry()
        settle()
        // Sent anyway: an exclusion whose answer was lost may have reached the server.
        assertEquals(listOf("take back Hela curry", "list $monday"), server.asked)
        assertEquals(emptyList(), session.excludedTitles())
    }

    @Test
    fun anExclusionTheServerRefusesIsDroppedAndReportedAndTheDealComesBack() = runTest {
        server.lists[monday] = curryList()
        val session = session()
        session.resume()
        settle()
        // The ingredient was deleted on another device in the meantime.
        server.exclusionAnswer = Load.Failed("No ingredient with id 3", 404)

        session.excludeCurry()
        settle()

        assertEquals(listOf(PricesMsg.EXCLUSION_FAILED to "No ingredient with id 3"), session.notices.map { it.msg to it.detail })
        assertEquals(emptyList(), ShoppingCache(storage).waitingExclusions())
        assertEquals(emptyList(), session.excludedTitles())
    }

    @Test
    fun anExclusionTheServerFailsOnStaysForLaterAndTheListStillLoads() = runTest {
        server.lists[monday] = curryList()
        val session = session()
        session.resume()
        settle()
        server.exclusionAnswer = Load.Failed("Internal server error", 500)

        session.excludeCurry()
        settle()

        assertNull(session.offlineSince)
        assertEquals(1, ShoppingCache(storage).waitingExclusions().size)
        assertEquals(listOf("Hela curry"), session.excludedTitles())
        assertEquals(emptyList(), session.notices.toList())
    }

    @Test
    fun theListInSettingsComesFromTheServerAfterWhatWaitsHere() = runTest {
        server.lists[monday] = curryList()
        // Another device on the account said the venison is not beef.
        server.excluded += OfferExclusion(Store.AH, "Excellent hertenbiefstuk", "excellent hertenbiefstuk", 4, "Beef steak", "2026-11-17T10:00:00Z")
        val session = session()
        server.unreachable = true
        session.excludeCurry()
        settle()
        assertEquals(listOf("Hela curry"), session.exclusions.inEffect.map { it.title })
        assertTrue(session.exclusions.isWaiting(session.exclusions.inEffect.single()))

        server.unreachable = false
        session.exclusions.refresh()
        settle()

        assertEquals(listOf("Hela curry", "Excellent hertenbiefstuk"), session.exclusions.inEffect.map { it.title })
        assertFalse(session.exclusions.inEffect.any { session.exclusions.isWaiting(it) })
        assertEquals(session.exclusions.known, ShoppingCache(storage).knownExclusions())
    }

    @Test
    fun anItemTheServerAddedWithoutAnAnswerInTimeIsShownFromTheListAskedForAgainAndSaidSo() = runTest {
        val session = session()
        session.resume()
        settle()
        server.answeredTooLate += "add"
        server.asked.clear()
        var added = false

        session.add("Coffee") { added = true }
        settle()

        assertEquals(listOf("add $monday Coffee", "list $monday", "list $monday"), server.asked)
        assertTrue("Coffee" in assertIs<Load.Ready<WeekShopping>>(session.state).value.rows.map { it.name }, "the list as the server has it")
        assertEquals(CommonMsg.NO_ANSWER_SHOWS_SAVED, session.notices.single().msg)
        assertTrue(added, "the list has it: the field is cleared, as after an answer, so a second tap does not add it again")
    }

    @Test
    fun anItemTheServerDidNotAddWithoutAnAnswerInTimeKeepsWhatWasTyped() = runTest {
        val session = session()
        session.resume()
        settle()
        server.neverMade += "add"
        var added = false

        session.add("Coffee") { added = true }
        settle()

        assertFalse("Coffee" in assertIs<Load.Ready<WeekShopping>>(session.state).value.rows.map { it.name })
        assertEquals(CommonMsg.NO_ANSWER_SHOWS_SAVED, session.notices.single().msg)
        assertFalse(added, "what was typed stays, as the list does not have it")
    }

    private val skyr = StockUpSuggestion(
        31, "Skyr", 19, 30, Offer(Store.AH, "AH Skyr 500 g", "2 voor 3,00", 1.5, validFrom = "2026-11-16", validUntil = "2026-11-22"),
    )

    @Test
    fun aSuggestionPutOnTheListShowsAsARowAndLeavesTheSuggestions() = runTest {
        server.lists[monday] = listWith(row("a")).copy(stockUp = listOf(skyr))
        val session = session()
        session.resume()
        settle()
        assertEquals(listOf(skyr), session.shown().stockUp)

        session.addStockUp(31)
        assertEquals(setOf(31L), session.stockingUp, "the button waits for the answer")
        settle()

        assertEquals(listOf(31L), server.stockedUp)
        assertEquals(emptySet(), session.stockingUp)
        assertEquals(listOf("a", "Skyr"), session.shown().rows.map { it.name })
        assertEquals(emptyList(), session.shown().stockUp, "the server no longer suggests it")
        assertEquals(listOf(skyr), session.suggestions(session.shown()), "the card keeps it, as on the list")
        assertTrue(session.onList(31))
        assertEquals(emptyList(), session.notices.toList())

        // Kept while the list is fetched again, gone when the list is loaded fresh by another session.
        session.retry()
        settle()
        assertEquals(listOf(skyr), session.suggestions(session.shown()))
        val fresh = session()
        fresh.resume()
        settle()
        assertEquals(emptyList(), fresh.suggestions(fresh.shown()))
        assertFalse(fresh.onList(31))
    }

    @Test
    fun aSuggestionPutOnTheListKeepsItsPlaceAmongTheOthersAndGoesWhenAnotherWeekIsShown() = runTest {
        val oats = skyr.copy(ingredientId = 32, name = "Oats")
        val bar = skyr.copy(ingredientId = 33, name = "Bar")
        server.lists[monday] = listWith(row("a")).copy(stockUp = listOf(skyr, oats, bar))
        var day = monday
        val session = session(today = { day })
        session.resume()
        settle()

        session.addStockUp(32)
        settle()

        assertEquals(listOf(skyr, bar), session.shown().stockUp)
        assertEquals(listOf(skyr, oats, bar), session.suggestions(session.shown()), "in its old place")
        assertTrue(session.onList(32))
        assertFalse(session.onList(31))

        day = "2026-11-23"
        session.resume()
        settle()
        assertFalse(session.onList(32), "another week starts from what the server suggests")
    }

    @Test
    fun aSecondTapOnASuggestionAddsNothingAndOfflineItSaysWhy() = runTest {
        server.lists[monday] = listWith(row("a")).copy(stockUp = listOf(skyr))
        val session = session()
        session.resume()
        settle()

        session.addStockUp(31)
        session.addStockUp(31)
        settle()
        assertEquals(listOf(31L), server.stockedUp)

        server.unreachable = true
        session.tick("a", true)
        settle()
        session.addStockUp(31)
        settle()
        assertEquals(listOf(31L), server.stockedUp, "nothing went out")
        assertEquals(listOf(ShoppingMsg.EXTRA_NEEDS_CONNECTION), session.notices.map { it.msg })
    }

    @Test
    fun aRefusedSuggestionShowsTheServersMessageAndStaysASuggestion() = runTest {
        server.lists[monday] = listWith(row("a")).copy(stockUp = listOf(skyr))
        val session = session()
        session.resume()
        settle()
        server.stockUpAnswer = Load.Failed("Not suggested", 409)

        session.addStockUp(31)
        settle()

        assertEquals(listOf(skyr), session.shown().stockUp)
        assertEquals(1, session.notices.size)
    }

    /** 2 g of sugar, which is probably at home (issue 782). */
    private val sugar = row("i12").copy(name = "Sugar", grams = 2.0, atHome = true)

    private fun ShoppingSession.toBuy() = shown().rowsToBuy.map { it.key }

    @Test
    fun aFoodAtHomeIsAddedAtOnceStaysARowAfterARestartAndGoesBack() = runTest {
        server.lists[monday] = listWith(row("a"), sugar)
        val session = session()
        session.resume()
        settle()
        assertEquals(listOf("a"), session.toBuy())
        assertEquals(listOf("Sugar"), session.shown().probablyAtHome.map { it.name })

        session.setToBuy(12, true)
        assertEquals(listOf("a", "i12"), session.toBuy(), "before the answer")
        assertTrue(session.isMoving(12))
        session.setToBuy(12, true)
        settle()
        assertEquals(1, server.asked.count { it == "to buy $monday 12" }, "a second tap sends nothing")
        assertFalse(session.isMoving(12))
        assertEquals(emptyList(), session.shown().probablyAtHome)

        // Another session on the same phone, without a connection: the stored list has the row and that it was added.
        server.unreachable = true
        val restarted = session()
        restarted.resume()
        settle()
        assertTrue(restarted.shown().rowsToBuy.single { it.key == "i12" }.addedToBuy)

        server.unreachable = false
        restarted.retry()
        settle()
        restarted.setToBuy(12, false)
        assertEquals(listOf("a"), restarted.toBuy())
        settle()
        assertEquals("at home $monday 12", server.asked.last())
        assertEquals(listOf("a"), restarted.toBuy())
        assertTrue(restarted.notices.isEmpty())
    }

    /** Issue 787: the sum is of the rows shown: while an answer is awaited, after a refusal, and of the stored list with its waiting ticks. */
    @Test
    fun theSumIsOfTheRowsShownWhileAFoodMovesAndOffline() = runTest {
        server.lists[monday] = listWith(row("a").copy(price = 4.0), sugar)
        val session = session()
        fun sum(of: ShoppingSession = session) = of.shown().priceToBuy?.let { it.euros to it.unpriced }
        session.resume()
        settle()
        assertEquals(4.0 to 0, sum())
        session.setToBuy(12, true)
        assertEquals(4.0 to 1, sum(), "the server has not said the sugar's price yet")
        settle()
        server.lists[monday] = server.listFor(monday).mapRows { if (it.key == "i12") it.copy(price = 1.19) else it }
        session.retry()
        settle()
        assertEquals(5.19 to 0, sum())

        server.unreachable = true
        val offline = session()
        offline.resume()
        settle()
        assertEquals(5.19 to 0, sum(offline))
        offline.tick("a", true)
        settle()
        assertEquals(5.19 to 0, sum(offline))
        assertEquals(1, offline.shown().tickedCount)
        offline.setToBuy(12, false)
        settle()
        assertEquals(5.19 to 0, sum(offline), "it stays on the list, which needs a connection")

        server.unreachable = false
        offline.retry()
        settle()
        offline.setToBuy(12, false)
        assertEquals(4.0 to 0, sum(offline))
    }

    @Test
    fun withoutAConnectionAFoodAtHomeStaysThereAndANoticeSaysWhy() = runTest {
        server.lists[monday] = listWith(row("a"), sugar)
        val session = session()
        session.resume()
        settle()
        // The connection is lost, which the app finds out by the "Add" itself.
        server.unreachable = true
        session.setToBuy(12, true)
        settle()
        assertEquals(listOf("a"), session.toBuy())
        assertEquals(listOf(ShoppingMsg.STOCK_UP_ADD_FAILED), session.notices.map { it.msg })
        session.shown(session.notices.first())

        session.retry()
        settle()
        assertFalse(session.canChangeExtras)
        session.setToBuy(12, true)
        assertEquals(listOf("a"), session.toBuy())
        settle()
        assertEquals(1, server.asked.count { it.startsWith("to buy") }, "known to be offline, nothing goes out")
        assertEquals(listOf(ShoppingMsg.EXTRA_NEEDS_CONNECTION), session.notices.map { it.msg })
    }

    @Test
    fun aFoodThatIsNoLongerNeededIsRefusedAndTheListIsFetchedAgain() = runTest {
        server.lists[monday] = listWith(row("a"), sugar)
        val session = session()
        session.resume()
        settle()
        // Its recipe was unpicked on another device.
        server.lists[monday] = listWith(row("a"))
        server.toBuyAnswer = Load.Failed("Not on the list", 409)
        session.setToBuy(12, true)
        settle()
        assertEquals(listOf("a"), session.toBuy())
        assertEquals(emptyList(), session.shown().probablyAtHome)
        assertEquals(listOf(ShoppingMsg.STOCK_UP_ADD_FAILED), session.notices.map { it.msg })
    }

    @Test
    fun aFoodThatGetsNoAnswerInTimeShowsWhatTheServerHasAndSaysSo() = runTest {
        server.lists[monday] = listWith(row("a"), sugar)
        val session = session()
        session.resume()
        settle()
        server.neverMade += "to-buy"
        session.setToBuy(12, true)
        settle()
        assertEquals(listOf("a"), session.toBuy())
        assertFalse(session.isMoving(12))
        assertEquals(1, session.notices.size)
    }

    private fun ShoppingSession.row(key: String) = shown().rows.single { it.key == key }

    private fun always() = server.asked.filter { it.startsWith("always") || it.startsWith("to buy") }.map { it.replace(" $monday", "") }

    /** Issue 784: what is set shows at once, stays, can be undone for a few seconds, and later be left to the rule again. */
    @Test
    fun aFoodSetToAlwaysAtHomeGoesHomeAtOnceAndCanBeUndoneOrLeftToTheRule() = runTest {
        server.lists[monday] = listWith(row("i1"), row("i2"))
        val session = session()
        session.resume()
        settle()

        session.setAlways(1, ShoppingAlways.AT_HOME)
        assertEquals(listOf("i2"), session.toBuy(), "before the answer")
        assertEquals(ShoppingAlways.AT_HOME, session.shown().probablyAtHome.single().always)
        assertTrue(session.isMoving(1))
        assertNull(session.alwaysDone, "no undo before the server has it")
        session.setAlways(1, ShoppingAlways.BUY)
        wait(2500)
        assertEquals(listOf("always 1 AT_HOME"), always(), "a second choice waits for the first")
        assertEquals(ShoppingAlways.AT_HOME, session.alwaysDone?.after)

        session.undoAlways()
        assertNull(session.alwaysDone)
        session.undoAlways()
        settle()
        assertEquals(listOf("always 1 AT_HOME", "always 1 null"), always())
        assertEquals(listOf("i1", "i2"), session.toBuy())
        assertNull(session.row("i1").always)

        session.setAlways(1, ShoppingAlways.AT_HOME)
        settle()
        assertNull(session.alwaysDone, "the bar goes by itself")
        session.setAlways(1, ShoppingAlways.AT_HOME)
        assertEquals(3, always().size, "what is set already sends nothing")
        session.setAlways(1, null)
        settle()
        assertEquals(listOf("i1", "i2"), session.toBuy())
        assertTrue(session.notices.isEmpty())
    }

    @Test
    fun aFoodAtHomeSetToAlwaysBuyIsARowAndUndoneItIsAtHomeAgain() = runTest {
        server.lists[monday] = listWith(row("a"), sugar)
        val session = session()
        session.resume()
        settle()

        session.setAlways(12, ShoppingAlways.BUY)
        assertEquals(listOf("a", "i12"), session.toBuy(), "before the answer")
        wait(2500)
        assertEquals(ShoppingAlways.BUY, session.row("i12").always)
        assertFalse(session.row("i12").addedToBuy)

        session.undoAlways()
        settle()
        assertEquals(listOf("a"), session.toBuy())
    }

    @Test
    fun undoingAlwaysAtHomeOfAFoodAddedThisWeekPutsItOnThisWeeksListAgain() = runTest {
        server.lists[monday] = listWith(row("a"), sugar.copy(atHome = false, addedToBuy = true))
        val session = session()
        session.resume()
        settle()

        session.setAlways(12, ShoppingAlways.AT_HOME)
        assertEquals(listOf("a"), session.toBuy(), "it goes home at once")
        wait(2500)
        session.undoAlways()
        assertEquals(listOf("a", "i12"), session.toBuy(), "before the answers")
        settle()

        assertEquals(listOf("always 12 AT_HOME", "always 12 null", "to buy 12"), always())
        assertTrue(session.row("i12").addedToBuy)
        assertNull(session.row("i12").always)
    }

    @Test
    fun aRefusedSettingIsSaidAndTheFoodGoesBackWhereItWasAlsoWhenItIsCleared() = runTest {
        server.lists[monday] = listWith(row("a"), sugar, row("i3").copy(always = ShoppingAlways.BUY))
        val session = session()
        session.resume()
        settle()
        server.alwaysAnswer = Load.Failed("Not this one", 409)
        val fetched = lists()

        session.setAlways(12, ShoppingAlways.BUY)
        settle()
        assertEquals(listOf("a", "i3"), session.toBuy())
        assertNull(session.row("i12").always)
        assertFalse(session.isMoving(12))

        session.setAlways(3, null)
        assertNull(session.row("i3").always, "before the answer")
        settle()
        assertEquals(ShoppingAlways.BUY, session.row("i3").always)
        assertEquals(listOf(ShoppingMsg.ALWAYS_FAILED, ShoppingMsg.ALWAYS_FAILED), session.notices.map { it.msg })
        assertEquals("Not this one", session.notices.first().detail)
        assertNull(session.alwaysDone, "nothing to undo")
        assertEquals(fetched + 2, lists(), "the list is fetched again after each")
    }

    @Test
    fun withoutAConnectionNothingIsSetAndANoticeSaysWhy() = runTest {
        server.lists[monday] = listWith(row("a"), sugar)
        val session = session()
        session.resume()
        settle()
        // The connection is lost, which the app finds out by the setting itself.
        server.unreachable = true
        session.setAlways(12, ShoppingAlways.BUY)
        settle()
        assertEquals(listOf("a"), session.toBuy())
        session.retry()
        settle()
        session.setAlways(12, ShoppingAlways.BUY)
        settle()

        assertEquals(1, always().size, "known to be offline, nothing goes out")
        assertEquals(listOf(ShoppingMsg.ALWAYS_FAILED, ShoppingMsg.ALWAYS_NEEDS_CONNECTION), session.notices.map { it.msg })
        assertEquals(listOf("a"), session.toBuy())
    }

    /** A row of a line linked to no food (issue 795), and the food it is, which has a row of its own. */
    private val lightMayo = row("t:light mayo").copy(name = "Light mayo", grams = 50.0)
    private val mayonnaiseRow = row("i21").copy(name = "Mayonnaise", grams = 30.0)

    private fun links() = server.asked.filter { it.startsWith("link") || it.startsWith("unlink") }

    @Test
    fun aFoodChosenForARowJoinsItWithTheFoodsRowAndUndoneItIsBack() = runTest {
        server.lists[monday] = listWith(row("a"), lightMayo, mayonnaiseRow)
        val session = session()
        session.resume()
        settle()
        val before = session.shown()

        session.linkFood("t:light mayo", mayonnaise)
        session.linkFood("t:light mayo", mayonnaise)
        assertEquals(mapOf("t:light mayo" to "Mayonnaise"), session.linking, "the row says what is being chosen")
        assertNull(session.linkDone, "no undo before the server has it")
        wait(4500)

        assertEquals(listOf("link light mayo 21"), links(), "the text of the row's key, once")
        assertEquals(listOf("a", "i21"), session.toBuy())
        assertEquals(80.0, session.row("i21").grams)
        assertEquals(emptyMap(), session.linking)
        assertEquals("Counts as Mayonnaise", session.linkDone?.text(Strings.English))

        session.undoLink()
        assertNull(session.linkDone)
        session.undoLink()
        settle()
        assertEquals(listOf("link light mayo 21", "unlink light mayo"), links())
        assertEquals(before.rows.toSet(), session.shown().rows.toSet())
        assertTrue(session.notices.isEmpty())

        session.linkFood("t:light mayo", mayonnaise)
        settle()
        assertNull(session.linkDone, "the bar goes by itself")
        assertEquals(listOf("a", "i21"), session.toBuy(), "the choice stays")
    }

    @Test
    fun aRowTickedBeforeItsFoodIsChosenIsStillTickedAfterItAndAfterUndo() = runTest {
        server.lists[monday] = listWith(lightMayo)
        val session = session()
        session.resume()
        settle()

        // Ticked a moment before: the tick reaches the server first, under the key the server moves it from.
        session.tick("t:light mayo", true)
        session.linkFood("t:light mayo", mayonnaise)
        session.tick("t:light mayo", false)
        wait(6500)
        assertEquals(listOf("check $monday t:light mayo", "link light mayo 21"), server.asked.filter { !it.startsWith("list") })
        assertEquals(listOf("i21" to true), session.shown().rows.map { it.key to it.checked })

        session.undoLink()
        settle()
        assertEquals(listOf("t:light mayo" to true), session.shown().rows.map { it.key to it.checked })
        assertEquals(emptyMap(), pending())
    }

    @Test
    fun aTickThatStillWaitsIsSentBeforeTheFoodIsChosenAndOneTheServerFailsOnHoldsItBack() = runTest {
        server.lists[monday] = listWith(lightMayo)
        val session = session()
        session.resume()
        settle()
        server.answer = { _, _ -> Load.Failed("Busy", 503) }
        session.tick("t:light mayo", true)
        settle()
        session.retry()
        settle()
        assertEquals(1, session.stuckTicks)
        session.linkFood("t:light mayo", mayonnaise)
        settle()
        assertEquals(emptyList(), links(), "linked now, the tick would be left behind")
        assertEquals(listOf(ShoppingMsg.LINK_FAILED), session.notices.map { it.msg })
        assertTrue(session.row("t:light mayo").checked)

        server.answer = null
        session.linkFood("t:light mayo", mayonnaise)
        settle()
        assertEquals(listOf("i21" to true), session.shown().rows.map { it.key to it.checked })
    }

    @Test
    fun aFoodTheServerRefusesIsSaidAndTheListIsFetchedAgain() = runTest {
        server.lists[monday] = listWith(row("a"), lightMayo)
        val session = session()
        session.resume()
        settle()
        server.linkAnswer = Load.Failed("No ingredient with id 21", 404)
        val fetched = lists()

        session.linkFood("t:light mayo", mayonnaise)
        settle()
        assertEquals(listOf(ShoppingMsg.LINK_FAILED to "No ingredient with id 21"), session.notices.map { it.msg to it.detail })
        assertEquals(listOf("a", "t:light mayo"), session.toBuy())
        assertEquals(emptyMap(), session.linking)
        assertNull(session.linkDone, "nothing to undo")
        assertEquals(fetched + 1, lists())

        // Undoing is refused likewise: the choice stays, and it is said.
        server.linkAnswer = null
        session.linkFood("t:light mayo", mayonnaise)
        wait(4500)
        server.linkAnswer = Load.Failed("Not now", 409)
        session.undoLink()
        settle()
        assertEquals(ShoppingMsg.LINK_UNDO_FAILED, session.notices.last().msg)
        assertEquals(listOf("a", "i21"), session.toBuy())
    }

    @Test
    fun withoutAConnectionNoFoodIsChosenAndANoticeSaysWhyAlsoWithoutAnAnswer() = runTest {
        server.lists[monday] = listWith(lightMayo)
        val session = session()
        session.resume()
        settle()
        server.neverMade += "link"
        session.linkFood("t:light mayo", mayonnaise)
        settle()
        assertEquals(CommonMsg.NO_ANSWER_SHOWS_SAVED, session.notices.single().msg)
        session.shown(session.notices.single())

        server.unreachable = true
        session.retry()
        settle()
        session.linkFood("t:light mayo", mayonnaise)
        settle()
        assertEquals(1, links().size, "known to be offline, nothing goes out")
        assertEquals(listOf(ShoppingMsg.LINK_NEEDS_CONNECTION), session.notices.map { it.msg })
        assertEquals(listOf("t:light mayo"), session.toBuy())
    }

    @Test
    fun aRowChosenToBeAFoodAtHomeIsNoRowToBuyAndTheBarSaysWhereItWent() = runTest {
        server.lists[monday] = listWith(row("a"), lightMayo, mayonnaiseRow.copy(atHome = true))
        val session = session()
        session.resume()
        settle()
        session.linkFood("t:light mayo", mayonnaise)
        wait(4500)
        assertEquals(listOf("a"), session.toBuy())
        assertEquals("Probably at home: Mayonnaise", session.linkDone?.text(Strings.English))
    }

    @Test
    fun onlyARowOfALineLinkedToNoFoodThatAPickNeedsOffersToChooseOne() {
        assertEquals("light mayo", lightMayo.unlinkedText)
        assertNull(lightMayo.copy(noLongerNeeded = true, checked = true).unlinkedText)
        assertNull(row("x:3").unlinkedText)
        assertNull(mayonnaiseRow.unlinkedText)
    }

    @Test
    fun theFoodsToChooseFromAreAskedAgainAfterAFailureAndKeptWhenALaterLoadFails() = runTest {
        server.foods = Load.Failed("Busy", 503)
        val session = session()
        session.loadFoods()
        settle()
        assertIs<Load.Failed>(session.foods)
        server.foods = Load.Ready(listOf(mayonnaise))
        session.loadFoods()
        settle()
        server.foods = Load.Failed("Busy", 503)
        session.loadFoods()
        settle()
        assertEquals(Load.Ready(listOf(mayonnaise)), session.foods)
    }

    /** The chicken row of a food, with the word the night asks the stores for it, as the server gives it (issue 683). */
    private val chickenToCompare = chicken.copy(name = "Chicken thigh fillet", compareWord = "kipdijfilet")

    @Test
    fun compareOnARowOpensTheComparisonWithItsFoodAndTheWordTheNightAsksAndAnOwnItemHasNone() {
        assertEquals(RowComparison(1, "kipdijfilet"), chickenToCompare.comparison)
        assertNull(row("x:3").copy(compareWord = "koffie").comparison, "an own item can have no product")
        assertNull(chickenToCompare.copy(noLongerNeeded = true, checked = true).comparison, "nor a bought row no pick needs")
        assertNull(chicken.comparison, "nor a food the night does not ask for")
    }

    @Test
    fun toTheShoppingListPutsTheProductOnTheRowUnderItsStoreAndClearingBringsThePlainFoodBack() = runTest {
        server.lists[monday] = listWith(chickenToCompare, row("a"))
        val session = session()
        session.resume()
        settle()
        assertNull(session.shown().rows.single { it.key == "i1" }.product)

        session.chooseProduct(1, Store.AH, "441215")
        settle()

        assertEquals(listOf("product $monday 1 AH:441215"), server.asked.filter { it.startsWith("product") })
        val chosen = session.shown().groups.single { group -> group.rows.any { it.key == "i1" } }
        assertEquals(Store.AH, chosen.store, "listed under the product's store")
        val row = chosen.rows.single { it.key == "i1" }
        assertEquals("Product 441215", row.product?.name)
        assertNull(row.offer, "and without the week's offer")
        assertEquals("AH · 2 × 6 stuks · €4.98", row.product?.line(Strings.English.locale)?.replace('\u00A0', ' '), "each part on one line")

        session.clearProduct(1)
        settle()

        val plain = session.shown().rows.single { it.key == "i1" }
        assertNull(plain.product)
        assertEquals("Kipdijfilet", plain.offer?.title, "the plain food with its offer again")
        assertTrue(session.notices.isEmpty())
    }

    @Test
    fun aProductIsTakenOnceForTwoPressesAndOfflineNotAtAllWithANoticeThatSaysWhy() = runTest {
        server.lists[monday] = listWith(chickenToCompare)
        val session = session()
        session.resume()
        settle()

        session.chooseProduct(1, Store.AH, "441215")
        session.chooseProduct(1, Store.JUMBO, "778049ZK")
        settle()
        assertEquals(listOf("product $monday 1 AH:441215"), server.asked.filter { it.startsWith("product") })

        server.unreachable = true
        session.tick("i1", true)
        settle()
        session.clearProduct(1)
        settle()
        assertTrue(server.asked.none { it.startsWith("clear product") }, "nothing went out")
        assertEquals(listOf(ShoppingMsg.PRODUCT_NEEDS_CONNECTION), session.notices.map { it.msg })
        assertEquals("Product 441215", session.shown().rows.single().product?.name, "the product stays")
    }

    @Test
    fun aRefusedProductIsSaidAndTheRowStaysAsItWas() = runTest {
        server.lists[monday] = listWith(chickenToCompare)
        val session = session()
        session.resume()
        settle()
        server.productAnswer = Load.Failed("No such product", 404)

        session.chooseProduct(1, Store.AH, "999")
        settle()

        assertNull(session.shown().rows.single().product)
        assertEquals(listOf(ShoppingMsg.PRODUCT_CHOOSE_FAILED), session.notices.map { it.msg })
    }
}
