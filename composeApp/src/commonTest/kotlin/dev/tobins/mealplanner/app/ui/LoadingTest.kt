package dev.tobins.mealplanner.app.ui

import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.recipes.RecipesMsg
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A change that got no answer in time is told apart from one that never reached the server (issue 437). */
class LoadingTest {
    private val timedOut = HttpRequestTimeoutException("http://server/api/recipes/4/keeps", 30_000)

    @AfterTest
    fun backToEnglish() {
        Strings.current = Strings.English
    }

    @Test
    fun aCallThatWentOutAndGotNoAnswerInTimeIsNoAnswerAndALostConnection() = runTest {
        // Ktor's limit of the whole call, on Android and on the web; OkHttp's of reading the answer, on Android.
        for (e in listOf(timedOut, SocketTimeoutException("Socket timeout has expired", null))) {
            val failed = failedFrom(e)
            assertTrue(failed.timedOut, "$e")
            assertTrue(failed.lostConnection, "$e")
        }
    }

    @Test
    fun aCallThatNeverReachedTheServerIsNoNoAnswer() = runTest {
        for (e in listOf(ConnectTimeoutException("Connect timeout has expired", null), IOException("Failed to connect to /10.0.2.2:8080"))) {
            val failed = failedFrom(e)
            assertFalse(failed.timedOut, "$e")
            assertTrue(failed.lostConnection, "$e")
        }
    }

    @Test
    fun aChangeWithoutAnAnswerSaysSoOnceThePageAskedAgainNotThatItCouldNotBeSaved() = runTest {
        var asked = 0
        val shown = changeFailure(failedFrom(timedOut), RecipesMsg.KEEPS_FAILED) { asked++; true }
        assertEquals("No answer from the server. This page shows what is saved now.", shown)
        assertEquals(2, asked, "asked again once the first asking is answered, as the server may still have been making the change")

        asked = 0
        val notShown = changeFailure(failedFrom(timedOut), RecipesMsg.KEEPS_FAILED) { asked++; false }
        assertEquals("No answer from the server. The change may have been saved; this page could not be refreshed.", notShown)
        assertEquals(1, asked, "not asked again once the page could not be refreshed")

        Strings.current = Strings.Dutch
        assertEquals("Geen antwoord van de server. Deze pagina toont wat nu is opgeslagen.", changeFailure(failedFrom(timedOut)) { true })
    }

    @Test
    fun anyOtherFailedChangeIsSaidAsBeforeWithoutAskingAgain() = runTest {
        val unreachable = failedFrom(IOException("Failed to connect"))
        val said = changeFailure(unreachable, RecipesMsg.KEEPS_FAILED) { error("not asked again: it never reached the server") }
        assertEquals(failureSentence(unreachable, RecipesMsg.KEEPS_FAILED), said)
    }

    @Test
    fun aFormsChangeWithoutAnAnswerSaysItMayHaveBeenSaved() = runTest {
        assertEquals("No answer from the server. It may have been saved all the same.", changeFailureSentence(failedFrom(timedOut), CommonMsg.SAVE_FAILED))
        val refused = Load.Failed("Name is required", 400)
        assertEquals(failureSentence(refused, CommonMsg.SAVE_FAILED), changeFailureSentence(refused, CommonMsg.SAVE_FAILED))
    }
}
