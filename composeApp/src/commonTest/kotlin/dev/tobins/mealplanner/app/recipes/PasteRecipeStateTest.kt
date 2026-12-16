package dev.tobins.mealplanner.app.recipes

import androidx.compose.runtime.saveable.SaverScope
import dev.tobins.mealplanner.api.LinkedRecipe
import dev.tobins.mealplanner.api.RecipeLinkReason
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.ServerSettings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.recipes.pasted.PastedRecipe
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.ResponseException
import io.ktor.content.TextContent
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The paste screen's state, without drawing it (issues 536 and 537), with a server that answers what a test says. */
@OptIn(ExperimentalCoroutinesApi::class)
class PasteRecipeStateTest {
    private val linked = LinkedRecipe("Pasta", 4, 25, listOf("300 g pasta", "# not a heading"), "Boil it.")

    /** A server that answers every link after 100 ms of the test's clock with what [answer] gives, and remembers what it was asked. */
    private class FakeServer(private val answer: () -> LinkedRecipe) : PasteRecipeServer {
        val asked = mutableListOf<String>()

        override suspend fun readLink(url: String): LinkedRecipe {
            asked += url
            delay(100)
            return answer()
        }
    }

    private val server = FakeServer { linked }

    /** A client whose server answers [status] and [body] to everything, and remembers what it was asked. */
    private fun client(status: HttpStatusCode, body: String, asked: MutableList<String> = mutableListOf()) = ApiClient(
        ServerSettings("http://localhost"),
        engine = MockEngine { request ->
            asked += "${request.method.value} ${request.url.encodedPath} ${(request.body as? TextContent)?.text.orEmpty()}"
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        },
    )

    /** The failure the real call throws when the server answers [status] and [body], for a [FakeServer] to throw. */
    private suspend fun refused(status: HttpStatusCode, body: String): ResponseException =
        assertFailsWith<ResponseException> { client(status, body).readRecipeLink("https://recipes.example.org/pasta") }

    private fun refusal(reason: String) = """{"error":"The server's own words","reason":"$reason"}"""

    private fun TestScope.state(text: String = "", server: PasteRecipeServer = this@PasteRecipeStateTest.server) =
        PasteRecipeState(server, this, text)

    @Test
    fun theLinkIsPostedToTheServerWhichAnswersTheRecipe() = runTest {
        val asked = mutableListOf<String>()
        val body = """{"name":"Pasta","servings":4,"minutes":25,"ingredientLines":["300 g pasta","# not a heading"],"steps":"Boil it."}"""
        assertEquals(linked, client(HttpStatusCode.OK, body, asked).pasteRecipeServer().readLink("https://recipes.example.org/pasta"))
        assertEquals(listOf("POST /api/recipes/link {\"url\":\"https://recipes.example.org/pasta\"}"), asked)
    }

    @Test
    fun readItReadsTheTextAndNothingWhileTheFieldIsEmpty() = runTest {
        val read = mutableListOf<PastedRecipe>()
        val state = state()
        assertFalse(state.canRead)
        state.read(read::add)
        state.text = " \n "
        assertFalse(state.canRead, "blanks are no text")
        state.read(read::add)
        assertEquals(emptyList(), read)

        state.text = "Rice\nServes 3\n200 g rice\nBoil it."
        assertTrue(state.canRead)
        state.read(read::add)
        val recipe = read.single()
        assertEquals("Rice", recipe.name)
        assertEquals(3, recipe.servings)
        assertEquals(listOf("200 g rice"), recipe.ingredientLines)
        assertEquals("Boil it.", recipe.steps)
        assertEquals(emptyList(), server.asked, "a text is read in the app")
    }

    @Test
    fun aLinkIsReadByTheServerAndFillsTheEditor() = runTest {
        val read = mutableListOf<PastedRecipe>()
        val state = state("  https://recipes.example.org/pasta \n")

        state.read(read::add)
        runCurrent()
        assertTrue(state.reading)
        assertFalse(state.canRead, "one link at a time")
        state.read(read::add)
        advanceUntilIdle()

        assertEquals(listOf("https://recipes.example.org/pasta"), server.asked)
        assertEquals(listOf(PastedRecipe("Pasta", 4, 25, listOf("300 g pasta", "# not a heading"), "Boil it.", fixedForm = false)), read)
        assertFalse(state.reading)
        assertNull(state.problem)
    }

    @Test
    fun aRefusedLinkSaysWhyAndKeepsTheField() = runTest {
        val said = mapOf(
            RecipeLinkReason.NO_RECIPE to RecipesMsg.LINK_NO_RECIPE,
            RecipeLinkReason.NOT_READ to RecipesMsg.LINK_NOT_READ,
            RecipeLinkReason.OFF to RecipesMsg.LINK_OFF,
            RecipeLinkReason.BUSY to RecipesMsg.LINK_BUSY,
        )
        val statuses = mapOf(
            RecipeLinkReason.NO_RECIPE to HttpStatusCode.UnprocessableEntity,
            RecipeLinkReason.NOT_READ to HttpStatusCode.UnprocessableEntity,
            RecipeLinkReason.OFF to HttpStatusCode.ServiceUnavailable,
            RecipeLinkReason.BUSY to HttpStatusCode.TooManyRequests,
        )
        for ((reason, msg) in said) {
            val read = mutableListOf<PastedRecipe>()
            val failure = refused(statuses.getValue(reason), refusal(reason))
            val state = state("https://recipes.example.org/pasta", FakeServer { throw failure })
            state.read(read::add)
            advanceUntilIdle()
            assertEquals(Strings.current(msg), state.problem, reason)
            assertEquals("https://recipes.example.org/pasta", state.text, "the field keeps what was typed")
            assertEquals(emptyList(), read, "the editor is not opened")
            assertTrue(state.canRead, "it can be tried again")
        }
    }

