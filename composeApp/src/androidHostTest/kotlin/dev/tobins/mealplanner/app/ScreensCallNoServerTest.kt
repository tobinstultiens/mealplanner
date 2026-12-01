package dev.tobins.mealplanner.app

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * No composable of the app calls the server (see "A screen's state class" in `docs/architecture.md`): what a screen loads
 * and sends is its state class's, which a test drives without drawing, through the `*Server` interface made from the
 * client. A call on the `ApiClient` stands in a `*Calls.kt` (the calls), in a `*Server.kt` (what a state asks), or in a
 * file with no composable that has a test without drawing (`Name.kt` and `NameTest.kt` in `commonTest`). A file with a
 * composable may make its state's server (`api.planServer()`) and hand the client on to another composable; it may call
 * nothing else on it.
 *
 * There is no list of screens: every file of the app is read, so a new screen is checked from its first line. The check
 * reads source text, without comments, and follows the client by how the file declares it, not by what it is called:
 * - a value the file declares as an `ApiClient` (a parameter or property of that type, or a `val` made with `ApiClient(`)
 *   may have no member used, as a call (`client.health()`), a reference (`api::shops`) or `close()`, except making a
 *   server (a name ending in `Server`);
 * - the client as the receiver of `with(...)`, which makes every call in the block bare;
 * - a function declared on the client (`fun ApiClient.name(`), whose body calls it as `this`, outside a `*Calls.kt` or
 *   `*Server.kt`.
 *
 * What it cannot see, because it does not know types: a client reached through a value that is not declared as one in the
 * same file (taken out of a list, returned by a function, held as `Any`), and so a call made on it there. A client handed
 * to a function is seen where that function's file declares the parameter as an `ApiClient`, which it must to use it as
 * one. Whether a test "without drawing" really drives the class is the reviewer's to read: the check only asks that the
 * test file exists.
 */
class ScreensCallNoServerTest {
    private val appFolder = File("src/commonMain/kotlin/dev/tobins/mealplanner/app")
    private val testFolder = File("src/commonTest/kotlin/dev/tobins/mealplanner/app")

    /** The code of [source] without `//` comments, KDoc and block comments, so that a sentence that names a call is no call. */
    private fun codeOf(source: String): String = source
        .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
        .lines().joinToString("\n") { it.substringBefore("//") }

    private fun appFiles(): List<File> = appFolder.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    private fun isCalls(file: File) = file.name.endsWith("Calls.kt")

    private fun isServer(file: File) = file.name.endsWith("Server.kt")

    private fun hasComposable(code: String) = "@Composable" in code

    /** The names the file gives to a client: a parameter or property typed `ApiClient`, or a `val` made with `ApiClient(`. */
    private fun clientNames(code: String): Set<String> =
        (
            Regex("""(\w+)\s*:\s*ApiClient\b""").findAll(code).map { it.groupValues[1] } +
                Regex("""\b(?:val|var)\s+(\w+)\s*(?:=|by)\s*(?:remember\w*\s*(?:\([^)]*\))?\s*\{\s*)?ApiClient\s*\(""").findAll(code).map { it.groupValues[1] }
            ).toSet()

    /** Each place in [code] that calls the server where it must not: what is used and the line. See the class's comment. */
    private fun serverCalls(code: String): List<String> {
        val clients = clientNames(code)
        val found = mutableListOf<String>()
        code.lines().forEachIndexed { index, line ->
            fun found(what: String) = found.add("line ${index + 1}: $what")
            for (client in clients) {
                for (m in Regex("""(?<![\w.])$client\s*(?:\??\.\s*|::\s*)(\w+)""").findAll(line)) {
                    if (!m.groupValues[1].endsWith("Server")) found("$client.${m.groupValues[1]}")
                }
                if (Regex("""\bwith\s*\(\s*$client\s*\)""").containsMatchIn(line)) found("with($client)")
            }
            Regex("""\bfun\s+ApiClient\.(\w+)""").find(line)?.let { found("fun ApiClient.${it.groupValues[1]}") }
        }
        return found.distinct()
    }

    private fun hasTestWithoutDrawing(file: File) =
        File(testFolder, file.parentFile.relativeTo(appFolder).path + "/" + file.nameWithoutExtension + "Test.kt").isFile

    @Test
    fun everyFileThatCallsTheServerIsACallsFileAServerFileOrATestedClass() {
        val offenders = appFiles().filterNot { isCalls(it) || isServer(it) }.flatMap { file ->
            val code = codeOf(file.readText())
            val found = serverCalls(code)
            when {
                found.isEmpty() -> emptyList()
                hasComposable(code) -> found.map { "${file.relativeTo(appFolder)} $it: a composable calls the server; it is its state class's job" }
                hasTestWithoutDrawing(file) -> emptyList()
                else -> found.map { "${file.relativeTo(appFolder)} $it: no composable here, but no ${file.nameWithoutExtension}Test.kt in commonTest either" }
            }
        }
        assertEquals(emptyList(), offenders)
    }

    @Test
    fun theFilesAndTheirClientsAreFoundSoThatTheCheckIsNotEmpty() {
        val files = appFiles()
        assertTrue(files.size > 100, "the app's files are found, read from the module's folder")
        // A reading that found no client would let everything through: the calls' own files do declare one as a receiver.
        for (file in files.filter(::isCalls)) assertTrue("fun ApiClient." in file.readText(), "${file.name} declares calls on the client")
        assertTrue(files.any { clientNames(codeOf(it.readText())).isNotEmpty() }, "some file declares a client")
    }

    @Test
    fun theCheckSeesACallOnTheClientUnderAnyNameAndLetsAServerBeMadeAndTheClientBePassedOn() {
        // A call on the client, whatever it is called, and through a reference, a block or the client's own function.
        assertEquals(listOf("line 2: api.rerollMeal"), serverCalls("fun draw(api: ApiClient) {\n    api.rerollMeal(week, 1, slot)\n}"))
        assertEquals(listOf("line 2: client.health"), serverCalls("fun draw(client: ApiClient) {\n    client.health()\n}"))
        assertEquals(listOf("line 2: copy.close"), serverCalls("val copy = remember { ApiClient(settings) }\ncopy.close()"))
        assertEquals(listOf("line 1: api.shops"), serverCalls("fun f(api: ApiClient) = AccountShops(storage, api::shops)"))
        assertEquals(listOf("line 1: api.let", "line 1: api.me"), serverCalls("fun f(api: ApiClient?) = api?.let { api.me() }"))
        assertEquals(listOf("line 2: with(api)"), serverCalls("fun f(api: ApiClient) {\n    with(api) { plan(week) }\n}"))
        assertEquals(listOf("line 1: fun ApiClient.plan"), serverCalls("suspend fun ApiClient.plan() = 1"))
        // Allowed: making the state's server, handing the client on, a call on something that is no client, a sentence.
        assertEquals(emptyList(), serverCalls("fun f(api: ApiClient) {\n    val server = api.planServer()\n    Other(api)\n}"))
        assertEquals(emptyList(), serverCalls("fun f(server: PlanServer, api: ApiClient) {\n    server.plan(week)\n}"))
        assertEquals(emptyList(), serverCalls(codeOf("/** api.plan(week) */\n// api.rerollMeal(week)\nfun f(api: ApiClient) = 1")))
    }

    @Test
    fun aFileWithAComposableIsToldApartFromOneWithout() {
        assertTrue(hasComposable("@Composable\nfun Screen() {}"))
        assertTrue(!hasComposable("class State(val server: Server)"))
    }
}
