package dev.tobins.mealplanner.app.accounts

import dev.tobins.mealplanner.api.ShoppingAdvice
import dev.tobins.mealplanner.app.ui.AppError
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The shopping-list advice switches in Settings, without drawing them. */
class ShoppingAdviceSettingTest {
    /** The account's advice on the server. [refusing] refuses a save; with [tooLate] one is kept but answered after the client's limit. */
    private class FakeServer(var advice: ShoppingAdvice = ShoppingAdvice()) {
        var refusing: String? = null
        var tooLate = false
        var down = false
        var reads = 0

        suspend fun read(): ShoppingAdvice {
            reads++
            if (down) throw IOException("Unable to resolve host")
            return advice
        }

        suspend fun save(new: ShoppingAdvice): ShoppingAdvice {
            refusing?.let { throw AppError(it) }
            advice = new
            if (tooLate) {
                down = downAfter
                throw HttpRequestTimeoutException("http://server/api/shopping-advice", 30_000)
            }
            return advice
        }

        var downAfter = false
    }

    private suspend fun setting(server: FakeServer) = ShoppingAdviceSetting(server::read, server::save).also { it.load() }

    @Test
    fun aSwitchSavedShowsTheServersAnswer() = runTest {
        val server = FakeServer()
        val setting = setting(server)

        assertNull(setting.change(ShoppingAdvice(stockUp = false)))

        assertEquals(ShoppingAdvice(stockUp = false), setting.advice)
        assertNull(setting.error)
    }

    @Test
    fun aSwitchTheServerKeptWithoutAnAnswerInTimeShowsWhatTheServerHasAndSaysSoWithoutCouldNotSave() = runTest {
        val server = FakeServer()
        val setting = setting(server)
        server.tooLate = true

        val said = setting.change(ShoppingAdvice(stockUp = false))

        assertEquals("No answer from the server. This page shows what is saved now.", said)
        assertEquals(ShoppingAdvice(stockUp = false), setting.advice, "the advice the server has, not the one shown before")
        assertNull(setting.error, "no line that it could not be saved")
        assertEquals(3, server.reads, "loaded, then asked for twice")
    }

    @Test
    fun aSwitchWithoutAnAnswerWhoseAdviceCannotBeAskedForGoesBackAndSaysSo() = runTest {
        val server = FakeServer()
        val setting = setting(server)
        server.tooLate = true
        server.downAfter = true

        val said = setting.change(ShoppingAdvice(stockUp = false))

        assertEquals("No answer from the server. The change may have been saved; this page could not be refreshed.", said)
        assertEquals(ShoppingAdvice(), setting.advice, "what was shown before")
        assertNull(setting.error)
    }

    @Test
    fun aRefusedSwitchGoesBackAndSaysWhyAsBefore() = runTest {
        val server = FakeServer().apply { refusing = "Not now" }
        val setting = setting(server)

        assertNull(setting.change(ShoppingAdvice(stockUp = false)))

        assertEquals(ShoppingAdvice(), setting.advice)
        assertEquals("Not now.", setting.error)
    }
}