    @Test
    fun aServerFromBeforeLinksIsSaidAsOneThatDoesNotReadThemAndAnyOtherFailureInPlainWords() = runTest {
        val notFound = refused(HttpStatusCode.NotFound, "")
        val old = state("https://recipes.example.org/pasta", FakeServer { throw notFound })
        old.read {}
        advanceUntilIdle()
        assertEquals(Strings.current(RecipesMsg.LINK_OFF), old.problem)

        val failure = refused(HttpStatusCode.InternalServerError, """{"error":"Something broke."}""")
        val broken = state("https://recipes.example.org/pasta", FakeServer { throw failure })
        broken.read {}
        advanceUntilIdle()
        assertEquals(Strings.current(RecipesMsg.LINK_FAILED, "Something broke"), broken.problem)
    }

    @Test
    fun typingTakesAwayWhatWasSaidAboutTheLink() = runTest {
        val failure = refused(HttpStatusCode.UnprocessableEntity, refusal(RecipeLinkReason.NO_RECIPE))
        val state = state("https://recipes.example.org/pasta", FakeServer { throw failure })
        state.read {}
        advanceUntilIdle()
        assertEquals(Strings.current(RecipesMsg.LINK_NO_RECIPE), state.problem)
        state.text = "Pasta\n300 g pasta"
        assertNull(state.problem)
    }

    @Test
    fun anHttpLinkIsRefusedWithoutAskingTheServer() = runTest {
        val read = mutableListOf<PastedRecipe>()
        val state = state("http://recipes.example.org/pasta")
        state.read(read::add)
        advanceUntilIdle()
        assertEquals(Strings.current(RecipesMsg.LINK_NOT_HTTPS), state.problem)
        assertEquals(emptyList(), server.asked)
        assertEquals(emptyList(), read)
    }

    @Test
    fun theHttpSentenceSaysWhatIsReadAndOffersTheTextInBothLanguages() {
        assertEquals("Only links starting with https:// are read. Paste the recipe's text instead.", RecipesMsg.LINK_NOT_HTTPS.english)
        assertEquals("Alleen links die met https:// beginnen worden gelezen. Plak in plaats daarvan de tekst van het recept.", RecipesMsg.LINK_NOT_HTTPS.dutch)
    }

    @Test
    fun aLinkChangedWhileItIsReadOpensNothingAndSaysNothing() = runTest {
        val read = mutableListOf<PastedRecipe>()
        val state = state("https://recipes.example.org/pasta")
        state.read(read::add)
        runCurrent()
        assertTrue(state.reading)

        state.text = "https://recipes.example.org/rice"
        assertFalse(state.reading, "the reading line goes when the text changes")
        advanceUntilIdle()

        assertEquals(emptyList(), read, "the editor does not open")
        assertNull(state.problem, "no message shows")
        assertTrue(state.canRead)
    }

    @Test
    fun aRefusalOfALinkChangedWhileItIsReadSaysNothing() = runTest {
        val failure = refused(HttpStatusCode.UnprocessableEntity, refusal(RecipeLinkReason.NO_RECIPE))
        val state = state("https://recipes.example.org/pasta", FakeServer { throw failure })
        state.read {}
        runCurrent()
        state.text = "Pasta"
        advanceUntilIdle()
        assertNull(state.problem)
    }

    @Test
    fun onlyATextThatIsOneWholeAddressIsALink() {
        assertEquals("https://recipes.example.org/pasta?x=1", linkIn(" https://recipes.example.org/pasta?x=1\n"))
        assertEquals("HTTPS://recipes.example.org/", linkIn("HTTPS://recipes.example.org/"))
        assertEquals("http://recipes.example.org/", linkIn("http://recipes.example.org/"))
        for (text in listOf(
            "Pasta from https://recipes.example.org/pasta",
            "https://recipes.example.org/pasta\n300 g pasta",
            "https://a.example.org https://b.example.org",
            "recipes.example.org/pasta",
            "https://",
            "ftp://recipes.example.org/",
            "",
        )) {
            assertNull(linkIn(text), text)
        }
    }

    @Test
    fun aTextWithALinkInsideIsReadAsAText() = runTest {
        val read = mutableListOf<PastedRecipe>()
        val state = state("Pasta (from https://recipes.example.org/pasta)\n300 g pasta\nBoil it.")
        state.read(read::add)
        advanceUntilIdle()
        assertEquals(listOf("300 g pasta"), read.single().ingredientLines)
        assertEquals(emptyList(), server.asked)
    }

    @Test
    fun theTextIsKeptOverARecreatedActivity() = runTest {
        val saver = PasteRecipeState.saver(server, this)
        val state = state("Rice\n200 g rice")
        val saved = with(saver) { SaverScope { true }.save(state) }!!
        assertEquals("Rice\n200 g rice", saver.restore(saved)!!.text)
    }
}
