package dev.tobins.mealplanner.app

import dev.tobins.mealplanner.api.FoodDataset
import dev.tobins.mealplanner.api.Me
import dev.tobins.mealplanner.api.RegistrationReceipt
import dev.tobins.mealplanner.api.RegistrationRequest
import dev.tobins.mealplanner.api.RegistrationStatus
import dev.tobins.mealplanner.api.ShoppingAdvice
import dev.tobins.mealplanner.api.ShopsSetting
import dev.tobins.mealplanner.api.Store
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the app's shell asks of the server for its own sake, without drawing anything. */
class AppStateTest {
    /** A server that answers what the test set and remembers each call by its name; a name in [failing] fails. */
    private class FakeServer(val label: String, val asked: MutableList<String>) : AppServer {
        val failing = mutableSetOf<String>()
        var me = Me("anna", "Anna", approvesRequests = true)
        var reference: String? = "Made-up food data, 2026"
        var open = true
        var shops = ShopsSetting(listOf(Store.AH, Store.LIDL))
        var advice = ShoppingAdvice(buyAhead = false, stockUp = true)
        var closed = false

        private fun <T> call(name: String, answer: () -> T): T {
            asked += "$label $name"
            if (name in failing) throw IOException("Unable to resolve host")
            return answer()
        }

        override suspend fun me() = call("me") { me }
        override suspend fun foodDataset() = call("foodDataset") { FoodDataset(3, reference) }
        override suspend fun shops() = call("shops") { shops }
        override suspend fun saveShops(setting: ShopsSetting) = call("saveShops") { setting.also { shops = it } }
        override suspend fun shoppingAdvice() = call("shoppingAdvice") { advice }
        override suspend fun saveShoppingAdvice(advice: ShoppingAdvice) = call("saveShoppingAdvice") { advice.also { this.advice = it } }
        override suspend fun registrationStatus() = call("registrationStatus") { RegistrationStatus(open) }
        override suspend fun register(request: RegistrationRequest) = call("register ${request.username}") { RegistrationReceipt(request.username) }
        override fun close() {
            closed = true
        }
    }

    private class Shell(val state: AppState, val server: FakeServer, val publicServer: FakeServer, val storage: MemorySettingsStorage, val asked: List<String>)

    private fun shell(): Shell {
        val asked = mutableListOf<String>()
        val server = FakeServer("login", asked)
        val publicServer = FakeServer("public", asked)
        val storage = MemorySettingsStorage()
        return Shell(AppState(server, publicServer, storage), server, publicServer, storage, asked)
    }

    @Test
    fun nobodyIsAskedForWhenNobodyIsLoggedIn() = runTest {
        val shell = shell()

        assertNull(shell.state.account(loggedIn = false))

        assertTrue(shell.asked.isEmpty())
    }

    @Test
    fun theAccountIsWhoTheServerSaysAndWhetherItDecidesOnRequestsIsKeptForTheBackgroundCheck() = runTest {
        val shell = shell()

        assertEquals(Me("anna", "Anna", approvesRequests = true), shell.state.account(loggedIn = true))
        assertTrue(shell.storage.approvesRequests())

        shell.server.me = Me("ben", "Ben", approvesRequests = false)
        shell.state.account(loggedIn = true)
        assertFalse(shell.storage.approvesRequests())
    }

    @Test
    fun anAccountTheServerDoesNotAnswerForIsNullAndKeepsWhatWasKnown() = runTest {
        val shell = shell()
        shell.state.account(loggedIn = true)
        shell.server.failing += "me"

        assertNull(shell.state.account(loggedIn = true))

        assertTrue(shell.storage.approvesRequests(), "an answer that did not come changes nothing")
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
    fun registrationIsAskedOfTheServerWithoutALoginAndAnyFailureMeansNo() = runTest {
        val shell = shell()
        assertTrue(shell.state.takesRequests())
        assertEquals(listOf("public registrationStatus"), shell.asked)

        shell.publicServer.open = false
        assertFalse(shell.state.takesRequests())

        shell.publicServer.open = true
        shell.publicServer.failing += "registrationStatus"
        assertFalse(shell.state.takesRequests())
    }

    @Test
    fun anAccountIsAskedForWithoutALoginAndARefusalIsThrown() = runTest {
        val shell = shell()
        val request = RegistrationRequest("ann.smith", "Ann Smith", "ann@example.org", "made-up-password")

        assertEquals(RegistrationReceipt("ann.smith"), shell.state.requestAccount(request))
        assertEquals(listOf("public register ann.smith"), shell.asked)

        shell.publicServer.failing += "register ann.smith"
        assertFailsWith<IOException> { shell.state.requestAccount(request) }
    }

    @Test
    fun theStoresAreTheAccountsAndAreKeptOnTheDevice() = runTest {
        val shell = shell()
        val shops = shell.state.accountShops()

        shops.sync()

        assertEquals(setOf(Store.AH, Store.LIDL), shops.stores)
        assertEquals(setOf(Store.AH, Store.LIDL), shell.storage.shops())
        assertEquals(listOf("login shops"), shell.asked)
    }

    @Test
    fun theAdviceIsReadAndSavedThroughTheServer() = runTest {
        val shell = shell()
        assertEquals(ShoppingAdvice(buyAhead = false, stockUp = true), shell.state.loadAdvice())

        assertEquals(ShoppingAdvice(buyAhead = true, stockUp = false), shell.state.saveAdvice(ShoppingAdvice(buyAhead = true, stockUp = false)))

        assertEquals(listOf("login shoppingAdvice", "login saveShoppingAdvice"), shell.asked)
        shell.server.failing += "saveShoppingAdvice"
        assertFailsWith<IOException> { shell.state.saveAdvice(ShoppingAdvice()) }
    }
}
