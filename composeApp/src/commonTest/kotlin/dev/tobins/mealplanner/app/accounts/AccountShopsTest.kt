package dev.tobins.mealplanner.app.accounts

import dev.tobins.mealplanner.api.ShopsSetting
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.MemorySettingsStorage
import dev.tobins.mealplanner.app.SettingsStorage
import dev.tobins.mealplanner.app.leastSaving
import dev.tobins.mealplanner.app.logOut
import dev.tobins.mealplanner.app.saveShops
import dev.tobins.mealplanner.app.shops
import dev.tobins.mealplanner.app.shopsMoved
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AccountShopsTest {
    private val all = Store.entries.toSet()

    /**
     * The account's setting on the server; each request takes [latency] ms, and fails while [down]. With [tooLate] a choice
     * is kept (an amount that is not sent stays, as on the server) but answered after the client's limit, which fails it as it does on every platform, and the server is [down]
     * from then on when [downAfter].
     */
    private class FakeServer(var setting: ShopsSetting = ShopsSetting(), var latency: Long = 0, var down: Boolean = false) {
        val sent = mutableListOf<List<Store>>()
        var tooLate = false
        var downAfter = false

        /** Why a change is refused; null when it is taken. */
        var refuse: String? = null

        suspend fun get(): ShopsSetting {
            delay(latency)
            check(!down) { "offline" }
            return setting
        }

        suspend fun put(new: ShopsSetting): ShopsSetting {
            delay(latency)
            check(!down) { "offline" }
            sent += new.stores.orEmpty()
            refuse?.let { throw AppError(it) }
            setting = ShopsSetting(new.stores, new.leastSaving ?: setting.leastSaving)
            if (tooLate) {
                down = downAfter
                throw HttpRequestTimeoutException("http://server/api/shops", 30_000)
            }
            return setting
        }
    }

    private fun shops(storage: SettingsStorage, server: FakeServer) = AccountShops(storage, server::get, server::put)

    @Test
    fun aDevicesEarlierChoiceGoesToAnAccountWithoutOneOnce() = runTest {
        val storage = MemorySettingsStorage().also { it.saveShops(setOf(Store.AH, Store.LIDL)) }
        val server = FakeServer()
        val shops = shops(storage, server)

        shops.sync()
        assertEquals(listOf(listOf(Store.AH, Store.LIDL)), server.sent)
        assertEquals(setOf(Store.AH, Store.LIDL), shops.stores)

        // Later the account has none again (another account on this device, say): nothing is sent.
        server.setting = ShopsSetting()
        shops(storage, server).sync()
        assertEquals(1, server.sent.size)
        assertEquals(all, storage.shops(), "an account that never chose shops everywhere")
    }

    @Test
    fun theAccountsChoiceWinsOverTheDevices() = runTest {
        val storage = MemorySettingsStorage().also { it.saveShops(setOf(Store.LIDL)) }
        val server = FakeServer(ShopsSetting(listOf(Store.JUMBO)))
        val shops = shops(storage, server)
        assertEquals(setOf(Store.LIDL), shops.stores, "the device's value until the server answers")

        shops.sync()
        assertEquals(setOf(Store.JUMBO), shops.stores)
        assertEquals(setOf(Store.JUMBO), storage.shops(), "kept for the list without a connection")
        assertEquals(emptyList(), server.sent)
    }

    @Test
    fun aDeviceThatNeverNarrowedTheStoresSendsNothing() = runTest {
        val storage = MemorySettingsStorage()
        val server = FakeServer()
        shops(storage, server).sync()
        assertEquals(emptyList(), server.sent)
        assertTrue(storage.shopsMoved())

        // Another device's choice made since then is what this one shows.
        server.setting = ShopsSetting(listOf(Store.AH))
        val shops = shops(storage, server)
        shops.sync()
        assertEquals(setOf(Store.AH), shops.stores)
    }

    @Test
    fun withoutAConnectionTheDevicesChoiceWaitsForTheNextStart() = runTest {
        val storage = MemorySettingsStorage().also { it.saveShops(setOf(Store.AH)) }
        val server = FakeServer(down = true)
        val shops = shops(storage, server)
        assertFailsWith<IllegalStateException> { shops.sync() }
        assertEquals(setOf(Store.AH), shops.stores, "the stored value stays in use")

        server.down = false
        shops.sync()
        assertEquals(listOf(listOf(Store.AH)), server.sent)
    }

    @Test
    fun aChoiceShowsAtOnceAndGoesBackWhenItCannotBeSaved() = runTest {
        val storage = MemorySettingsStorage()
        val server = FakeServer(latency = 1000)
        val shops = shops(storage, server)

        val saving = launch { shops.choose(setOf(Store.AH)) }
        runCurrent()
        assertEquals(setOf(Store.AH), shops.stores, "before the server answered")
        saving.join()
        assertEquals(ShopsSetting(listOf(Store.AH)), server.setting)
        assertEquals(setOf(Store.AH), storage.shops())

        server.down = true
        assertFailsWith<IllegalStateException> { shops.choose(setOf(Store.AH, Store.LIDL)) }
        assertEquals(setOf(Store.AH), shops.stores, "back to what the server has")
        assertEquals(setOf(Store.AH), storage.shops())
    }

    @Test
    fun anEarlierAnswerNeverUndoesALaterChoice() = runTest {
        val storage = MemorySettingsStorage()
        val server = FakeServer(latency = 1000)
        val shops = shops(storage, server)

        launch { shops.choose(setOf(Store.AH)) }
        runCurrent()
        launch { shops.choose(setOf(Store.AH, Store.JUMBO)) }
        launch { shops.choose(setOf(Store.JUMBO)) }
        runCurrent()
        assertEquals(setOf(Store.JUMBO), shops.stores)
        advanceUntilIdle()

        assertEquals(setOf(Store.JUMBO), shops.stores)
        // The middle choice was overtaken before its turn and never sent.
        assertEquals(listOf(listOf(Store.AH), listOf(Store.JUMBO)), server.sent)
        assertEquals(setOf(Store.JUMBO), storage.shops())
    }

    @Test
    fun anAccountWithoutAChoiceShopsEverywhere() {
        assertNull(ShopsSetting().stores)
        assertEquals(all, ShopsSetting().storesInUse())
        assertEquals(all, ShopsSetting(emptyList()).storesInUse())
        assertEquals(setOf(Store.LIDL), ShopsSetting(listOf(Store.LIDL)).storesInUse())
    }

    @Test
    fun theNextAccountOnTheDeviceNeverSeesTheLastOnesStores() = runTest {
        val storage = MemorySettingsStorage()
        val first = shops(storage, FakeServer(ShopsSetting(listOf(Store.AH))))
        first.sync()
        assertEquals(setOf(Store.AH), first.stores)

        storage.logOut()

        val second = shops(storage, FakeServer(latency = 100))
        assertEquals(all, second.stores, "before the second account's answer arrives")
        assertEquals(null, storage.session())
    }

    @Test
    fun aChoiceTheServerKeptWithoutAnAnswerInTimeShowsTheAccountsStoresAndSaysSo() = runTest {
        val storage = MemorySettingsStorage()
        val server = FakeServer(ShopsSetting(listOf(Store.AH)))
        val shops = shops(storage, server)
        shops.sync()
        server.tooLate = true

        val said = shops.choose(setOf(Store.AH, Store.LIDL))

        assertEquals("No answer from the server. This page shows what is saved now.", said)
        assertEquals(setOf(Store.AH, Store.LIDL), shops.stores, "the stores the server has, not the ones confirmed before")
        assertEquals(setOf(Store.AH, Store.LIDL), storage.shops())
    }

    @Test
    fun aChoiceWithoutAnAnswerWhoseStoresCannotBeAskedForShowsTheConfirmedOnesAndSaysSo() = runTest {
        val server = FakeServer(ShopsSetting(listOf(Store.AH)))
        val shops = shops(MemorySettingsStorage(), server)
        shops.sync()
        server.tooLate = true
        server.downAfter = true

        val said = shops.choose(setOf(Store.AH, Store.LIDL))

        assertEquals("No answer from the server. The change may have been saved; this page could not be refreshed.", said)
        assertEquals(setOf(Store.AH), shops.stores)
    }

    @Test
    fun theSettingsAndTheShoppingListShareOneChoice() = runTest {
        val server = FakeServer()
        val shared = shops(MemorySettingsStorage(), server)
        // Both screens are handed this one instance: a choice made in either shows in the other.
        shared.choose(setOf(Store.LIDL))
        assertEquals(setOf(Store.LIDL), shared.stores)
        assertEquals(listOf(listOf(Store.LIDL)), server.sent)
    }

    // What an extra store must save (issue 786).

    @Test
    fun theAmountIsReadChangedAndKeptWithTheAccountsStores() = runTest {
        val storage = MemorySettingsStorage()
        val server = FakeServer(ShopsSetting(listOf(Store.AH, Store.LIDL), 5.0), latency = 1000)
        val shops = shops(storage, server)
        assertNull(shops.leastSaving, "not known before the server answered")
        shops.sync()
        assertEquals(5.0, shops.leastSaving)

        val saving = launch { shops.chooseLeastSaving(10.0) }
        runCurrent()
        assertEquals(10.0, shops.leastSaving, "before the server answered")
        saving.join()
        assertEquals(ShopsSetting(listOf(Store.AH, Store.LIDL), 10.0), server.setting)
        assertEquals(setOf(Store.AH, Store.LIDL), shops.stores)
        assertEquals(10.0, shops(storage, FakeServer(down = true)).leastSaving, "kept for the settings without a connection")

        shops.choose(setOf(Store.AH))
        assertEquals(ShopsSetting(listOf(Store.AH), 10.0), server.setting, "a choice of stores leaves the amount as it is")
        assertEquals(10.0, shops.leastSaving)
    }

    @Test
    fun theAmountGoesWithTheStoresTheAccountHasNow() = runTest {
        val storage = MemorySettingsStorage()
        val server = FakeServer(ShopsSetting(listOf(Store.AH), 5.0))
        val shops = shops(storage, server)
        shops.sync()

        // Another device chose other stores since, which this one does not know.
        server.setting = ShopsSetting(listOf(Store.JUMBO, Store.LIDL), 5.0)
        shops.chooseLeastSaving(2.0)
        assertEquals(ShopsSetting(listOf(Store.JUMBO, Store.LIDL), 2.0), server.setting)
        assertEquals(setOf(Store.JUMBO, Store.LIDL), shops.stores)

        // An account that never chose its stores still has not.
        server.setting = ShopsSetting(null, 2.0)
        shops.chooseLeastSaving(0.0)
        assertEquals(ShopsSetting(null, 0.0), server.setting)
        assertEquals(all, shops.stores)
    }

    @Test
    fun anAmountChosenWhileAChoiceOfStoresIsOnItsWayKeepsThatChoice() = runTest {
        val server = FakeServer(ShopsSetting(listOf(Store.AH), 5.0), latency = 1000)
        val shops = shops(MemorySettingsStorage(), server)
        shops.sync()

        launch { shops.choose(setOf(Store.AH, Store.JUMBO)) }
        runCurrent()
        launch { shops.chooseLeastSaving(10.0) }
        runCurrent()
        launch { shops.choose(setOf(Store.AH, Store.LIDL)) }
        launch { shops.chooseLeastSaving(2.0) }
        runCurrent()
        assertEquals(setOf(Store.AH, Store.LIDL) to 2.0, shops.stores to shops.leastSaving)
        advanceUntilIdle()

        assertEquals(ShopsSetting(listOf(Store.AH, Store.LIDL), 2.0), server.setting)
        assertEquals(setOf(Store.AH, Store.LIDL) to 2.0, shops.stores to shops.leastSaving)
    }

    @Test
    fun anAmountThatIsRefusedOrCannotBeSentGoesBackAndLeavesTheStores() = runTest {
        val storage = MemorySettingsStorage()
        val server = FakeServer(ShopsSetting(listOf(Store.AH, Store.LIDL), 5.0))
        val shops = shops(storage, server)
        shops.sync()

        server.refuse = "The amount a store must save is from €0 to €100"
        assertFailsWith<AppError> { shops.chooseLeastSaving(200.0) }
        assertEquals(5.0 to setOf(Store.AH, Store.LIDL), shops.leastSaving to shops.stores)

        server.refuse = null
        server.down = true
        assertFailsWith<IllegalStateException> { shops.chooseLeastSaving(10.0) }
        assertEquals(5.0 to setOf(Store.AH, Store.LIDL), shops.leastSaving to shops.stores)
        assertEquals(5.0, storage.leastSaving())
        assertEquals(ShopsSetting(listOf(Store.AH, Store.LIDL), 5.0), server.setting)
    }

    @Test
    fun anAmountKeptWithoutAnAnswerInTimeIsShownAndSaid() = runTest {
        val server = FakeServer(ShopsSetting(listOf(Store.AH, Store.LIDL), 5.0))
        val shops = shops(MemorySettingsStorage(), server)
        shops.sync()
        server.tooLate = true

        assertEquals("No answer from the server. This page shows what is saved now.", shops.chooseLeastSaving(10.0))
        assertEquals(10.0 to setOf(Store.AH, Store.LIDL), shops.leastSaving to shops.stores)
    }

    @Test
    fun aServerWithoutTheAmountAndTheNextAccountHaveNoneToShow() = runTest {
        val storage = MemorySettingsStorage()
        val server = FakeServer(ShopsSetting(listOf(Store.AH, Store.LIDL), 5.0))
        val shops = shops(storage, server)
        shops.sync()

        server.setting = ShopsSetting(listOf(Store.AH, Store.LIDL))
        shops.sync()
        assertNull(shops.leastSaving)
        assertNull(storage.leastSaving())

        server.setting = ShopsSetting(listOf(Store.AH, Store.LIDL), 5.0)
        shops.sync()
        storage.logOut()
        assertNull(shops(storage, FakeServer(down = true)).leastSaving)
    }

    /** The server is reached in two steps for an amount (its settings asked for, then the change) and in one for the stores. */
    @Test
    fun aChoiceCancelledOnItsWayIsLetGoSoThatTheServersValueShows() = runTest {
        suspend fun cancelledAfter(millis: Long, choose: suspend AccountShops.() -> Unit) {
            val storage = MemorySettingsStorage()
            val server = FakeServer(ShopsSetting(listOf(Store.AH, Store.LIDL), 5.0), latency = 1000)
            val shops = shops(storage, server)
            shops.sync()
            val saving = launch { shops.choose() }
            advanceTimeBy(millis)
            saving.cancelAndJoin()
            assertEquals(setOf(Store.AH, Store.LIDL) to 5.0, shops.stores to shops.leastSaving, "at once, after $millis ms")
            server.setting = ShopsSetting(listOf(Store.JUMBO, Store.LIDL), 2.0)
            shops.sync()
            assertEquals(setOf(Store.JUMBO, Store.LIDL) to 2.0, shops.stores to shops.leastSaving, "after $millis ms")
        }
        cancelledAfter(500) { chooseLeastSaving(10.0) }
        cancelledAfter(1500) { chooseLeastSaving(10.0) }
        cancelledAfter(500) { choose(setOf(Store.AH)) }
    }

    @Test
    fun aChoiceCancelledWhileItWaitsItsTurnIsLetGoToo() = runTest {
        val server = FakeServer(ShopsSetting(listOf(Store.AH, Store.LIDL), 5.0), latency = 1000)
        val shops = shops(MemorySettingsStorage(), server)
        shops.sync()
        launch { shops.choose(setOf(Store.AH, Store.JUMBO)) }
        runCurrent()
        val waiting = launch { shops.chooseLeastSaving(10.0) }
        runCurrent()
        waiting.cancelAndJoin()
        assertEquals(5.0, shops.leastSaving)
        advanceUntilIdle()
        assertEquals(ShopsSetting(listOf(Store.AH, Store.JUMBO), 5.0), server.setting)
    }

    @Test
    fun aLogOutWhileAChoiceIsOnItsWayLeavesNothingToTheNextAccount() = runTest {
        for (after in listOf(500L, 1500L)) {
            val storage = MemorySettingsStorage()
            val server = FakeServer(ShopsSetting(listOf(Store.AH, Store.LIDL), 5.0), latency = 1000)
            val shops = shops(storage, server)
            shops.sync()
            // Not cancelled, as when the answer comes just before the app ends the account's requests.
            launch { shops.chooseLeastSaving(10.0) }
            launch { shops.choose(setOf(Store.LIDL)) }
            advanceTimeBy(after)
            storage.logOut()
            advanceUntilIdle()

            assertEquals(all to null, storage.shops() to storage.leastSaving(), "nothing stored, logged out after $after ms")
            assertEquals(if (after < 1000) 0 else 1, server.sent.size, "nothing sent after the log-out")
            val next = shops(storage, FakeServer(down = true))
            assertEquals(all to null, next.stores to next.leastSaving)
        }
    }
}
