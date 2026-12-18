package dev.tobins.mealplanner.app

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Every test that draws makes its rule with `androidx.compose.ui.test.junit4.v2` (issue 732). The older rules of `junit4`
 * run the screen's coroutines and the Recomposer on an `UnconfinedTestDispatcher`, so an answer of the fake server goes on in
 * Ktor's thread and the Recomposer hands its change to the compositions it knows at that moment; one that is being composed
 * for the first time (a Scaffold's body, a lazy list's row) misses it and shows what was there before, for good. The app
 * runs both on the main thread, as `v2` does. The check reads the tests' source, so a new test class cannot be left out.
 */
class ComposeTestRulesTest {
    @Test
    fun everyTestMakesItsRuleWithV2() {
        val found = olderRulesIn(File("src/androidHostTest/kotlin"))
        assertEquals(emptyList(), found, "These tests make their rule with the older junit4 API; import it from androidx.compose.ui.test.junit4.v2")
    }

    @Test
    fun aPlainImportOfAnOlderRuleIsRefused() {
        assertEquals(1, olderRuleImports("import androidx.compose.ui.test.junit4.createComposeRule").size)
        assertEquals(1, olderRuleImports("  import androidx.compose.ui.test.junit4.createAndroidComposeRule  ").size)
        assertEquals(1, olderRuleImports("import androidx.compose.ui.test.junit4.createEmptyComposeRule").size)
    }

    @Test
    fun aWildcardImportIsRefused() {
        assertEquals(1, olderRuleImports("import androidx.compose.ui.test.junit4.*").size)
    }

    @Test
    fun anAliasedImportIsRefused() {
        assertEquals(1, olderRuleImports("import androidx.compose.ui.test.junit4.createComposeRule as makeRule").size)
    }

    @Test
    fun aV2ImportPasses() {
        val text = """
            import androidx.compose.ui.test.junit4.v2.createComposeRule
            import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule as rule
            import androidx.compose.ui.test.junit4.v2.*
        """.trimIndent()
        assertEquals(emptyList(), olderRuleImports(text))
    }

    @Test
    fun aMissingFolderFails() {
        val folder = Files.createTempDirectory("rules").toFile().resolve("gone")
        assertFailsWith<AssertionError> { olderRulesIn(folder) }
    }

    @Test
    fun aFolderWithoutTestFilesFails() {
        val folder = Files.createTempDirectory("rules").toFile()
        try {
            assertFailsWith<AssertionError> { olderRulesIn(folder) }
        } finally {
            folder.deleteRecursively()
        }
    }

    private companion object {
        /** An import from `junit4` itself: a rule by name, or all of it, with or without `as`. `junit4.v2` is not matched. */
        val olderRule = Regex("""^import androidx\.compose\.ui\.test\.junit4\.(\*|createAndroidComposeRule|createComposeRule|createEmptyComposeRule)(\s+as\s+\w+)?$""")

        /** The lines of [text] that import an older rule. */
        fun olderRuleImports(text: String): List<String> =
            text.lines().map { it.trim() }.filter { olderRule.matches(it) }

        /** The older imports of every Kotlin file under [folder]; fails when there is no such folder or no file to read. */
        fun olderRulesIn(folder: File): List<String> {
            assertTrue(folder.isDirectory, "The folder of host tests is not there: ${folder.absolutePath}")
            val files = folder.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
            assertTrue(files.isNotEmpty(), "No test file under ${folder.absolutePath}, so nothing was checked")
            return files.flatMap { file -> olderRuleImports(file.readText()).map { "${file.name}: $it" } }
        }
    }
}
