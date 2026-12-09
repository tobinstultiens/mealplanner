package dev.tobins.mealplanner.app

import dev.tobins.mealplanner.api.FoodDataset
import dev.tobins.mealplanner.api.Me
import dev.tobins.mealplanner.api.ShopsSetting
import dev.tobins.mealplanner.api.Store
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the app's shell asks of the server for its own sake, without drawing anything. */
class AppStateTest {
    /** A server that answers what the test set and remembers each call by its name; a name in [failing] fails. */
    private class FakeServer(val asked: MutableList<String>) : AppServer {
        val failing = mutableSetOf<String>()
        var me = Me("anna", "Anna")
        var reference: String? = "Made-up food data, 2026"
        var shops = ShopsSetting(listOf(Store.AH, Store.LIDL))

        private fun <T> call(name: String, answer: () -> T): T {
            asked += name
            if (name in failing) throw IOException("Unable to resolve host")
            return answer()
        }

        override suspend fun me() = call("me") { me }
        override suspend fun foodDataset() = call("foodDataset") { FoodDataset(3, reference) }
        override suspend fun shops() = call("shops") { shops }
        override suspend fun saveShops(setting: ShopsSetting) = call("saveShops") { setting.also { shops = it } }
        override fun close() = Unit
    }

    private class Shell(val state: AppState, val server: FakeServer, val storage: MemorySettingsStorage, val asked: List<String>)

    private fun shell(): Shell {
        val asked = mutableListOf<String>()
        val server = FakeServer(asked)
        val storage = MemorySettingsStorage()
        return Shell(AppState(server, storage), server, storage, asked)
    }

    @Test
    fun nobodyIsAskedForWhenNobodyIsLoggedIn() = runTest {
        val shell = shell()

        assertNull(shell.state.account(loggedIn = false))

        assertTrue(shell.asked.isEmpty())
    }

    @Test
    fun theAccountIsWhoTheServerSaysOrNullWhenItDoesNotAnswer() = runTest {
        val shell = shell()

        assertEquals(Me("anna", "Anna"), shell.state.account(loggedIn = true))

        shell.server.failing += "me"
        assertNull(shell.state.account(loggedIn = true))
    }

    @Test
    fun theDataReferenceIsTheServersOrNullWhenItDoesNotSay() = runTest {
        val shell = shell()
        assertEquals("Made-up food data, 2026", shell.state.nutritionSource())

        shell.server.reference = null
        assertNull(shell.state.nutritionSource())

        shell.server.failing += "foodDataset"
        assertNull(shell.state.nutritionSource())
    }

    @Test
    fun theStoresAreTheAccountsAndAreKeptOnTheDevice() = runTest {
        val shell = shell()
        val shops = shell.state.accountShops()

        shops.sync()

        assertEquals(setOf(Store.AH, Store.LIDL), shops.stores)
        assertEquals(setOf(Store.AH, Store.LIDL), shell.storage.shops())
        assertEquals(listOf("shops"), shell.asked)
    }
}
